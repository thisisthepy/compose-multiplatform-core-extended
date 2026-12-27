// A window of our own, with a Metal layer in it and no toolkit between.
//
// The renderer draws with Skia into a Metal texture. Everything between that texture and
// the screen is AppKit's, and AppKit is what this file talks to: a window, a view, a
// layer, a device and a queue. What the toolkit was doing here was translating the same
// few things into Java and back, and each translation has been somewhere a frame went
// wrong: a window that insists it is opaque, a peer rebuilt under a surface, a title bar
// belonging to a class we cannot reach.
//
// Nothing here draws. The pixels are Skia's, as they already were.
//
// A layer rather than an MTKView. A view of that kind vends its drawable inside its own
// drawing callback and answers nil outside it, so a renderer that decides for itself when
// a frame happens gets a window that stays black. The layer hands one over whenever it is
// asked, which is the arrangement the frame clock already assumes.

#import <AppKit/AppKit.h>
#import <Carbon/Carbon.h>
#import <QuartzCore/QuartzCore.h>
#import <QuartzCore/CAMetalLayer.h>
#import <Metal/Metal.h>
#import <CoreVideo/CoreVideo.h>
#include <stdatomic.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <pthread.h>
#include "appkit_resize.h"
#include "appkit_vresize_probe.h"
#include "appkit_frame_time.h"
#include <unistd.h>
#include <mach/mach_time.h>

// What happened in the window, waiting to be read.
//
// A queue and not a call. The events arrive on the thread AppKit answers on and the Host
// lives on the one the renderer draws from, so a call would cross between them on every
// click: the boundary is a direct call on one thread and the Host keeps its state there.
// Emptied once per frame instead, which is the same shape the rest of this already has.
enum {
    DXC_EVENT_POINTER_MOVE = 1,
    DXC_EVENT_POINTER_DOWN = 2,
    DXC_EVENT_POINTER_UP = 3,
    DXC_EVENT_SCROLL = 4,
    DXC_EVENT_KEY_DOWN = 5,
    DXC_EVENT_KEY_UP = 6,
    // Text the input method finished, and text it is still working on. The second is
    // what typing Korean, Japanese or Chinese is made of: letters stand in the field,
    // marked, and are replaced as the reader goes rather than piling up.
    DXC_EVENT_TEXT_COMMIT = 7,
    DXC_EVENT_TEXT_COMPOSE = 8,
    // The window is a different size. Carried as an event rather than asked for, because
    // the scene has to be told before the next frame is drawn into a drawable that is
    // already the new size, and asking every frame is the traffic that starved the input
    // method once already.
    DXC_EVENT_RESIZE = 9,
    // Files were dragged over the window, and let go on it. The paths ride in the text
    // field, separated by the one byte no path may contain.
    DXC_EVENT_FILES_ENTERED = 10,
    DXC_EVENT_FILES_DROPPED = 11,
    // The files left without being let go.
    DXC_EVENT_FILES_EXITED = 12,
    // An editing action named by its AppKit selector, `selectAll:` or `copy:`, with the
    // selector's name in the text. Which Compose key it becomes is decided on the other
    // side, in the same table the Kotlin/Native window uses.
    DXC_EVENT_EDIT_COMMAND = 16,
    // A modifier key went down or up alone (flagsChanged:), with the flags after it; which
    // of the two is decided on the other side, by the table the Kotlin/Native window uses
    // (AppKitModifierKeys). Fork #337.
    DXC_EVENT_FLAGS_CHANGED = 24,

    // An entry of the text edit menu the window put up on a right click was chosen. The
    // key_code field says which, as the id the menu was described with.
    DXC_EVENT_MENU_COMMAND = 17,

    // A scrollWheel: as AppKit gave it, decided on the Kotlin side (AppKitScrollGesture), which
    // makes it a SCROLL, a trackpad pan (PAN_START, PAN_MOVE, PAN_END) or nothing, as the
    // Kotlin/Native window does (#401). C-only, outside the shared numbers, as X11's
    // DXC_EVENT_TEXT_PASTE is: x and y are scrollingDeltaX and scrollingDeltaY, key_code the
    // phase, code_point the momentum phase, and buttons carries DXC_SCROLL_PRECISE.
    DXC_EVENT_APPKIT_SCROLL = 64,
};

// Set in a DXC_EVENT_APPKIT_SCROLL's buttons when the deltas are precise (points, not lines).
// Above every button bit. AppKitWindow.kt's SCROLL_PRECISE is the same.
#define DXC_SCROLL_PRECISE (1 << 24)

// Set in `buttons` on a press or release of a button other than the primary. The buttons
// held down cannot say which one was let go. The same values as WindowEvent.SECONDARY_BUTTON,
// MIDDLE_BUTTON, BACK_BUTTON and FORWARD_BUTTON.
#define DXC_SECONDARY_BUTTON (1 << 16)
#define DXC_MIDDLE_BUTTON (1 << 17)
#define DXC_BACK_BUTTON (1 << 18)
#define DXC_FORWARD_BUTTON (1 << 19)

// Room for what an input method is composing, which is a syllable or a word and never a
// document. Text longer than this arrives as several commits, which reads the same in a
// field; composition longer than this does not happen.
#define DXC_TEXT_BYTES 96

struct dxc_event {
    int32_t kind;
    // In points from the top left of the content, which is what a scene measures in.
    float x;
    float y;
    int32_t buttons;
    int32_t modifiers;
    // The platform's own key number, and the character it would type. Which Compose key
    // that is gets decided on the other side, where the table lives.
    int32_t key_code;
    int32_t code_point;
    // UTF-8, ending at the first zero. Empty for everything that is not text.
    char text[DXC_TEXT_BYTES];
    // When AppKit says the event happened, `NSEvent.timestamp` in milliseconds, so a press
    // read after a slow frame still counts towards a double click by when it was made. Zero
    // for an event that did not come from an NSEvent, which the scene times on arrival.
    int64_t time_millis;
};

_Static_assert(offsetof(struct dxc_event, time_millis) == 128, "dxc_event time_millis starts at 128");
_Static_assert(sizeof(struct dxc_event) == 136, "struct dxc_event is 136 bytes");

/**
 * Runs a block on the main thread and waits for it.
 *
 * AppKit answers on one thread and the renderer runs on another, which is the arrangement
 * the shell already sets up: the main thread is in `[NSApp run]` and serves its queue.
 * Straight through when already there, because dispatching to the queue you are on and
 * then waiting for it is a deadlock.
 */
static void dxc_on_main(void (^work)(void)) {
    if ([NSThread isMainThread]) {
        work();
    } else {
        dispatch_sync(dispatch_get_main_queue(), work);
    }
}

// Room for a burst rather than for a session. A queue that fills is a queue nobody is
// draining, and holding a thousand stale mouse moves helps no one.
#define DXC_EVENT_CAPACITY 256

static struct dxc_event dxc_events[DXC_EVENT_CAPACITY];
static int dxc_event_head;
static int dxc_event_count;
static pthread_mutex_t dxc_event_lock = PTHREAD_MUTEX_INITIALIZER;

static void dxc_push_event(struct dxc_event event) {
    pthread_mutex_lock(&dxc_event_lock);
    if (dxc_event_count < DXC_EVENT_CAPACITY) {
        int slot = (dxc_event_head + dxc_event_count) % DXC_EVENT_CAPACITY;
        dxc_events[slot] = event;
        dxc_event_count++;
    } else {
        // Full: the oldest goes. A dropped move from a while ago is a position that has
        // already been overtaken, and dropping the newest would leave the pointer
        // somewhere it no longer is.
        dxc_events[dxc_event_head] = event;
        dxc_event_head = (dxc_event_head + 1) % DXC_EVENT_CAPACITY;
    }
    pthread_mutex_unlock(&dxc_event_lock);
}

#include "appkit_accessibility.h"

/** No paste waits on this desktop: a paste is read through the clipboard call. Present because the shared Kotlin names it. */
int32_t dxc_native_take_paste(char *out, int32_t capacity) {
    (void)out; (void)capacity;
    return 0;
}

/**
 * What is on the clipboard, copied into [out], and its length.
 *
 * Text only. A window that pasted a picture into a text field would be worse than one
 * that pasted nothing.
 */
int32_t dxc_native_clipboard_read(char *out, int32_t capacity) {
    __block int32_t length = 0;
    dxc_on_main(^{
        @autoreleasepool {
            NSString *text = [NSPasteboard.generalPasteboard stringForType:NSPasteboardTypeString];
            if (text == nil) {
                return;
            }
            const char *utf8 = text.UTF8String;
            if (utf8 == NULL) {
                return;
            }
            strncpy(out, utf8, (size_t)capacity - 1);
            out[capacity - 1] = 0;
            length = (int32_t)strlen(out);
        }
    });
    return length;
}

/** Puts text on the clipboard, replacing what was there. */
void dxc_native_clipboard_write(const char *text) {
    dxc_on_main(^{
        @autoreleasepool {
            NSPasteboard *board = NSPasteboard.generalPasteboard;
            [board clearContents];
            NSString *value = [NSString stringWithUTF8String:text];
            if (value != nil) {
                [board setString:value forType:NSPasteboardTypeString];
            }
        }
    });
}

static atomic_bool dxc_window_closed;

/**
 * Ends the application the way closing its window does: the renderer's loop sees the window
 * closed and returns, and what comes after the loop is done. `terminate:` calls exit from inside
 * the pump instead.
 */
@interface DxcQuitTarget : NSObject
- (void)dxcQuit:(id)sender;
- (void)dxcQuitEvent:(NSAppleEventDescriptor *)event withReplyEvent:(NSAppleEventDescriptor *)reply;
@end

@implementation DxcQuitTarget
- (void)dxcQuit:(id)sender {
    (void)sender;
    atomic_store(&dxc_window_closed, true);
    // A modal panel has a loop of its own inside the pump, which has to end first.
    if (NSApp.modalWindow != nil) [NSApp stopModal];
}
- (void)dxcQuitEvent:(NSAppleEventDescriptor *)event withReplyEvent:(NSAppleEventDescriptor *)reply {
    (void)event;
    (void)reply;
    [self dxcQuit:nil];
}
@end

/** Held for the life of the process, because a menu item and the event manager do not hold it. */
static DxcQuitTarget *dxc_quit_target(void) {
    static DxcQuitTarget *target;
    if (target == nil) target = [[DxcQuitTarget alloc] init];
    return target;
}

/**
 * Takes the quit Apple event, which is how the Dock, a logout and a shutdown ask. AppKit puts its
 * own handler in place while the application launches, so this comes after finishLaunching.
 */
static void dxc_take_quit_event(void) {
    [NSAppleEventManager.sharedAppleEventManager setEventHandler:dxc_quit_target()
                                                     andSelector:@selector(dxcQuitEvent:withReplyEvent:)
                                                   forEventClass:kCoreEventClass
                                                      andEventID:kAEQuitApplication];
}

/**
 * Gives the application the menu every macOS application has.
 *
 * Without one the menu bar shows the application's name and nothing under it, and the
 * shortcuts every reader expects do nothing: command-Q does not quit, command-C does not
 * copy. The items are the system's own actions, so the window is not asked to implement
 * them, except Quit, which ends the renderer's loop. An empty name is the application's own,
 * the one the Dock shows.
 */
void dxc_native_install_menu(const char *application_name) {
    dxc_on_main(^{
        @autoreleasepool {
            NSString *name = [NSString stringWithUTF8String:application_name];
            if (name.length == 0) {
                name = NSRunningApplication.currentApplication.localizedName
                    ?: NSProcessInfo.processInfo.processName;
            }
            NSMenu *bar = [[NSMenu alloc] init];

            NSMenuItem *appItem = [[NSMenuItem alloc] init];
            NSMenu *appMenu = [[NSMenu alloc] init];
            [appMenu addItemWithTitle:[@"Hide " stringByAppendingString:name]
                               action:@selector(hide:)
                        keyEquivalent:@"h"];
            [appMenu addItem:NSMenuItem.separatorItem];
            NSMenuItem *quit = [appMenu addItemWithTitle:[@"Quit " stringByAppendingString:name]
                                                  action:@selector(dxcQuit:)
                                           keyEquivalent:@"q"];
            quit.target = dxc_quit_target();
            appItem.submenu = appMenu;
            [bar addItem:appItem];

            // Cut, copy, paste and select all are the system's actions, sent to whatever
            // holds focus. The window answers them through the text input it already has.
            NSMenuItem *editItem = [[NSMenuItem alloc] init];
            NSMenu *editMenu = [[NSMenu alloc] initWithTitle:@"Edit"];
            [editMenu addItemWithTitle:@"Undo" action:@selector(undo:) keyEquivalent:@"z"];
            NSMenuItem *redo = [editMenu addItemWithTitle:@"Redo"
                                                   action:@selector(redo:)
                                            keyEquivalent:@"z"];
            redo.keyEquivalentModifierMask = NSEventModifierFlagCommand | NSEventModifierFlagShift;
            [editMenu addItem:NSMenuItem.separatorItem];
            [editMenu addItemWithTitle:@"Cut" action:@selector(cut:) keyEquivalent:@"x"];
            [editMenu addItemWithTitle:@"Copy" action:@selector(copy:) keyEquivalent:@"c"];
            [editMenu addItemWithTitle:@"Paste" action:@selector(paste:) keyEquivalent:@"v"];
            [editMenu addItemWithTitle:@"Select All"
                                action:@selector(selectAll:)
                         keyEquivalent:@"a"];
            editItem.submenu = editMenu;
            [bar addItem:editItem];

            NSApp.mainMenu = bar;
        }
    });
}

// The way back into the renderer, for the one moment the run loop cannot be pumped.
//
// While an edge is being dragged AppKit stays inside its own tracking loop and only calls
// the view back, so the frame loop that pumps events is not running. The window asks the
// renderer for a frame from inside that callback instead, and a window that waited for
// the loop would show the last frame stretched to the new size for the whole drag.
typedef void (*dxc_draw_frame_fn)(void *);
static dxc_draw_frame_fn dxc_draw_frame;
static void *dxc_draw_thread;

void dxc_native_set_draw_callback(void (*callback)(void *), void *isolate_thread) {
    dxc_draw_frame = callback;
    dxc_draw_thread = isolate_thread;
}

// What a resize cost and what it showed, kept for the report asked for with
// DXC_REPORT_RESIZE. A stretched step is one the reader saw as the old picture scaled.
static struct dxc_resize_stats dxc_resize_stats;

static int dxc_report_resize(void) {
    static int cached = -1;
    if (cached < 0) {
        cached = getenv("DXC_REPORT_RESIZE") != NULL ? 1 : 0;
    }
    return cached;
}

static double dxc_ticks_to_millis(int64_t ticks) {
    static mach_timebase_info_data_t base;
    if (base.denom == 0) {
        mach_timebase_info(&base);
    }
    return (double)ticks * base.numer / base.denom / 1.0e6;
}

static void dxc_native_resize_report(void) {
    if (!dxc_report_resize()) {
        return;
    }
    int64_t stretched = dxc_resize_stretched(&dxc_resize_stats);
    double average = dxc_resize_stats.steps > 0
        ? dxc_ticks_to_millis(dxc_resize_stats.callback_ticks) / dxc_resize_stats.steps : 0;
    fprintf(stderr,
            "dxc resize: steps=%lld presented=%lld stale=%lld stretched=%lld "
            "per-step=%.2fms max=%.2fms\n",
            (long long)dxc_resize_stats.steps, (long long)dxc_resize_stats.presented,
            (long long)dxc_resize_stats.stale, (long long)stretched, average,
            dxc_ticks_to_millis(dxc_resize_stats.callback_max_ticks));
}

// When the next frame will be on the screen, from the display's own link.
//
// An animation moves by the difference between two frame times, so a frame clock that
// counts frames runs twice as fast on a 120 Hz display and slow whenever a frame is late.
// The display link says, on a thread of its own and once a refresh, when the coming
// presentation is and how long a refresh lasts; the callback only writes those down, and
// the frame reads them when it is drawn. CVDisplayLink rather than a CADisplayLink because
// it reports from its own thread whatever the main run loop is doing, and on every macOS
// this window opens on. It is linked through QuartzCore, which re-exports CoreVideo.
//
// The link runs only while frames are being drawn. A second with no frame stops it, from
// the loop's own pump, and the next frame starts it again; until it has reported, and
// whenever what it reported is stale, the frame is given the time now on the same clock.
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"
static CVDisplayLinkRef dxc_link;
static CGDirectDisplayID dxc_link_display;
static _Atomic uint64_t dxc_link_target;
static _Atomic uint64_t dxc_link_period;
static _Atomic uint64_t dxc_link_asked;

static mach_timebase_info_data_t dxc_timebase(void) {
    static mach_timebase_info_data_t base;
    if (base.denom == 0) {
        mach_timebase_info(&base);
    }
    return base;
}

static CVReturn dxc_link_tick(CVDisplayLinkRef link, const CVTimeStamp *now,
                              const CVTimeStamp *output, CVOptionFlags flags_in,
                              CVOptionFlags *flags_out, void *context) {
    (void)link;
    (void)now;
    (void)flags_in;
    (void)flags_out;
    (void)context;
    if ((output->flags & kCVTimeStampHostTimeValid) == 0) {
        return kCVReturnSuccess;
    }
    if ((output->flags & kCVTimeStampVideoRefreshPeriodValid) != 0 && output->videoTimeScale > 0) {
        mach_timebase_info_data_t base = dxc_timebase();
        double seconds = (double)output->videoRefreshPeriod / (double)output->videoTimeScale;
        atomic_store(&dxc_link_period, dxc_seconds_to_ticks(seconds, base.numer, base.denom));
    }
    atomic_store(&dxc_link_target, output->hostTime);
    return kCVReturnSuccess;
}

// The display the window is on, or the main display before there is a window.
static CGDirectDisplayID dxc_window_display(void) {
    __block CGDirectDisplayID display = CGMainDisplayID();
    dxc_on_main(^{
        NSWindow *window = NSApp.mainWindow ?: NSApp.windows.firstObject;
        NSNumber *number = window.screen.deviceDescription[@"NSScreenNumber"];
        if (number != nil) {
            display = (CGDirectDisplayID)number.unsignedIntValue;
        }
    });
    return display;
}

static void dxc_link_follow_window(void) {
    CGDirectDisplayID display = dxc_window_display();
    if (display != dxc_link_display &&
        CVDisplayLinkSetCurrentCGDisplay(dxc_link, display) == kCVReturnSuccess) {
        dxc_link_display = display;
        // The old display's schedule says nothing about this one's.
        atomic_store(&dxc_link_target, 0);
        atomic_store(&dxc_link_period, 0);
    }
}

/**
 * When the frame drawn now will be on the screen, in nanoseconds of host time.
 *
 * Asked once a frame, on the thread that draws. Host time is the clock Rust's Instant reads
 * on macOS, so these times and the Host's are one clock.
 */
int64_t dxc_native_frame_time_nanos(void) {
    uint64_t now = mach_absolute_time();
    atomic_store(&dxc_link_asked, now);
    if (dxc_link == NULL) {
        if (CVDisplayLinkCreateWithActiveCGDisplays(&dxc_link) != kCVReturnSuccess) {
            dxc_link = NULL;
        } else {
            CVDisplayLinkSetOutputCallback(dxc_link, dxc_link_tick, NULL);
            dxc_link_display = 0;
        }
    }
    if (dxc_link != NULL && !CVDisplayLinkIsRunning(dxc_link)) {
        dxc_link_follow_window();
        CVDisplayLinkStart(dxc_link);
    }
    uint64_t at = dxc_frame_target(now, atomic_load(&dxc_link_target), atomic_load(&dxc_link_period));
    mach_timebase_info_data_t base = dxc_timebase();
    return dxc_ticks_to_nanos(at, base.numer, base.denom);
}

// Called from the loop's pump: stops the link a second after the last frame, so a window
// with nothing moving is not woken once a refresh, and keeps it on the window's display.
static void dxc_link_idle(void) {
    if (dxc_link == NULL || !CVDisplayLinkIsRunning(dxc_link)) {
        return;
    }
    mach_timebase_info_data_t base = dxc_timebase();
    uint64_t idle = mach_absolute_time() - atomic_load(&dxc_link_asked);
    if (dxc_ticks_to_nanos(idle, base.numer, base.denom) > 1000000000LL) {
        CVDisplayLinkStop(dxc_link);
    } else {
        dxc_link_follow_window();
    }
}
#pragma clang diagnostic pop

/**
 * Lets the window answer for itself for a moment.
 *
 * The thread that draws is the thread AppKit delivers on, so a frame that never gave the
 * run loop a turn would be a window that never heard a click. This is that turn: events
 * arrive, timers fire, and the queue above fills, all before the next frame is drawn.
 *
 * Returns straight away when there is nothing waiting, so a window with nothing happening
 * in it costs a call rather than the whole of [seconds].
 */
void dxc_native_pump(double seconds) {
    dxc_link_idle();
    // A native image on macOS runs main on a thread of its own and leaves the first thread
    // in a run loop, and AppKit refuses to take events from any thread but that one.
    dxc_on_main(^{
    @autoreleasepool {
        // The wait is done here, by the application, with a date in the future. That is
        // what reaches out to the window server for what has been pressed: asking only
        // for what has already arrived returns the events the toolkit makes for itself
        // and never a single click. The frame's length is how long it is willing to wait.
        NSDate *until = [NSDate dateWithTimeIntervalSinceNow:seconds];
        for (;;) {
            NSEvent *event = [NSApp nextEventMatchingMask:NSEventMaskAny
                                                untilDate:until
                                                   inMode:NSDefaultRunLoopMode
                                                  dequeue:YES];
            if (event == nil) {
                break;
            }
            [NSApp sendEvent:event];
            // Whatever else is waiting is taken without waiting again: one turn should
            // empty what has arrived rather than sleep once per event.
            until = NSDate.distantPast;
        }
    }
    });
}

/*
 * Answered here and does nothing.
 *
 * One piece of Kotlin drives every desktop and names them all, and a name nothing defines
 * is a link that fails on the platform whose linker asks. This one is how X11 draws inside
 * a resize; on this platform the layer is asked directly, from the view's own display.
 */
void dxc_native_set_frame_callback(void *callback, void *isolate_thread) {
    (void)callback;
    (void)isolate_thread;
}

/** Takes the oldest event, or answers zero when there is none. */
int32_t dxc_native_poll_event(struct dxc_event *out) {
    int32_t taken = 0;
    pthread_mutex_lock(&dxc_event_lock);
    if (dxc_event_count > 0) {
        *out = dxc_events[dxc_event_head];
        dxc_event_head = (dxc_event_head + 1) % DXC_EVENT_CAPACITY;
        dxc_event_count--;
        taken = 1;
    }
    pthread_mutex_unlock(&dxc_event_lock);
    return taken;
}

// What the input method is currently composing, and nil when nothing is.
//
// Kept because the input method asks for it back. Building a syllable out of letters
// means reading what is already there and replacing it, so a client that answers nothing
// is a client whose last letter has vanished: the method gives up on combining and
// commits each letter on its own. That is exactly what this looked like before the
// answer existed, with every consonant and vowel standing separately.
static NSString *dxc_marked_text;

// Whether the focused field is masked, a password (dxc_native_set_secure_text_input, #416):
// secure event input is on, the input method held to ASCII-capable sources, and Cut and Copy
// disabled while it is.
static int32_t dxc_secure_text_input;
void dxc_native_set_secure_text_input(int32_t on);

// Whether a key is being handed to the input context right now. An editing command that
// arrives while it is came from that key, which the scene has already been given as a
// key; one that arrives at any other time came from somewhere else and is passed on.
static BOOL dxc_in_key_down;
// Whether the input method handed the key being handled back as a command, which is how it
// says the key was not part of what it is composing.
static BOOL dxc_command_during_key;

// `DXC_KEY_LOG=1`: a line for each key AppKit delivered, each text an input method
// committed and each command it asked for, beside the lines the Kotlin side writes for
// what Compose was given.
static BOOL dxc_key_log(void) {
    static int cached = -1;
    if (cached < 0) {
        const char *value = getenv("DXC_KEY_LOG");
        cached = (value != NULL && strcmp(value, "1") == 0) ? 1 : 0;
    }
    return cached == 1;
}

static NSString *dxc_visible(NSString *text) {
    if (text == nil) return @"null";
    NSMutableString *out = [NSMutableString stringWithString:@"\""];
    for (NSUInteger i = 0; i < text.length; i++) {
        unichar c = [text characterAtIndex:i];
        if (c < 0x20 || c == 0x7F) [out appendFormat:@"\\u%04x", c];
        else [out appendFormat:@"%C", c];
    }
    [out appendString:@"\""];
    return out;
}

static void dxc_log_key(NSEvent *event, const char *what) {
    if (!dxc_key_log()) return;
    NSEventModifierFlags flags = event.modifierFlags;
    fprintf(stderr,
            "compose-rust key: nsevent %s keyCode=0x%x modifiers=%s%s%s%s characters=%s "
            "ignoringModifiers=%s\n",
            what, (unsigned)event.keyCode,
            (flags & NSEventModifierFlagCommand) ? "command+" : "",
            (flags & NSEventModifierFlagControl) ? "control+" : "",
            (flags & NSEventModifierFlagOption) ? "option+" : "",
            (flags & NSEventModifierFlagShift) ? "shift+" : "",
            dxc_visible(event.characters).UTF8String,
            dxc_visible(event.charactersIgnoringModifiers).UTF8String);
}

// Command with A, C, V, X or Z, Shift allowed for redo. Mirrors `isEditingShortcut` in
// MacKeys.kt, which the Kotlin/Native window calls and which the tests hold to this list.
static BOOL dxc_is_editing_shortcut(NSEvent *event) {
    NSEventModifierFlags flags = event.modifierFlags;
    if (!(flags & NSEventModifierFlagCommand)) return NO;
    if (flags & (NSEventModifierFlagControl | NSEventModifierFlagOption)) return NO;
    switch (event.keyCode) {
        case 0x00: case 0x08: case 0x09: case 0x07: case 0x06: return YES;
        default: return NO;
    }
}

/**
 * The view the window is filled with.
 *
 * It exists to receive. AppKit sends mouse and key events to the view under the pointer
 * and to the one holding focus, and a plain NSView answers none of them; everything here
 * turns one into a record and puts it on the queue above.
 */
// Where the caret is in the scene, in pixels from the top left, for the candidate window.
static float dxc_ime_spot_x;
static float dxc_ime_spot_y;

// The paths of the files last dragged over the window, NUL separated.
static NSString *dxc_dropped_paths;

// The text edit menu a right click puts up, described by the Kotlin side so that every
// window draws the same one from the same list. The wire form is the one
// dxc_native_context_menu takes: a line per entry, fields separated by a tab (id, enabled,
// a separator after it, the label).
static NSString *dxc_text_menu_spec = nil;
#define DXC_CUT_COMMAND 1
#define DXC_COPY_COMMAND 2
#define DXC_PASTE_COMMAND 3

void dxc_native_set_text_menu(const char *spec) {
    dxc_text_menu_spec = spec == NULL ? nil : [NSString stringWithUTF8String:spec];
}

static NSMenu *dxc_text_menu(id target) {
    if (dxc_text_menu_spec == nil) {
        return nil;
    }
    NSMenu *menu = [[NSMenu alloc] init];
    menu.autoenablesItems = YES;
    for (NSString *line in [dxc_text_menu_spec componentsSeparatedByString:@"\n"]) {
        NSArray<NSString *> *fields = [line componentsSeparatedByString:@"\t"];
        if (fields.count < 4) {
            continue;
        }
        NSMenuItem *item = [[NSMenuItem alloc] initWithTitle:fields[3]
                                                      action:@selector(dxcMenuCommand:)
                                               keyEquivalent:@""];
        item.tag = fields[0].integerValue;
        item.target = target;
        [menu addItem:item];
        if (fields[2].intValue != 0) {
            [menu addItem:NSMenuItem.separatorItem];
        }
    }
    return menu;
}

/** The lowest bar the window buttons are centred in: MACOS_LOWEST_TITLE_BAR in the common module. */
static const double DXC_LOWEST_TITLE_BAR = 28;

static const NSWindowButton dxc_window_buttons[3] = {
    NSWindowCloseButton, NSWindowMiniaturizeButton, NSWindowZoomButton};

/**
 * Keeps the close, minimise and zoom buttons centred in a bar lower than the system's, with public
 * calls only. The Kotlin/Native window's twin is MacosTitleBarButtons.
 *
 * AppKit has no setting for the buttons' height and lays the title bar out again whenever it
 * likes. A resize or a button's new frame is told, a new title or appearance is not, so the
 * buttons are also looked at before each commit of Core Animation, whose run loop observer has
 * order 2000000. scripts/check-macos-button-position.sh counts the frames in which a button is out
 * of place.
 */
@interface DxcBarButtons : NSObject {
    double _asked;
    double _ownCentre;  // where AppKit had the buttons, from the window's top
    CFRunLoopObserverRef _observer;
}
@property(weak) NSWindow *window;
/** The bar's height in points, or 0 while none is asked for or the window has no bar yet. */
@property(readonly) double height;
/** From the start of entering full screen to the end of leaving, when the buttons are AppKit's. */
@property BOOL fullScreen;
@end

@implementation DxcBarButtons
- (double)systemHeight {
    return self.window.frame.size.height - self.window.contentLayoutRect.size.height;
}
- (double)centreOf:(NSButton *)button {
    return self.window.frame.size.height - NSMidY([button.superview convertRect:button.frame toView:nil]);
}
- (void)placeAt:(double)centre {
    NSWindow *window = self.window;
    if (centre <= 0 || self.fullScreen || window == nil) return;
    for (int i = 0; i < 3; i++) {
        NSButton *button = [window standardWindowButton:dxc_window_buttons[i]];
        if (button.superview == nil) continue;
        double below = [self centreOf:button] - centre;
        if (fabs(below) < 0.25) continue;
        NSPoint origin = button.frame.origin;
        origin.y += button.superview.isFlipped ? -below : below;
        [button setFrameOrigin:origin];
    }
}
- (void)changed:(NSNotification *)note {
    (void)note;
    [self placeAt:_height / 2];
}
// Reads the system's bar, which the asked height is held to, and places the buttons. The bar's
// height is only right once the window has done the layout it owes.
- (void)settle {
    if (self.fullScreen || self.window == nil) return;
    [self.window layoutIfNeeded];
    double system = [self systemHeight];
    _height = _asked > 0 && system > 0 ? fmin(fmax(_asked, fmin(DXC_LOWEST_TITLE_BAR, system)), system) : 0;
    if (_height > 0 && _ownCentre == 0) {
        NSButton *close = [self.window standardWindowButton:NSWindowCloseButton];
        if (close.superview != nil) _ownCentre = [self centreOf:close];
    }
    [self placeAt:_height / 2];
}
- (void)follow:(double)points {
    _asked = points;
    [self settle];
    if (points <= 0) {
        // AppKit moves them only when it next lays the bar out, so they are put back here.
        [self placeAt:_ownCentre];
        [self stop];
    } else if (_observer == NULL) {
        [self watch];
    }
}
- (void)watch {
    NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
    [center addObserver:self selector:@selector(changed:) name:NSWindowDidResizeNotification object:self.window];
    // The title bar can move or grow under the buttons without changing their frames.
    NSMutableSet<NSView *> *views = [NSMutableSet set];
    for (int i = 0; i < 3; i++) {
        NSButton *button = [self.window standardWindowButton:dxc_window_buttons[i]];
        if (button == nil) continue;
        [views addObject:button];
        if (button.superview != nil) [views addObject:button.superview];
    }
    for (NSView *view in views) {
        view.postsFrameChangedNotifications = YES;
        [center addObserver:self selector:@selector(changed:) name:NSViewFrameDidChangeNotification object:view];
    }
    __weak DxcBarButtons *me = self;
    _observer = CFRunLoopObserverCreateWithHandler(
        NULL, kCFRunLoopBeforeWaiting | kCFRunLoopExit, true, 1999999,
        ^(CFRunLoopObserverRef observer, CFRunLoopActivity activity) {
            (void)observer;
            (void)activity;
            [me settle];
        });
    CFRunLoopAddObserver(CFRunLoopGetMain(), _observer, kCFRunLoopCommonModes);
}
- (void)stop {
    [NSNotificationCenter.defaultCenter removeObserver:self];
    if (_observer != NULL) {
        CFRunLoopObserverInvalidate(_observer);
        CFRelease(_observer);
        _observer = NULL;
    }
}
- (void)dealloc {
    [self stop];
}
@end

@interface DxcView : NSView <NSTextInputClient> {
@public
    BOOL _inSetFrameSize;
    BOOL _hasCachedTitleBar;
    float _cachedTitleBar[6];
    // The window is in full screen, or on its way in, with its content under the bar.
    BOOL _fullScreen;
    // Whether full screen hid the toolbar, which was showing, so that leaving shows it again.
    BOOL _fullScreenHidToolbar;
    // Keeps the window buttons in the application's own bar; nil while it gave no height.
    DxcBarButtons *_barButtons;
}
- (void)dxcRefreshTitleBar;
- (void)dxcSetBarHeight:(double)points;
- (void)dxcForgetBarButtons;
- (void)dxcBeginFullScreen;
- (void)dxcEndFullScreen;
- (void)dxcPushResize;
@end

// dxc_window_closed, declared above, is true once the window has been closed or the application
// was asked to quit, so the renderer knows to stop.
/** True when the user asked to close the window and the listener has not answered yet. */
static atomic_bool dxc_window_close_requested;
static atomic_bool dxc_window_key = true;

int32_t dxc_native_window_closed(void) {
    return atomic_load(&dxc_window_closed) ? 1 : 0;
}

int32_t dxc_native_window_take_close_requested(void) {
    return atomic_exchange(&dxc_window_close_requested, false) ? 1 : 0;
}

/**
 * The window's content view: a plain layer-backed view the Metal view fills and the native
 * view slots hang from, above it (appkit_native_views.h). The Metal view is layer-hosting (it
 * sets its own CAMetalLayer), and AppKit supports no subviews of such a view, so the slots
 * cannot hang from it. Not flipped: a slot's frame is flipped against its height.
 */
@interface DxcSlotRoot : NSView
@end

static void dxc_nv_reflow(void);

@implementation DxcSlotRoot
- (BOOL)isOpaque { return NO; }
// A slot is placed in pixels from the top left; points and the flip change with the window's
// scale and the root's height, so each slot is placed again from the region it was last given.
- (void)setFrameSize:(NSSize)size {
    [super setFrameSize:size];
    dxc_nv_reflow();
}
- (void)viewDidChangeBackingProperties {
    [super viewDidChangeBackingProperties];
    dxc_nv_reflow();
}
@end

/** The Metal view of [window]: the bottom view of its slot root, nil for any other window. */
static DxcView *dxc_scene_view(NSWindow *window) {
    NSView *content = window.contentView;
    if ([content isKindOfClass:[DxcView class]]) return (DxcView *)content;
    if (![content isKindOfClass:[DxcSlotRoot class]]) return nil;
    for (NSView *child in content.subviews) {
        if ([child isKindOfClass:[DxcView class]]) return (DxcView *)child;
    }
    return nil;
}

#include "appkit_native_views.h"

/** The window: tells the Kotlin side whenever the first responder may have moved. */
@interface DxcWindow : NSWindow
@end

@implementation DxcWindow
- (BOOL)makeFirstResponder:(NSResponder *)responder {
    BOOL made = [super makeFirstResponder:responder];
    dxc_nv_focus_maybe_moved();
    return made;
}
@end

// Hears the close button, which is the system's and not ours to draw or to wire up.
@interface DxcWindowDelegate : NSObject <NSWindowDelegate>
@end

@implementation DxcWindowDelegate
- (BOOL)windowShouldClose:(NSWindow *)sender {
    (void)sender;
    atomic_store(&dxc_window_close_requested, true);
    return NO;
}
- (void)windowWillClose:(NSNotification *)notification {
    atomic_store(&dxc_window_closed, true);
}
- (void)windowDidBecomeKey:(NSNotification *)notification {
    atomic_store(&dxc_window_key, true);
    dxc_nv_focus_maybe_moved();
}
- (void)windowDidResignKey:(NSNotification *)notification {
    atomic_store(&dxc_window_key, false);
    dxc_nv_focus_maybe_moved();
}
- (void)windowDidResize:(NSNotification *)notification {
    NSWindow *window = notification.object;
    [dxc_scene_view(window) dxcRefreshTitleBar];
}
- (void)windowWillEnterFullScreen:(NSNotification *)notification {
    NSWindow *window = notification.object;
    [dxc_scene_view(window) dxcBeginFullScreen];
}
- (void)windowDidFailToEnterFullScreen:(NSWindow *)window {
    [dxc_scene_view(window) dxcEndFullScreen];
}
- (void)windowDidEnterFullScreen:(NSNotification *)notification {
    NSWindow *window = notification.object;
    [dxc_scene_view(window) dxcRefreshTitleBar];
}
- (void)windowDidExitFullScreen:(NSNotification *)notification {
    NSWindow *window = notification.object;
    [dxc_scene_view(window) dxcRefreshTitleBar];
    [dxc_scene_view(window) dxcEndFullScreen];
}
@end

// The shape of a pointer, as a number both sides agree on. A name would be a string
// crossing every time the pointer moved over a different control.
enum {
    DXC_CURSOR_ARROW = 0,
    DXC_CURSOR_HAND = 1,
    DXC_CURSOR_TEXT = 2,
    DXC_CURSOR_CROSSHAIR = 3,
    DXC_CURSOR_RESIZE_LEFT_RIGHT = 4,
    DXC_CURSOR_RESIZE_UP_DOWN = 5,
};

/**
 * Sets the shape of the pointer over this window.
 *
 * Called from the thread the scene runs on, because that is where a control decides what
 * the pointer should look like over it, and done on the main thread because the cursor
 * belongs to the window.
 */
void dxc_native_set_cursor(int32_t shape) {
    dxc_on_main(^{
        NSCursor *cursor = nil;
        switch (shape) {
            case DXC_CURSOR_HAND: cursor = NSCursor.pointingHandCursor; break;
            case DXC_CURSOR_TEXT: cursor = NSCursor.IBeamCursor; break;
            case DXC_CURSOR_CROSSHAIR: cursor = NSCursor.crosshairCursor; break;
            case DXC_CURSOR_RESIZE_LEFT_RIGHT: cursor = NSCursor.resizeLeftRightCursor; break;
            case DXC_CURSOR_RESIZE_UP_DOWN: cursor = NSCursor.resizeUpDownCursor; break;
            default: cursor = NSCursor.arrowCursor; break;
        }
        [cursor set];
    });
}

// The buttons held when an event of this type happened, from what the system has down as the event
// is read. An application that was busy reads an event late, and by then the button may have come
// up or gone down. A plain move is only ever sent with no button down, and a drag has at least its
// own. A scene told otherwise makes a press or a release of its own, in the wrong place, and drops
// the real one as a repeat. The Kotlin/Native window's heldAtEvent is the same.
static int32_t dxc_held_at_event(NSEventType type, NSInteger button, int32_t pressed) {
    switch (type) {
        case NSEventTypeMouseMoved: return 0;
        case NSEventTypeLeftMouseDragged: return pressed | 1 << 0;
        case NSEventTypeRightMouseDragged: return pressed | 1 << 1;
        case NSEventTypeOtherMouseDragged: return button >= 2 && button <= 4 ? pressed | 1 << button : pressed;
        default: return pressed;
    }
}

@implementation DxcView

- (BOOL)acceptsFirstResponder { return YES; }
- (BOOL)isFlipped { return YES; }

// The click that brings a window forward is delivered as well as being spent on the
// bringing. Without this the first press on a control nobody has focused yet is eaten by
// the activation, which reads to the reader as a control that ignored them once.
- (BOOL)acceptsFirstMouse:(NSEvent *)event { return YES; }

- (void)dxcSend:(int32_t)kind event:(NSEvent *)event {
    NSPoint where = [self convertPoint:event.locationInWindow fromView:nil];
    // In pixels, like the scene the events are given to: the view works in points, and a
    // scene that is twice as many pixels across as points would otherwise hear every
    // click at half the distance from the corner.
    CGFloat scale = self.window.backingScaleFactor > 0 ? self.window.backingScaleFactor : 1;
    struct dxc_event record;
    memset(&record, 0, sizeof record);
    record.kind = kind;
    record.x = (float)(where.x * scale);
    record.y = (float)(where.y * scale);
    // Only a mouse event has a button number; asking a key for it throws.
    NSInteger button = event.type == NSEventTypeOtherMouseDragged ? event.buttonNumber : 0;
    record.buttons = dxc_held_at_event(event.type, button, (int32_t)NSEvent.pressedMouseButtons);
    // Control held with the primary button is a right click on this platform, and a
    // trackpad set to click with two fingers sends the right button itself. The release
    // is marked the same as its press, whatever is held by then.
    static BOOL secondary_held;
    if (event.type == NSEventTypeRightMouseDown ||
        (event.type == NSEventTypeLeftMouseDown &&
         (event.modifierFlags & NSEventModifierFlagControl))) {
        secondary_held = YES;
        record.buttons |= DXC_SECONDARY_BUTTON;
    } else if (secondary_held &&
               (event.type == NSEventTypeRightMouseUp || event.type == NSEventTypeLeftMouseUp)) {
        secondary_held = NO;
        record.buttons |= DXC_SECONDARY_BUTTON;
    } else if (event.type == NSEventTypeOtherMouseDown || event.type == NSEventTypeOtherMouseUp) {
        // AppKit numbers the buttons past the right one: 2 middle, 3 back, 4 forward.
        record.buttons |= event.buttonNumber == 2 ? DXC_MIDDLE_BUTTON
                        : event.buttonNumber == 3 ? DXC_BACK_BUTTON
                        : event.buttonNumber == 4 ? DXC_FORWARD_BUTTON : 0;
    }
    record.modifiers = (int32_t)event.modifierFlags;
    record.time_millis = (int64_t)(event.timestamp * 1000.0);
    if (kind == DXC_EVENT_APPKIT_SCROLL) {
        // AppKit's own numbers: what they become is decided once, in Kotlin. The travel rides in
        // the two fields the pointer uses, because a scroll has no position of its own.
        record.x = (float)event.scrollingDeltaX;
        record.y = (float)event.scrollingDeltaY;
        record.key_code = (int32_t)event.phase;
        record.code_point = (int32_t)event.momentumPhase;
        if (event.hasPreciseScrollingDeltas) record.buttons |= DXC_SCROLL_PRECISE;
    }
    // A flagsChanged: event has no characters; asking for them throws.
    if (kind == DXC_EVENT_FLAGS_CHANGED) record.key_code = (int32_t)event.keyCode;
    if (kind == DXC_EVENT_KEY_DOWN || kind == DXC_EVENT_KEY_UP) {
        record.key_code = (int32_t)event.keyCode;
        NSString *typed = event.charactersIgnoringModifiers;
        record.code_point = typed.length > 0 ? (int32_t)[typed characterAtIndex:0] : 0;
    }
    dxc_push_event(record);
}

// A move over a shown native view slot is the slot's: the scene hears the pointer leave for it
// once, and come back, instead (appkit_native_views.h).
- (void)mouseMoved:(NSEvent *)event {
    if (!dxc_nv_scene_hears_move(self, event.locationInWindow)) return;
    [self dxcSend:DXC_EVENT_POINTER_MOVE event:event];
}
- (void)mouseDragged:(NSEvent *)event { [self dxcSend:DXC_EVENT_POINTER_MOVE event:event]; }
- (void)mouseDown:(NSEvent *)event { [self dxcSend:DXC_EVENT_POINTER_DOWN event:event]; }
- (void)mouseUp:(NSEvent *)event { [self dxcSend:DXC_EVENT_POINTER_UP event:event]; }
- (void)rightMouseDragged:(NSEvent *)event { [self dxcSend:DXC_EVENT_POINTER_MOVE event:event]; }
- (void)otherMouseDown:(NSEvent *)event { [self dxcSend:DXC_EVENT_POINTER_DOWN event:event]; }
- (void)otherMouseUp:(NSEvent *)event { [self dxcSend:DXC_EVENT_POINTER_UP event:event]; }
- (void)otherMouseDragged:(NSEvent *)event { [self dxcSend:DXC_EVENT_POINTER_MOVE event:event]; }
// The press goes to the scene first, so the field under the pointer takes focus and a word
// under it can be selected the way a click would. Then, only where a text menu was set
// (dxc_native_set_text_menu), the window's own menu comes up under the pointer. The
// AppKitWindowPlatform sets none: Compose's menu is put up through dxc_native_context_menu
// instead, and one of the window's own would be a second menu. A menu's tracking swallows
// the release, so it is sent here, after any menu has gone, or the scene would go on
// believing a button is held down.
- (void)rightMouseDown:(NSEvent *)event {
    [self dxcSend:DXC_EVENT_POINTER_DOWN event:event];
    NSMenu *menu = dxc_text_menu(self);
    if (menu != nil) {
        [NSMenu popUpContextMenu:menu withEvent:event forView:self];
    }
    [self dxcSend:DXC_EVENT_POINTER_UP event:event];
}
- (void)rightMouseUp:(NSEvent *)event { }

// An entry of the text menu. Nothing is done here beyond saying which: the key presses it
// stands for are made on the Kotlin side, so an input method's composition is untouched
// and the field that has focus receives them as it would from the keyboard.
- (void)dxcMenuCommand:(NSMenuItem *)item {
    struct dxc_event record;
    memset(&record, 0, sizeof record);
    record.kind = DXC_EVENT_MENU_COMMAND;
    record.key_code = (int32_t)item.tag;
    dxc_push_event(record);
}

// Paste is greyed out while the clipboard holds no text. Everything else stays available:
// whether there is a selection to cut or copy is the field's to know, except in a masked
// field, where Cut and Copy are disabled, in the menu bar's Edit menu and in the window's own.
- (BOOL)validateMenuItem:(NSMenuItem *)item {
    if (dxc_secure_text_input) {
        if (item.action == @selector(cut:) || item.action == @selector(copy:)) return NO;
        if (item.action == @selector(dxcMenuCommand:) &&
            (item.tag == DXC_CUT_COMMAND || item.tag == DXC_COPY_COMMAND)) return NO;
    }
    if (item.action == @selector(dxcMenuCommand:) && item.tag == DXC_PASTE_COMMAND) {
        return [NSPasteboard.generalPasteboard stringForType:NSPasteboardTypeString] != nil;
    }
    return YES;
}
- (void)scrollWheel:(NSEvent *)event { [self dxcSend:DXC_EVENT_APPKIT_SCROLL event:event]; }
// Both, and in this order. The key itself is what arrows, Enter and backspace are read
// as, and the input context is what turns the rest into text: it answers with
// `insertText:` for a letter and with `setMarkedText:` while a syllable is still being
// built. A path that only queued the key would type English and lose every language that
// composes.
//
// Not the input context when Command is held. A Command key is a shortcut and types
// nothing, and an input method shown one can commit what it was composing or answer with
// the bare letter. The same rule as `reachesInputMethod` in MacKeys.kt.
//
// The other order while something is being composed: the input method first, and the key
// only if the input method gives it back. An arrow with a Korean syllable marked makes it
// commit the syllable and hand the arrow back as a command, so the scene reads the commit
// and then the key, and the caret moves from the end of the finished syllable. Queued the
// other way round, the key moved the caret under an open composition and the commit that
// followed pulled it back. A key the input method keeps (the next letter, or an arrow
// inside a Japanese conversion) is not the scene's at all. The same rule as
// `keyIsLeftForScene` in MacKeys.kt.
- (void)keyDown:(NSEvent *)event {
    dxc_log_key(event, "down");
    BOOL to_input_method = (event.modifierFlags & NSEventModifierFlagCommand) == 0;
    if (to_input_method && dxc_marked_text.length > 0) {
        dxc_command_during_key = NO;
        dxc_in_key_down = YES;
        BOOL handled = [self.inputContext handleEvent:event];
        dxc_in_key_down = NO;
        if (dxc_key_log()) {
            fprintf(stderr, "compose-rust key: composing key handled=%d command=%d\n",
                    handled ? 1 : 0, dxc_command_during_key ? 1 : 0);
        }
        if (!handled || dxc_command_during_key) [self dxcSend:DXC_EVENT_KEY_DOWN event:event];
        return;
    }
    [self dxcSend:DXC_EVENT_KEY_DOWN event:event];
    if (!to_input_method) return;
    dxc_in_key_down = YES;
    [self.inputContext handleEvent:event];
    dxc_in_key_down = NO;
}

// The editing shortcuts, claimed before the menu bar sees them. AppKit offers a Command
// key to the menu bar first, the Edit menu holds the same keys, and its item sent
// `selectAll:` looking for a responder rather than letting the key arrive as a key: that
// is how Command A did nothing. The key goes to the scene, whose own mapping knows what
// it means. Every other Command key, Quit and Hide among them, is left to the menu.
- (BOOL)performKeyEquivalent:(NSEvent *)event {
    if (event.type == NSEventTypeKeyDown && self.window.firstResponder == self &&
        dxc_is_editing_shortcut(event)) {
        [self keyDown:event];
        // AppKit sends no key up for a key that was held with Command, so it is written
        // here, where the press was, rather than left out for the scene to wait on.
        dxc_log_key(event, "up (synthesised)");
        [self dxcSend:DXC_EVENT_KEY_UP event:event];
        return YES;
    }
    return [super performKeyEquivalent:event];
}

- (void)dxcEditCommand:(SEL)selector {
    NSString *name = NSStringFromSelector(selector);
    if (dxc_key_log()) {
        fprintf(stderr, "compose-rust key: edit command %s\n", name.UTF8String);
    }
    [self dxcSendText:DXC_EVENT_EDIT_COMMAND string:name];
}

// The Edit menu's items and the context menu's, by the selectors AppKit sends them as.
- (void)selectAll:(id)sender { [self dxcEditCommand:_cmd]; }
- (void)copy:(id)sender { [self dxcEditCommand:_cmd]; }
- (void)cut:(id)sender { [self dxcEditCommand:_cmd]; }
- (void)paste:(id)sender { [self dxcEditCommand:_cmd]; }
- (void)undo:(id)sender { [self dxcEditCommand:_cmd]; }
- (void)redo:(id)sender { [self dxcEditCommand:_cmd]; }
- (void)keyUp:(NSEvent *)event {
    dxc_log_key(event, "up");
    [self dxcSend:DXC_EVENT_KEY_UP event:event];
}

- (void)flagsChanged:(NSEvent *)event {
    [self dxcSend:DXC_EVENT_FLAGS_CHANGED event:event];
    [super flagsChanged:event];
}

#pragma mark - Files dragged onto the window

// What a drag is carrying, written into an event the same way text is.
//
// Only files. A drag of anything else is refused rather than delivered as an empty list,
// because a window that accepts a drag and then does nothing with it is worse than one
// that never offered.
- (void)dxcSendPaths:(int32_t)kind info:(id<NSDraggingInfo>)info {
    NSArray<NSURL *> *urls = [info.draggingPasteboard
        readObjectsForClasses:@[NSURL.class]
                      options:@{NSPasteboardURLReadingFileURLsOnlyKey: @YES}];
    NSMutableArray<NSString *> *paths = [NSMutableArray arrayWithCapacity:urls.count];
    for (NSURL *url in urls) {
        if (url.path != nil) {
            [paths addObject:url.path];
        }
    }
    // NUL, because it is the one byte no path on any desktop may contain.
    NSString *joined = [paths componentsJoinedByString:@"\0"];
    // Where the drag is, in the same pixels the pointer is reported in, so the renderer
    // can tell which drop target the files are over.
    NSPoint where = [self convertPoint:info.draggingLocation fromView:nil];
    CGFloat scale = self.window.backingScaleFactor > 0 ? self.window.backingScaleFactor : 1;
    struct dxc_event record;
    memset(&record, 0, sizeof record);
    record.kind = kind;
    record.x = (float)(where.x * scale);
    record.y = (float)(where.y * scale);
    // The paths themselves wait here, not in the event: an event has room for a syllable
    // and a list of paths is longer than that by a long way. They are read once the event
    // has been heard.
    @synchronized ([NSApplication class]) {
        dxc_dropped_paths = joined;
    }
    dxc_push_event(record);
}

- (NSDragOperation)draggingEntered:(id<NSDraggingInfo>)sender {
    [self dxcSendPaths:DXC_EVENT_FILES_ENTERED info:sender];
    return NSDragOperationCopy;
}

// Said again as the files move, so the renderer can tell which node they are over.
- (NSDragOperation)draggingUpdated:(id<NSDraggingInfo>)sender {
    [self dxcSendPaths:DXC_EVENT_FILES_ENTERED info:sender];
    return NSDragOperationCopy;
}

- (void)draggingExited:(id<NSDraggingInfo>)sender {
    struct dxc_event record;
    memset(&record, 0, sizeof record);
    record.kind = DXC_EVENT_FILES_EXITED;
    dxc_push_event(record);
}

- (BOOL)performDragOperation:(id<NSDraggingInfo>)sender {
    [self dxcSendPaths:DXC_EVENT_FILES_DROPPED info:sender];
    return YES;
}

#pragma mark - NSAccessibility

// The window's contents, as elements rather than as pixels.
//
// A reader who cannot see the window gets this and nothing else, so an empty answer is a
// window that appears to contain nothing at all. What is in it is whatever the scene last
// pushed.
- (NSArray *)accessibilityChildren { return dxc_ax_children(self); }
- (NSArray *)accessibilityChildrenInNavigationOrder { return self.accessibilityChildren; }
- (NSAccessibilityRole)accessibilityRole { return NSAccessibilityGroupRole; }
- (BOOL)isAccessibilityElement { return YES; }

#pragma mark - NSTextInputClient

// What the input method is building, if anything. Held as a range over the text it gave
// us rather than over the field's contents, because the field is on the other side of the
// boundary and answering for it would mean asking across on every keystroke.
- (BOOL)hasMarkedText { return dxc_marked_text.length > 0; }
- (NSRange)markedRange {
    return dxc_marked_text.length > 0 ?
        NSMakeRange(0, dxc_marked_text.length) : NSMakeRange(NSNotFound, 0);
}
// Where the caret is, and "nowhere this client can say" when nothing is being composed.
//
// Said as not-found rather than as zero. Zero is a real place, and an input method told
// the caret is at the start of a document it cannot read decides the client is not one it
// can compose into: it stops marking and commits every letter on its own, which is what
// this looked like with a zero here.
- (NSRange)selectedRange {
    return dxc_marked_text.length > 0 ?
        NSMakeRange(dxc_marked_text.length, 0) : NSMakeRange(NSNotFound, 0);
}
- (NSArray<NSAttributedStringKey> *)validAttributesForMarkedText { return @[]; }

- (void)dxcSendText:(int32_t)kind string:(NSString *)text {
    struct dxc_event record;
    memset(&record, 0, sizeof record);
    record.kind = kind;
    const char *utf8 = text.UTF8String;
    if (utf8 != NULL) {
        strncpy(record.text, utf8, DXC_TEXT_BYTES - 1);
    }
    dxc_push_event(record);
}

- (void)insertText:(id)string replacementRange:(NSRange)replacementRange {
    NSString *text = [string isKindOfClass:NSAttributedString.class] ?
        ((NSAttributedString *)string).string : (NSString *)string;
    dxc_marked_text = nil;
    if (dxc_key_log()) {
        fprintf(stderr, "compose-rust key: insertText %s\n", dxc_visible(text).UTF8String);
    }
    // Control characters are taken out on the other side, by `insertableText`, which the
    // Kotlin/Native window calls too.
    [self dxcSendText:DXC_EVENT_TEXT_COMMIT string:text];
}

- (void)setMarkedText:(id)string
        selectedRange:(NSRange)selectedRange
     replacementRange:(NSRange)replacementRange {
    NSString *text = [string isKindOfClass:NSAttributedString.class] ?
        ((NSAttributedString *)string).string : (NSString *)string;
    dxc_marked_text = text.length > 0 ? text : nil;
    [self dxcSendText:DXC_EVENT_TEXT_COMPOSE string:text];
}

// The reader backed out of what was being composed. An empty composition ends it without
// putting anything in the field.
- (void)unmarkText {
    dxc_marked_text = nil;
    [self dxcSendText:DXC_EVENT_TEXT_COMPOSE string:@""];
}

// What is being composed, when asked for it back.
//
// Only the marked text. The field's own contents are on the other side of the boundary
// and answering for them would mean asking across on every keystroke, which is the cost
// the whole arrangement is avoiding. An input method that wants more than it is composing
// is asking about text it did not write.
- (NSAttributedString *)attributedSubstringForProposedRange:(NSRange)range
                                                actualRange:(NSRangePointer)actualRange {
    if (dxc_marked_text == nil) {
        return nil;
    }
    NSRange available = NSMakeRange(0, dxc_marked_text.length);
    NSRange wanted = NSIntersectionRange(range, available);
    if (wanted.length == 0) {
        return nil;
    }
    if (actualRange != NULL) {
        *actualRange = wanted;
    }
    return [[NSAttributedString alloc] initWithString:[dxc_marked_text substringWithRange:wanted]];
}

- (NSUInteger)characterIndexForPoint:(NSPoint)point { return NSNotFound; }

// Where the candidate list is put. The caret's own place is on the other side of the
// boundary; until it is asked for, the top left of the view keeps the list on screen and
// near enough to read, which is better than the bottom of the display.
- (NSRect)firstRectForCharacterRange:(NSRange)range actualRange:(NSRangePointer)actualRange {
    // Where the caret is, so the input method's candidate window opens beside what is
    // being typed. The renderer reports it in the scene's pixels.
    CGFloat scale = self.window.backingScaleFactor > 0 ? self.window.backingScaleFactor : 1;
    NSRect local = NSMakeRect(dxc_ime_spot_x / scale, dxc_ime_spot_y / scale, 1, 20);
    NSRect windowRect = [self convertRect:local toView:nil];
    return [self.window convertRectToScreen:windowRect];
}

// Keys that mean an action rather than a letter. One that came from the key being handled
// was queued as a key already and the field reads it there, through Compose's own macOS
// mapping, which gives Control A the meaning `moveToBeginningOfLine:` has; doing it again
// here would do it twice. A command from anywhere else is passed on, by name. Answering at
// all is what stops AppKit from sounding the alert for every arrow key.
- (void)doCommandBySelector:(SEL)selector {
    if (dxc_key_log()) {
        fprintf(stderr, "compose-rust key: doCommandBySelector %s during-key=%d\n",
                NSStringFromSelector(selector).UTF8String, dxc_in_key_down ? 1 : 0);
    }
    if (dxc_in_key_down) {
        dxc_command_during_key = YES;
        return;
    }
    [self dxcSendText:DXC_EVENT_EDIT_COMMAND string:NSStringFromSelector(selector)];
}

// Without a tracking area the view hears a moving pointer only while a button is held,
// and hover is half of what a desktop control does.
// The window moved to a screen of another density, or its screen changed density, with no
// change of size in points. The layer is given the new scale and a drawable to match, and
// the scene hears the new size in pixels through the queue, which also asks it for a frame:
// without one the last frame stays up, scaled by the window server, until something else
// asks for one, and a window taken from a 1x screen to a 2x one shows a soft picture.
- (void)viewDidChangeBackingProperties {
    [super viewDidChangeBackingProperties];
    if (![self.layer isKindOfClass:[CAMetalLayer class]]) return;
    CAMetalLayer *layer = (CAMetalLayer *)self.layer;
    CGFloat scale = self.window.backingScaleFactor > 0 ? self.window.backingScaleFactor : 1;
    NSSize size = self.bounds.size;
    CGSize drawable = CGSizeMake(size.width * scale, size.height * scale);
    if (layer.contentsScale == scale && CGSizeEqualToSize(layer.drawableSize, drawable)) return;
    layer.contentsScale = scale;
    layer.drawableSize = drawable;
    [self dxcPushResize];
}

// Tells the scene the window's size in pixels, which is also when it reads the title bar again.
- (void)dxcPushResize {
    CGSize drawable = ((CAMetalLayer *)self.layer).drawableSize;
    struct dxc_event record;
    memset(&record, 0, sizeof record);
    record.kind = DXC_EVENT_RESIZE;
    record.x = (float)drawable.width;
    record.y = (float)drawable.height;
    dxc_push_event(record);
}

// AppKit draws an opaque toolbar band across the top of a full screen window even when the
// toolbar is empty and the windowed title bar is transparent. It is hidden before AppKit lays
// the Space out, and the title bar measures as none until full screen ends: the buttons keep
// their frames while they are off the screen, so asking AppKit would still give the bar. A
// window that kept the system's title bar has nothing under it and is left alone.
- (void)dxcForgetBarButtons {
    [_barButtons stop];
    _barButtons = nil;
}

// The height of the application's own bar, or 0 for the system's.
- (void)dxcSetBarHeight:(double)points {
    NSWindow *window = self.window;
    if (window == nil || (window.styleMask & NSWindowStyleMaskFullSizeContentView) == 0) return;
    if (points <= 0 && _barButtons == nil) return;
    if (_barButtons == nil) {
        _barButtons = [[DxcBarButtons alloc] init];
        _barButtons.window = window;
        _barButtons.fullScreen = _fullScreen;
    }
    [_barButtons follow:points];
    if (points <= 0) _barButtons = nil;
    [self dxcRefreshTitleBar];
    [self dxcPushResize];
}

- (void)dxcBeginFullScreen {
    NSWindow *window = self.window;
    if (_fullScreen || (window.styleMask & NSWindowStyleMaskFullSizeContentView) == 0) return;
    _fullScreen = YES;
    _barButtons.fullScreen = YES;
    _fullScreenHidToolbar = window.toolbar != nil && window.toolbar.visible;
    if (_fullScreenHidToolbar) window.toolbar.visible = NO;
    [self dxcPushResize];
}

// Full screen ended, or AppKit could not enter it. The window's last resize comes before this,
// so the scene is told once more and reads the windowed bar.
- (void)dxcEndFullScreen {
    if (!_fullScreen) return;
    _fullScreen = NO;
    _barButtons.fullScreen = NO;
    if (_fullScreenHidToolbar) self.window.toolbar.visible = YES;
    _fullScreenHidToolbar = NO;
    [self dxcRefreshTitleBar];
    [self dxcPushResize];
}

// Reads the title bar geometry once AppKit has laid the window out. Never called inside
// setFrameSize:, because AppKit updates window.frame before window.contentLayoutRect and a
// read in between inflates the bar height by the change in window height.
- (void)dxcRefreshTitleBar {
    NSWindow *window = self.window;
    if (window == nil || _inSetFrameSize) {
        return;
    }
    [window layoutIfNeeded];
    [_barButtons settle];
    _cachedTitleBar[0] = (float)window.frame.size.height;
    _cachedTitleBar[1] = _barButtons.height > 0
        ? (float)(window.frame.size.height - _barButtons.height)
        : (float)window.contentLayoutRect.size.height;
    _cachedTitleBar[2] = -1;
    _cachedTitleBar[3] = -1;
    NSButton *close = [window standardWindowButton:NSWindowCloseButton];
    NSButton *zoom = [window standardWindowButton:NSWindowZoomButton];
    if (close != nil && zoom != nil) {
        _cachedTitleBar[2] = (float)close.frame.origin.x;
        _cachedTitleBar[3] = (float)NSMaxX(zoom.frame);
    }
    _cachedTitleBar[4] = window.toolbar != nil ? 1 : 0;
    _cachedTitleBar[5] = (float)NSProcessInfo.processInfo.operatingSystemVersion.majorVersion;
    _hasCachedTitleBar = YES;
}

// The window changed size. The layer is told first, because a drawable handed out at the
// old size would be drawn into at the new one, and the scene is told through the queue so
// that it changes its mind between frames rather than during one.
- (void)setFrameSize:(NSSize)size {
    BOOL wasInSetFrameSize = _inSetFrameSize;
    _inSetFrameSize = YES;
    CAMetalLayer *layer = [self.layer isKindOfClass:[CAMetalLayer class]]
        ? (CAMetalLayer *)self.layer : nil;
    BOOL prevPresentsWithTransaction = layer != nil ? layer.presentsWithTransaction : NO;
    if (layer != nil) {
        layer.presentsWithTransaction = YES;
    }
    NSSize old_size = self.frame.size;
    [super setFrameSize:size];
    dxc_vprobe_set_frame(old_size, size);
    CGFloat scale = self.window.backingScaleFactor > 0 ? self.window.backingScaleFactor : 1;
    [CATransaction begin];
    [CATransaction setDisableActions:YES];
    layer.contentsScale = scale;
    layer.drawableSize = CGSizeMake(size.width * scale, size.height * scale);
    [CATransaction commit];

    struct dxc_event record;
    memset(&record, 0, sizeof record);
    record.kind = DXC_EVENT_RESIZE;
    record.x = (float)(size.width * scale);
    record.y = (float)(size.height * scale);
    dxc_push_event(record);

    dxc_resize_step(&dxc_resize_stats, (int32_t)record.x, (int32_t)record.y);

    // Drawn now, at the size the view just became. The frame loop is not running while
    // an edge is dragged, so waiting for it leaves the layer showing the last frame
    // scaled to fit. Skipped before the renderer has registered, which covers the sizes
    // the window takes while it is being made.
    if (dxc_draw_frame != NULL) {
        uint64_t begun = mach_absolute_time();
        dxc_vprobe_via = "set-frame";
        dxc_draw_frame(dxc_draw_thread);
        dxc_vprobe_via = "loop";
        int64_t spent = (int64_t)(mach_absolute_time() - begun);
        dxc_resize_stats.callback_ticks += spent;
        if (spent > dxc_resize_stats.callback_max_ticks) {
            dxc_resize_stats.callback_max_ticks = spent;
        }
    }
    if (layer != nil && !self.inLiveResize) {
        layer.presentsWithTransaction = prevPresentsWithTransaction;
    }
    _inSetFrameSize = wasInSetFrameSize;
}

- (void)viewWillStartLiveResize {
    [super viewWillStartLiveResize];
    if ([self.layer isKindOfClass:[CAMetalLayer class]]) {
        ((CAMetalLayer *)self.layer).presentsWithTransaction = YES;
    }
}

- (void)viewDidEndLiveResize {
    [super viewDidEndLiveResize];
    if ([self.layer isKindOfClass:[CAMetalLayer class]]) {
        ((CAMetalLayer *)self.layer).presentsWithTransaction = NO;
    }
    dxc_native_resize_report();
}

- (void)updateTrackingAreas {
    for (NSTrackingArea *area in self.trackingAreas) {
        [self removeTrackingArea:area];
    }
    NSTrackingAreaOptions options = NSTrackingMouseMoved | NSTrackingActiveInKeyWindow |
        NSTrackingInVisibleRect;
    [self addTrackingArea:[[NSTrackingArea alloc] initWithRect:self.bounds
                                                      options:options
                                                        owner:self
                                                     userInfo:nil]];
    [super updateTrackingAreas];
}

@end

struct dxc_native_window {
    void *window;
    void *view;
    void *device;
    void *queue;
    void *layer;
};

// What the application asked of its window, held until the window is made.
//
// A struct filled in by a separate call rather than more arguments to the open call,
// because the open call is also the one a probe makes with nothing to ask for, and the
// defaults below are what that probe has always got.
static struct {
    int32_t resizable;
    int32_t min_width;
    int32_t min_height;
    int32_t system_chrome;
    int32_t backdrop;
    // How the title bar is built, as MacosWindowChrome.kt decides it for both macOS
    // windows. The defaults are its answer for a window that asked for nothing.
    int32_t full_size_content;
    int32_t transparent_title_bar;
    int32_t title_hidden;
    int32_t unified_toolbar;
} dxc_options = {1, 0, 0, 0, 0, 1, 1, 1, 1};

/**
 * Says how the next window should be made. Called once, before it is opened.
 *
 * `system_chrome` keeps the ordinary title bar above the content. Without it the content
 * runs under a transparent bar and the system's three buttons stay where they are, which
 * is the look every window of this renderer has had. `backdrop` puts what is behind the
 * window under the page, for a design that draws glass.
 */
void dxc_native_window_configure(
    int32_t resizable,
    int32_t min_width,
    int32_t min_height,
    int32_t system_chrome,
    int32_t backdrop
) {
    dxc_options.resizable = resizable;
    dxc_options.min_width = min_width;
    dxc_options.min_height = min_height;
    dxc_options.system_chrome = system_chrome;
    dxc_options.backdrop = backdrop;
}

/**
 * Says how the next window's title bar is built. Called once, before it is opened, with
 * the values `MacosWindowChrome` chose; the Kotlin/Native window applies the same ones.
 */
void dxc_native_window_chrome(
    int32_t full_size_content,
    int32_t transparent_title_bar,
    int32_t title_hidden,
    int32_t unified_toolbar
) {
    dxc_options.full_size_content = full_size_content;
    dxc_options.transparent_title_bar = transparent_title_bar;
    dxc_options.title_hidden = title_hidden;
    dxc_options.unified_toolbar = unified_toolbar;
}

/**
 * Opens a window with a Metal layer filling it.
 *
 * Returns zero on success, one or two for unavailable Metal resources, and three if the
 * process cannot be registered as a foreground application.
 */
#include "appkit_resize_soak.h"

/**
 * Where the resize soak is (see appkit_resize_soak.h), which the renderer polls to know
 * when to print its heap line and when to collect. Defined here, with the other names the
 * renderer reaches, rather than in the header.
 */
int32_t dxc_native_soak_state(void) { return dxc_soak_state; }

int32_t dxc_native_process_footprint_mb(void) { return dxc_idle_soak_footprint_mb(); }

int32_t dxc_native_process_resident_mb(void) { return dxc_idle_soak_resident_mb(); }

int32_t dxc_native_metal_allocated_mb(void *device_pointer) {
    return dxc_idle_soak_metal_allocated_mb(device_pointer);
}

void dxc_native_idle_soak_breakdown(int32_t elapsed_s, int32_t is_end) {
    dxc_idle_soak_breakdown(elapsed_s, is_end);
}

int32_t dxc_native_window_open(
    const char *title,
    int32_t width,
    int32_t height,
    struct dxc_native_window *out
) {
    __block int32_t status = 0;
    dxc_on_main(^{
    @autoreleasepool {
        // This library is loaded by a command-line executable, which the process manager
        // initially treats as a background process. AppKit's activation policy changes
        // the application's Dock/menu behavior; the process manager also has to know
        // that this executable owns a foreground window. AWT performs this registration
        // for its own window, but the headless path bypasses it.
        ProcessSerialNumber process = {0, kCurrentProcess};
        OSStatus transformed =
            TransformProcessType(&process, kProcessTransformToForegroundApplication);
        if (transformed != noErr) {
            // Not fatal. The application's activation policy is set to regular below,
            // which is what makes it a foreground application, and a session that
            // refuses this call (an unattended runner, a remote login) still opens a
            // window with it. What the system said is kept so a window that does not come
            // forward has something to be read from.
            fprintf(stderr, "compose-rust: the process manager answered %d to the "
                            "foreground request\n", (int)transformed);
        }

        id<MTLDevice> device = MTLCreateSystemDefaultDevice();
        if (device == nil) {
            status = 1;
            return;
        }
        id<MTLCommandQueue> queue = [device newCommandQueue];
        if (queue == nil) {
            status = 2;
            return;
        }

        NSRect frame = NSMakeRect(0, 0, width, height);
        NSWindowStyleMask mask = NSWindowStyleMaskTitled | NSWindowStyleMaskClosable |
            NSWindowStyleMaskMiniaturizable;
        if (dxc_options.resizable) {
            mask |= NSWindowStyleMaskResizable;
        }
        if (dxc_options.full_size_content) {
            mask |= NSWindowStyleMaskFullSizeContentView;
        }
        NSWindow *window = [[DxcWindow alloc] initWithContentRect:frame
                                                      styleMask:mask
                                                        backing:NSBackingStoreBuffered
                                                          defer:NO];
        window.title = [NSString stringWithUTF8String:title];
        window.titlebarAppearsTransparent = dxc_options.transparent_title_bar ? YES : NO;
        window.titleVisibility =
            dxc_options.title_hidden ? NSWindowTitleHidden : NSWindowTitleVisible;
        if (dxc_options.unified_toolbar) {
            // An empty unified toolbar: its only job is to make the title bar the height a
            // toolbar gives it, which centres the three buttons on the line the bar's own
            // content is drawn on, and to give the window the radius such a window has.
            // Everything in the bar is the renderer's, underneath.
            NSToolbar *toolbar = [[NSToolbar alloc] initWithIdentifier:@"compose-rust"];
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"
            toolbar.showsBaselineSeparator = NO;
#pragma clang diagnostic pop
            window.toolbar = toolbar;
            if (@available(macOS 11.0, *)) {
                window.toolbarStyle = NSWindowToolbarStyleUnified;
            }
        }
        if (dxc_options.min_width > 0 || dxc_options.min_height > 0) {
            window.contentMinSize = NSMakeSize(dxc_options.min_width, dxc_options.min_height);
        }
        window.releasedWhenClosed = NO;
        // Held for the life of the process; stateless across windows.
        static DxcWindowDelegate *delegate;
        if (delegate == nil) {
            delegate = [[DxcWindowDelegate alloc] init];
        }
        window.delegate = delegate;

        DxcView *view = [[DxcView alloc] initWithFrame:frame];
        CAMetalLayer *layer = [CAMetalLayer layer];
        layer.device = device;
        layer.pixelFormat = MTLPixelFormatBGRA8Unorm;
        // Skia reads the texture back in places, and a framebuffer-only one cannot be.
        layer.framebufferOnly = NO;
        // Where the layer and its drawable disagree about size, anchored to the corner
        // and cropped rather than scaled: a stale frame then looks like an old picture
        // that has not caught up, not like a stretched one. Presenting with the Core
        // Animation transaction is enabled only during live resize and setFrameSize: so
        // steady-state rendering avoids main-thread present stalls.
        layer.contentsGravity = kCAGravityTopLeft;
        layer.masksToBounds = YES;
        // Drawn at the density of the screen the window is on rather than in points, so
        // text is as sharp as the display can draw it.
        layer.contentsScale = window.backingScaleFactor;
        layer.drawableSize = CGSizeMake(width * layer.contentsScale,
                                        height * layer.contentsScale);
        view.wantsLayer = YES;
        view.layer = layer;
        view.layerContentsRedrawPolicy = NSViewLayerContentsRedrawDuringViewResize;
        if (@available(macOS 14.0, *)) {
            view.clipsToBounds = YES;
        }

        // The application itself, named before anything is asked of it. The toolkit used
        // to do this on its way past and nothing does now.
        [NSApplication sharedApplication];

        // An executable that is not inside a bundle is not, by default, something the
        // system will put in front of anything else: it has no place in the dock and
        // cannot take the keyboard. Saying what kind of application this is has to come
        // before it launches.
        [NSApp setActivationPolicy:NSApplicationActivationPolicyRegular];

        // Started, because an application that has not launched hands over no events.
        // The usual way is `[NSApp run]`, which never returns and would take the thread
        // the frames are drawn from; this is the half of it that matters here.
        [NSApp finishLaunching];
        dxc_take_quit_event();

        // The Metal view fills a plain root, the content view, which the native view slots
        // hang from above it. Made whether or not a slot is ever attached, so attaching one
        // changes nothing about the tree.
        DxcSlotRoot *root = [[DxcSlotRoot alloc] initWithFrame:frame];
        root.wantsLayer = YES;
        view.frame = root.bounds;
        view.autoresizingMask = NSViewWidthSizable | NSViewHeightSizable;
        [root addSubview:view];
        window.contentView = root;
        dxc_nv_root = root;
        dxc_nv_pointer_in_slot = NO;
        [window makeFirstResponder:view];
        [view registerForDraggedTypes:@[NSPasteboardTypeFileURL]];
        window.acceptsMouseMovedEvents = YES;
        if (dxc_options.backdrop) {
            // The half of the glass that cannot be drawn: what is behind the window. The
            // effect view is a sibling under the content view, in the frame view both
            // hang from, so neither is asked to change. The window and the layer then
            // stop claiming to fill their rectangle, or nothing composites behind them.
            NSVisualEffectView *effect = [[NSVisualEffectView alloc] init];
            effect.material = NSVisualEffectMaterialUnderWindowBackground;
            effect.blendingMode = NSVisualEffectBlendingModeBehindWindow;
            effect.state = NSVisualEffectStateFollowsWindowActiveState;
            effect.autoresizingMask = NSViewWidthSizable | NSViewHeightSizable;
            NSView *frame_view = window.contentView.superview;
            effect.frame = frame_view.bounds;
            [frame_view addSubview:effect positioned:NSWindowBelow relativeTo:window.contentView];
            dxc_nv_backdrop = effect;
            window.opaque = NO;
            window.backgroundColor = NSColor.clearColor;
            layer.opaque = NO;
        }
        [window center];
        [window makeKeyAndOrderFront:nil];
        [view dxcRefreshTitleBar];
        [NSApp activateIgnoringOtherApps:YES];
        dxc_vprobe_start(window, view, layer);

        // Held past this scope. The window owns the view, and the renderer owns the
        // window until it closes it.
        atomic_store(&dxc_window_closed, false);
        atomic_store(&dxc_window_close_requested, false);
        out->window = (__bridge_retained void *)window;
        out->view = (__bridge_retained void *)view;
        out->device = (__bridge_retained void *)device;
        out->queue = (__bridge_retained void *)queue;
        out->layer = (__bridge_retained void *)layer;
        dxc_soak_start(window, device);
    }
    });
    return status;
}

/** Closes the native window and releases the retained AppKit and Metal handles. */
void dxc_native_window_close(
    void *window_pointer,
    void *view_pointer,
    void *device_pointer,
    void *queue_pointer,
    void *layer_pointer
) {
    // A masked field focused as the window goes leaves secure input on for the whole system.
    dxc_native_set_secure_text_input(0);
    dxc_on_main(^{
    @autoreleasepool {
        // Whatever slot is still attached (a window the system closed under the caller) is
        // detached first, in attach order: its view out of the window and kept for the caller.
        dxc_nv_detach_all();
        dxc_nv_root = nil;
        dxc_nv_backdrop = nil;
        if (window_pointer != NULL) {
            NSWindow *window = (__bridge_transfer NSWindow *)window_pointer;
            window.delegate = nil;
            [window orderOut:nil];
            [window close];
        }
        if (view_pointer != NULL) {
            DxcView *view = (__bridge_transfer DxcView *)view_pointer;
            [view dxcForgetBarButtons];
        }
        if (layer_pointer != NULL) {
            CAMetalLayer *layer = (__bridge_transfer CAMetalLayer *)layer_pointer;
            (void)layer;
        }
        if (queue_pointer != NULL) {
            id<MTLCommandQueue> queue = (__bridge_transfer id<MTLCommandQueue>)queue_pointer;
            (void)queue;
        }
        if (device_pointer != NULL) {
            id<MTLDevice> device = (__bridge_transfer id<MTLDevice>)device_pointer;
            (void)device;
        }
        atomic_store(&dxc_window_closed, true);
        atomic_store(&dxc_window_close_requested, false);
    }
    });
}

/**
 * Centres the window buttons in a bar of `points` and reports the title bar that high, or gives
 * both back to the system for 0. Held between 28 points and the system's own bar. A window that
 * keeps the system's title bar ignores it.
 */
void dxc_native_window_set_bar_height(void *view_pointer, float points) {
    dxc_on_main(^{
        [(__bridge DxcView *)view_pointer dxcSetBarHeight:points];
    });
}

/**
 * What the title bar's size is worked out from, in points: the window's frame height, the
 * height of the part below the bar, where the close button starts and where the zoom button
 * ends (both -1 where the window has no buttons), whether the window has a toolbar (1 or 0),
 * the major release of macOS it runs on and the plain title bar's height on that release: the
 * bar AppKit frames for a titled window with no toolbar (FR-19.10). `out` holds seven floats.
 *
 * In full screen a window with its content under the bar has no bar: both heights are the
 * frame's, there are no buttons and no toolbar, and the plain bar's height is 0.
 *
 * Raw measurements rather than an answer, because the answer is `macosWindowCaption` in
 * Kotlin, which the Kotlin/Native window also uses, so the two cannot disagree about where
 * the content starts. The corner radius is not among them: AppKit reports none through a
 * public API, so the Kotlin side looks it up by toolbar and release in the table both
 * windows share (`macosCornerRadius`).
 */
void dxc_native_window_title_bar(void *view_pointer, float *out) {
    dxc_on_main(^{
    @autoreleasepool {
        DxcView *view = (__bridge DxcView *)view_pointer;
        NSWindow *window = view.window;
        out[0] = 0;
        out[1] = 0;
        out[2] = -1;
        out[3] = -1;
        out[4] = 0;
        out[5] = (float)NSProcessInfo.processInfo.operatingSystemVersion.majorVersion;
        NSRect plain = [NSWindow frameRectForContentRect:NSMakeRect(0, 0, 200, 100)
                                               styleMask:NSWindowStyleMaskTitled];
        out[6] = (float)(plain.size.height - 100);
        if (window == nil) {
            return;
        }
        if (view->_fullScreen) {
            out[0] = out[1] = (float)window.frame.size.height;
            out[6] = 0;
            return;
        }
        if (!view->_inSetFrameSize) {
            [view dxcRefreshTitleBar];
        }
        if (view->_hasCachedTitleBar) {
            memcpy(out, view->_cachedTitleBar, sizeof view->_cachedTitleBar);
        } else {
            out[4] = window.toolbar != nil ? 1 : 0;
        }
    }
    });
}

/**
 * The paths of the files last dragged over the window, copied into [out], and the number
 * of bytes that is. They are separated by NUL, the one byte no path may contain, and the
 * count is zero when nothing was carried.
 */
int32_t dxc_native_dropped_paths(char *out, int32_t capacity) {
    NSString *paths;
    @synchronized ([NSApplication class]) {
        paths = dxc_dropped_paths;
    }
    const char *utf8 = paths.UTF8String;
    if (utf8 == NULL) {
        return 0;
    }
    NSUInteger bytes = [paths lengthOfBytesUsingEncoding:NSUTF8StringEncoding];
    if ((NSUInteger)capacity < bytes) {
        return 0;
    }
    memcpy(out, utf8, bytes);
    return (int32_t)bytes;
}

/**
 * Gives the application the picture it named, from its pixels: eight bits each of red,
 * green, blue and alpha, with the colour already multiplied by the alpha, row after row
 * with no padding.
 */
void dxc_native_set_icon(const uint8_t *rgba, int32_t width, int32_t height) {
    if (rgba == NULL || width <= 0 || height <= 0) {
        return;
    }
    NSData *data = [NSData dataWithBytes:rgba length:(NSUInteger)width * (NSUInteger)height * 4];
    dxc_on_main(^{
    @autoreleasepool {
        NSBitmapImageRep *representation = [[NSBitmapImageRep alloc]
            initWithBitmapDataPlanes:NULL
                          pixelsWide:width
                          pixelsHigh:height
                       bitsPerSample:8
                     samplesPerPixel:4
                            hasAlpha:YES
                            isPlanar:NO
                      colorSpaceName:NSDeviceRGBColorSpace
                         bytesPerRow:(NSInteger)width * 4
                        bitsPerPixel:32];
        if (representation == nil) {
            return;
        }
        memcpy(representation.bitmapData, data.bytes, data.length);
        NSImage *image = [[NSImage alloc] initWithSize:NSMakeSize(width, height)];
        [image addRepresentation:representation];
        NSApp.applicationIconImage = image;
    }
    });
}

/** What the layer is drawn at, in pixels, and how many of them go to a point. */
void dxc_native_window_size(void *layer_pointer, int32_t *width, int32_t *height, float *scale) {
    dxc_on_main(^{
    @autoreleasepool {
        CAMetalLayer *layer = (__bridge CAMetalLayer *)layer_pointer;
        CGSize size = layer.drawableSize;
        *width = (int32_t)size.width;
        *height = (int32_t)size.height;
        *scale = (float)layer.contentsScale;
    }
    });
}

// The drawable the frame being painted belongs to.
//
// Held here between beginning a frame and ending it, because the renderer takes a texture
// and gives back pixels, and the drawable the texture came from is what has to be handed
// to the screen afterwards. One window's worth: a second window would make this a field
// of the window rather than a file-level one.
static id<CAMetalDrawable> dxc_pending_drawable;

// The autorelease pool a frame is drawn in, from the drawable being taken to its being handed
// to the screen. Public runtime calls, declared here because the header that has them is not
// part of the SDK's public set.
extern void *objc_autoreleasePoolPush(void);
extern void objc_autoreleasePoolPop(void *pool);

// What Skia hands the frame (its command buffers among them) comes back autoreleased, on the
// thread that draws. A frame the window draws from inside a resize is inside the pool the
// event pump drains, but one the renderer's loop draws is not inside any: that thread runs
// no run loop of its own and nothing drains for it, so everything autoreleased there was
// kept for the life of the process. A command buffer keeps 64 KB of the graphics driver's
// memory for tracking its progress, which is what compose-rust's resize soak saw grow by
// two regions after every drag, without end (CI runs 39049234802 and 39052658073: 128 KB a
// drag over 60 drags, allocated under -[_MTLCommandBuffer initProgressTracking]). The
// Kotlin/Native window draws each frame in a pool of its own for the same reason.
//
// A stack, because a frame can be asked for while another is open (a resize drawing from
// inside the view while a frame is under way), and pools close in the order they opened.
#define DXC_FRAME_POOLS 8
static void *dxc_frame_pools[DXC_FRAME_POOLS];
static int dxc_frame_pool_depth;

/**
 * Takes the next drawable and answers the texture to paint into.
 *
 * Zero when the system has none to give, which happens when frames are being produced
 * faster than the screen takes them. That is not an error: the frame is skipped and the
 * next one asks again.
 */
int32_t dxc_native_frame_begin(void *layer_pointer, void **texture_out) {
    __block int32_t status = 0;
    // Opened on the drawing thread, before anything of the frame exists, and closed by
    // dxc_native_frame_end on the same thread, which every frame that was given a drawable
    // reaches. A frame that was not given one draws nothing and closes nothing.
    void *pool = objc_autoreleasePoolPush();
    dxc_on_main(^{
    @autoreleasepool {
        CAMetalLayer *layer = (__bridge CAMetalLayer *)layer_pointer;
        uint64_t asked = mach_absolute_time();
        id<CAMetalDrawable> drawable = [layer nextDrawable];
        dxc_vprobe_drawable_wait_ms = dxc_ticks_to_millis((int64_t)(mach_absolute_time() - asked));
        if (drawable == nil) {
            status = 1;
            return;
        }
        dxc_pending_drawable = drawable;
        *texture_out = (__bridge void *)drawable.texture;
    }
    });
    if (status == 0 && dxc_frame_pool_depth < DXC_FRAME_POOLS) {
        dxc_frame_pools[dxc_frame_pool_depth++] = pool;
    } else {
        objc_autoreleasePoolPop(pool);
    }
    return status;
}

/** Puts the painted drawable on the screen and lets it go. */
void dxc_native_frame_end(void *queue_pointer) {
    dxc_on_main(^{
    @autoreleasepool {
        if (dxc_pending_drawable == nil) {
            return;
        }
        id<CAMetalDrawable> drawable = dxc_pending_drawable;
        dxc_pending_drawable = nil;
        dxc_resize_present(&dxc_resize_stats, (int32_t)drawable.texture.width,
                           (int32_t)drawable.texture.height);
        id<MTLCommandQueue> queue = (__bridge id<MTLCommandQueue>)queue_pointer;
        id<MTLCommandBuffer> buffer = [queue commandBuffer];
        dxc_vprobe_mark(buffer, drawable.texture, (long)drawable.texture.height,
                        drawable.layer.contentsScale);
        if (drawable.layer.presentsWithTransaction) {
            // Presented by the layer from inside the window's transaction, once the
            // work is scheduled: the contract of a layer that presents with one.
            [buffer commit];
            [buffer waitUntilScheduled];
            [drawable present];
        } else {
            [buffer presentDrawable:drawable];
            [buffer commit];
        }
    }
    });
    if (dxc_frame_pool_depth > 0) {
        objc_autoreleasePoolPop(dxc_frame_pools[--dxc_frame_pool_depth]);
    }
}

/**
 * Resizes the window from the inside, the way a drag would, for measuring.
 *
 * A mouse drag cannot be scripted without the accessibility permission, so the sizes a
 * drag passes through are taken here, one after another, with the thread held inside this
 * call as it is held inside AppKit's tracking loop: nothing but the view's own callback
 * runs between two sizes. Used only when asked for, by DXC_SYNTH_RESIZE.
 */
void dxc_native_debug_resize(void *window_pointer, void *view_pointer, int32_t from_width,
                             int32_t from_height, int32_t to_width, int32_t to_height,
                             int32_t steps, int32_t pause_micros) {
    dxc_on_main(^{
    @autoreleasepool {
        NSWindow *window = (__bridge NSWindow *)window_pointer;
        NSView *view = (__bridge NSView *)view_pointer;
        dxc_resize_reset(&dxc_resize_stats);
        [view viewWillStartLiveResize];
        for (int32_t step = 1; step <= steps; step++) {
            double t = (double)step / steps;
            NSSize size = NSMakeSize(from_width + (to_width - from_width) * t,
                                     from_height + (to_height - from_height) * t);
            [window setContentSize:size];
            [CATransaction flush];
            usleep((useconds_t)pause_micros);
        }
        [view viewDidEndLiveResize];
    }
    });
}

/**
 * Posts a key press and its release to the window, as the keyboard would, for measuring.
 *
 * The events go through the application's own queue and so reach the view, the input
 * method and the renderer by the road a real key takes. Used only when asked for, by
 * DXC_SYNTH.
 */
void dxc_native_debug_key(void *window_pointer, int32_t key_code, const char *characters) {
    dxc_on_main(^{
    @autoreleasepool {
        NSWindow *window = (__bridge NSWindow *)window_pointer;
        NSString *text = [NSString stringWithUTF8String:characters];
        NSTimeInterval now = NSProcessInfo.processInfo.systemUptime;
        for (int up = 0; up < 2; up++) {
            NSEvent *event = [NSEvent keyEventWithType:up ? NSEventTypeKeyUp : NSEventTypeKeyDown
                                              location:NSZeroPoint
                                         modifierFlags:0
                                             timestamp:now
                                          windowNumber:window.windowNumber
                                               context:nil
                                            characters:text
                           charactersIgnoringModifiers:text
                                             isARepeat:NO
                                               keyCode:(unsigned short)key_code];
            [NSApp postEvent:event atStart:NO];
        }
    }
    });
}

/** What a button of the application's own caption asks: 0 minimises, 1 zooms, 2 closes. */
void dxc_native_window_action(int32_t action) {
    dxc_on_main(^{
    @autoreleasepool {
        NSWindow *window = NSApp.mainWindow ?: NSApp.windows.firstObject;
        switch (action) {
            case 0: [window miniaturize:nil]; break;
            case 1: [window zoom:nil]; break;
            case 2: [window performClose:nil]; break;
            default: break;
        }
    }
    });
}

/** The system moves and sizes this window itself, so nothing is asked of it. */
void dxc_native_window_begin_drag(int32_t edge) {
    (void)edge;
}

/** Says where the caret is, in pixels from the window's top left. */
void dxc_native_set_ime_spot(float x, float y) {
    dxc_ime_spot_x = x;
    dxc_ime_spot_y = y;
}

/**
 * Ends what the input method is composing where it stands, sending nothing, and copies what
 * was marked into out as UTF-8. Answers how many bytes that is, zero where there was nothing.
 * The same call the X11 window answers, and unlike the calls at the end of this file it does
 * something here; the caller has kept the text already.
 */
int32_t dxc_native_ime_reset(char *out, int32_t capacity) {
    if (out != NULL && capacity > 0) out[0] = 0;
    if (dxc_marked_text.length == 0) return 0;
    NSString *kept = dxc_marked_text;
    dxc_marked_text = nil;
    // The context of the view being typed into, which is the one composing.
    [NSTextInputContext.currentInputContext discardMarkedText];
    if (out == NULL || capacity <= 0) return 0;
    NSUInteger used = 0;
    [kept getBytes:out maxLength:(NSUInteger)capacity - 1 usedLength:&used
          encoding:NSUTF8StringEncoding options:0
             range:NSMakeRange(0, kept.length) remainingRange:NULL];
    out[used] = 0;
    return (int32_t)used;
}

/**
 * Says whether the focused field is masked (#416). On: secure event input on, what the input
 * method was composing let go, and every scene view's input context held to ASCII-capable
 * sources, so nothing is marked; Cut and Copy disabled (validateMenuItem:). Off undoes each.
 * Said twice it counts once, so EnableSecureEventInput and DisableSecureEventInput stay paired.
 */
void dxc_native_set_secure_text_input(int32_t on) {
    dxc_on_main(^{
        int32_t wanted = on != 0;
        if (wanted == dxc_secure_text_input) return;
        dxc_secure_text_input = wanted;
        if (wanted) {
            EnableSecureEventInput();
            if (dxc_marked_text.length > 0) {
                dxc_marked_text = nil;
                [NSTextInputContext.currentInputContext discardMarkedText];
            }
        } else {
            DisableSecureEventInput();
        }
        NSArray<NSString *> *allowed = wanted ? @[NSAllRomanInputSourcesLocaleIdentifier] : nil;
        for (NSWindow *window in NSApp.windows) {
            DxcView *view = dxc_scene_view(window);
            if (view == nil) continue;
            [view.inputContext discardMarkedText];
            view.inputContext.allowedInputSourceLocales = allowed;
        }
    });
}

/** What dxc_native_set_secure_text_input last said, 1 or 0. */
int32_t dxc_native_secure_text_input(void) { return dxc_secure_text_input; }

// What `WindowPlatform` asks of the window beyond drawing and input. Each takes the window
// or the view the open call returned and runs on the main thread.

/** Puts a title on the window. */
void dxc_native_set_title(void *window_pointer, const char *title) {
    NSWindow *window = (__bridge NSWindow *)window_pointer;
    NSString *text = [NSString stringWithUTF8String:title];
    dxc_on_main(^{ window.title = text; });
}

/** One is light (Aqua), two is dark (DarkAqua), anything else follows the system. */
void dxc_native_set_appearance(void *window_pointer, int32_t scheme) {
    NSWindow *window = (__bridge NSWindow *)window_pointer;
    dxc_on_main(^{
        window.appearance = scheme == 1 ? [NSAppearance appearanceNamed:NSAppearanceNameAqua]
            : scheme == 2 ? [NSAppearance appearanceNamed:NSAppearanceNameDarkAqua] : nil;
    });
}

/** Changes the smallest size the content may be dragged to, in points. */
void dxc_native_set_min_size(void *window_pointer, int32_t width, int32_t height) {
    NSWindow *window = (__bridge NSWindow *)window_pointer;
    dxc_on_main(^{ window.contentMinSize = NSMakeSize(width, height); });
}

/** Zero hides, one shows, two minimizes, three enters full screen. */
void dxc_native_set_visibility(void *window_pointer, int32_t visibility) {
    NSWindow *window = (__bridge NSWindow *)window_pointer;
    dxc_on_main(^{
        BOOL full = (window.styleMask & NSWindowStyleMaskFullScreen) != 0;
        if (visibility != 3 && full) {
            [window toggleFullScreen:nil];
        }
        switch (visibility) {
        case 0: [window orderOut:nil]; break;
        case 1:
            if (window.miniaturized) [window deminiaturize:nil];
            [window makeKeyAndOrderFront:nil];
            break;
        case 2: [window miniaturize:nil]; break;
        case 3: if (!full) [window toggleFullScreen:nil]; break;
        }
    });
}

/**
 * The double-click interval set in System Settings, in milliseconds: how long after a press
 * another one still counts towards a double click. A class property, readable on any thread.
 */
int64_t dxc_native_double_click_millis(void) {
    return (int64_t)(NSEvent.doubleClickInterval * 1000.0);
}

/** One when the system is set to dark appearance, zero when light. */
int32_t dxc_native_system_dark(void) {
    __block int32_t dark = 0;
    dxc_on_main(^{
        @autoreleasepool {
            NSAppearanceName name = [NSApp.effectiveAppearance
                bestMatchFromAppearancesWithNames:@[NSAppearanceNameAqua, NSAppearanceNameDarkAqua]];
            dark = [name isEqualToString:NSAppearanceNameDarkAqua] ? 1 : 0;
        }
    });
    return dark;
}

// The item the reader chose from the context menu, or -1 where the menu was dismissed.
static int32_t dxc_menu_chosen = -1;

@interface DxcMenuTarget : NSObject
- (void)chosen:(NSMenuItem *)item;
@end

@implementation DxcMenuTarget
- (void)chosen:(NSMenuItem *)item { dxc_menu_chosen = (int32_t)item.tag; }
@end

/**
 * Shows a context menu at the pointer and answers with the id of the item chosen, or -1.
 *
 * [items] is one line per entry, fields separated by a tab: id, enabled (0 or 1), a
 * separator after it (0 or 1), and the label. A line of three fields has no separator
 * field: id, enabled and the label. The call returns when the menu closes.
 */
int32_t dxc_native_context_menu(void *view_pointer, const char *items) {
    NSView *view = (__bridge NSView *)view_pointer;
    NSString *packed = [NSString stringWithUTF8String:items];
    dxc_on_main(^{
        static DxcMenuTarget *target;
        if (target == nil) target = [[DxcMenuTarget alloc] init];
        dxc_menu_chosen = -1;
        NSMenu *menu = [[NSMenu alloc] initWithTitle:@""];
        menu.autoenablesItems = NO;
        for (NSString *line in [packed componentsSeparatedByString:@"\n"]) {
            NSArray<NSString *> *fields = [line componentsSeparatedByString:@"\t"];
            if (fields.count < 3) continue;
            BOOL hasSeparatorField = fields.count >= 4;
            NSMenuItem *item = [[NSMenuItem alloc] initWithTitle:fields[hasSeparatorField ? 3 : 2]
                                                          action:@selector(chosen:)
                                                   keyEquivalent:@""];
            item.target = target;
            item.tag = fields[0].intValue;
            item.enabled = fields[1].intValue != 0;
            [menu addItem:item];
            if (hasSeparatorField && fields[2].intValue != 0) [menu addItem:[NSMenuItem separatorItem]];
        }
        NSPoint screen = NSEvent.mouseLocation;
        NSPoint inWindow = [view.window convertPointFromScreen:screen];
        NSPoint local = [view convertPoint:inWindow fromView:nil];
        [menu popUpMenuPositioningItem:nil atLocation:local inView:view];
    });
    return dxc_menu_chosen;
}

// ---------------------------------------------------------------------------
// Entry menus as the system's own (compose-rust FR-33.2)
// ---------------------------------------------------------------------------
//
// The same menus the Kotlin/Native window puts up (MacosPopupMenu.kt), read from the lines
// common's encodePopupMenu writes: one per entry, depth first, `kind depth enabled checked icon
// label shortcut` separated by tabs; `I` an item, `S` a separator, `M` a submenu whose children
// follow one level deeper. A shortcut is text after a right-aligned tab stop, never a key
// equivalent. Each item carries its path ("2/0") as its represented object.

@interface DxcPopupTarget : NSObject
@property(nonatomic, copy) NSString *chosen;
- (void)choose:(NSMenuItem *)item;
@end

@implementation DxcPopupTarget
- (void)choose:(NSMenuItem *)item { self.chosen = item.representedObject; }
@end

static NSMenu *dxc_popup_open_menu;

/** An entry's picture: [width] by [height] premultiplied RGBA pixels, as an image of its size in points. */
static NSImage *dxc_popup_icon(const uint8_t *rgba, int32_t width, int32_t height, double scale) {
    NSBitmapImageRep *rep = [[NSBitmapImageRep alloc] initWithBitmapDataPlanes:NULL
                                                                    pixelsWide:width
                                                                    pixelsHigh:height
                                                                 bitsPerSample:8
                                                               samplesPerPixel:4
                                                                      hasAlpha:YES
                                                                      isPlanar:NO
                                                                colorSpaceName:NSDeviceRGBColorSpace
                                                                   bytesPerRow:width * 4
                                                                  bitsPerPixel:32];
    if (rep == nil || rep.bitmapData == NULL) return nil;
    memcpy(rep.bitmapData, rgba, (size_t)width * height * 4);
    NSSize size = NSMakeSize(width / scale, height / scale);
    rep.size = size;
    NSImage *image = [[NSImage alloc] initWithSize:size];
    [image addRepresentation:rep];
    return image;
}

/**
 * The NSMenu for [lines]. [icons] holds the pictures one after the other, [sizes] their width
 * and height in pairs, [scale] the pixels a point. Every item calls [target].
 */
static NSMenu *dxc_popup_menu_build(NSString *lines, const uint8_t *icons, const int32_t *sizes, int32_t icon_count,
                                    double scale, DxcPopupTarget *target) {
    NSArray<NSString *> *rows = [lines componentsSeparatedByString:@"\n"];
    NSFont *font = [NSFont menuFontOfSize:0];
    // One right-aligned tab stop past the widest label, a gap and the widest shortcut, so every
    // shortcut ends at the same trailing edge and none runs into its label.
    CGFloat widest = 0, widestShortcut = 0;
    for (NSString *row in rows) {
        NSArray<NSString *> *f = [row componentsSeparatedByString:@"\t"];
        if (f.count < 7 || [f[0] isEqualToString:@"S"]) continue;
        CGFloat width = [f[5] sizeWithAttributes:@{NSFontAttributeName : font}].width;
        if (width > widest) widest = width;
        CGFloat shortcut = [f[6] sizeWithAttributes:@{NSFontAttributeName : font}].width;
        if (shortcut > widestShortcut) widestShortcut = shortcut;
    }
    NSMutableParagraphStyle *style = [[NSMutableParagraphStyle alloc] init];
    style.tabStops = @[ [[NSTextTab alloc] initWithTextAlignment:NSTextAlignmentRight
                                                         location:widest + 32 + widestShortcut
                                                          options:@{}] ];
    // Where each icon starts in [icons].
    NSMutableArray<NSNumber *> *offsets = [NSMutableArray array];
    size_t at = 0;
    for (int32_t index = 0; index < icon_count; index++) {
        [offsets addObject:@(at)];
        at += (size_t)sizes[index * 2] * sizes[index * 2 + 1] * 4;
    }
    NSMenu *root = [[NSMenu alloc] initWithTitle:@""];
    root.autoenablesItems = NO;
    NSMutableArray<NSMenu *> *menus = [NSMutableArray arrayWithObject:root];
    NSMutableArray<NSNumber *> *counts = [NSMutableArray arrayWithObject:@0];
    NSMutableArray<NSNumber *> *prefix = [NSMutableArray array];
    for (NSString *row in rows) {
        NSArray<NSString *> *f = [row componentsSeparatedByString:@"\t"];
        if (f.count < 7) continue;
        NSUInteger depth = (NSUInteger)f[1].integerValue;
        if (depth + 1 > menus.count) continue;
        while (menus.count > depth + 1) {
            [menus removeLastObject];
            [counts removeLastObject];
            [prefix removeLastObject];
        }
        NSInteger index = counts[depth].integerValue;
        counts[depth] = @(index + 1);
        NSMenu *menu = menus[depth];
        NSMutableArray<NSString *> *parts = [NSMutableArray array];
        for (NSNumber *number in prefix) [parts addObject:number.stringValue];
        [parts addObject:[NSString stringWithFormat:@"%ld", (long)index]];
        NSString *path = [parts componentsJoinedByString:@"/"];
        NSString *kind = f[0];
        BOOL enabled = f[2].integerValue != 0;
        NSInteger icon = f[4].integerValue;
        NSImage *image = nil;
        if (icon >= 0 && icon < icon_count) {
            image = dxc_popup_icon(icons + offsets[icon].unsignedLongValue, sizes[icon * 2], sizes[icon * 2 + 1], scale);
        }
        if ([kind isEqualToString:@"S"]) {
            [menu addItem:[NSMenuItem separatorItem]];
        } else if ([kind isEqualToString:@"I"]) {
            NSMenuItem *item = [[NSMenuItem alloc] initWithTitle:f[5] action:@selector(choose:) keyEquivalent:@""];
            if (f[6].length > 0) {
                NSString *text = [NSString stringWithFormat:@"%@\t%@", f[5], f[6]];
                item.attributedTitle = [[NSAttributedString alloc]
                    initWithString:text
                        attributes:@{NSFontAttributeName : font, NSParagraphStyleAttributeName : style}];
            }
            item.target = target;
            item.enabled = enabled;
            item.state = f[3].integerValue != 0 ? NSControlStateValueOn : NSControlStateValueOff;
            item.image = image;
            item.representedObject = path;
            [menu addItem:item];
        } else if ([kind isEqualToString:@"M"]) {
            NSMenuItem *item = [[NSMenuItem alloc] initWithTitle:f[5] action:nil keyEquivalent:@""];
            item.enabled = enabled;
            item.image = image;
            [menu addItem:item];
            if (enabled) {
                NSMenu *children = [[NSMenu alloc] initWithTitle:f[5]];
                children.autoenablesItems = NO;
                item.submenu = children;
                [menus addObject:children];
                [counts addObject:@0];
                while (prefix.count > depth) [prefix removeLastObject];
                [prefix addObject:@(index)];
            }
        }
    }
    return root;
}

/** [menu] as common's describePopupMenu writes entries, for the check that both paths agree. */
static void dxc_popup_menu_describe(NSMenu *menu, NSUInteger depth, NSMutableString *out) {
    NSString *indent = [@"" stringByPaddingToLength:depth * 2 withString:@" " startingAtIndex:0];
    for (NSMenuItem *item in menu.itemArray) {
        if (item.separatorItem) {
            [out appendFormat:@"%@separator\n", indent];
            continue;
        }
        NSString *text = item.attributedTitle != nil ? item.attributedTitle.string : item.title;
        NSRange tab = [text rangeOfString:@"\t"];
        NSString *label = tab.location == NSNotFound ? text : [text substringToIndex:tab.location];
        NSString *shortcut = tab.location == NSNotFound ? @"" : [text substringFromIndex:tab.location + 1];
        BOOL submenu = item.hasSubmenu || item.action == nil;
        if (submenu) {
            [out appendFormat:@"%@submenu \"%@\" enabled=%@ icon=%@\n", indent, label, item.enabled ? @"true" : @"false",
                              item.image != nil ? @"true" : @"false"];
            if (item.submenu != nil) dxc_popup_menu_describe(item.submenu, depth + 1, out);
        } else {
            [out appendFormat:@"%@item \"%@\" shortcut=\"%@\" enabled=%@ checked=%@ icon=%@\n", indent, label, shortcut,
                              item.enabled ? @"true" : @"false",
                              item.state == NSControlStateValueOn ? @"true" : @"false",
                              item.image != nil ? @"true" : @"false"];
        }
    }
}

/**
 * Puts an entry menu up on [view_pointer] under the anchor ([x], [y], [width], [height] in the
 * window's pixels from the top of its content; [rtl] puts its right edge on the anchor's) and
 * answers when it closes: the chosen path ("2/0") written to [out] with its length, 0 for a menu
 * closed with nothing chosen, -1 where nothing could be put up.
 */
int32_t dxc_native_popup_menu(void *view_pointer, const char *lines, const uint8_t *icons, const int32_t *icon_sizes,
                              int32_t icon_count, float x, float y, float width, float height, int32_t rtl, char *out,
                              int32_t capacity) {
    if (view_pointer == NULL || lines == NULL || out == NULL || capacity <= 0) return -1;
    NSView *view = (__bridge NSView *)view_pointer;
    NSString *text = [NSString stringWithUTF8String:lines];
    __block int32_t written = -1;
    dxc_on_main(^{
        double scale = view.window != nil ? view.window.backingScaleFactor : 1.0;
        DxcPopupTarget *target = [[DxcPopupTarget alloc] init];
        NSMenu *menu = dxc_popup_menu_build(text, icons, icon_sizes, icon_count, scale, target);
        if (menu.numberOfItems == 0) return;
        menu.minimumWidth = width / scale;
        if (rtl) menu.userInterfaceLayoutDirection = NSUserInterfaceLayoutDirectionRightToLeft;
        double left = (rtl ? x + width : x) / scale;
        double bottom = (y + height) / scale;
        NSPoint at = NSMakePoint(left, view.isFlipped ? bottom : view.frame.size.height - bottom);
        dxc_popup_open_menu = menu;
        [menu popUpMenuPositioningItem:nil atLocation:at inView:view];
        dxc_popup_open_menu = nil;
        const char *chosen = target.chosen != nil ? target.chosen.UTF8String : "";
        size_t length = strlen(chosen);
        if (length >= (size_t)capacity) length = (size_t)capacity - 1;
        memcpy(out, chosen, length);
        out[length] = 0;
        written = (int32_t)length;
    });
    return written;
}

/** Takes an open entry menu down from the application's side; dxc_native_popup_menu then answers 0. */
void dxc_native_popup_menu_close(void) {
    dxc_on_main(^{ [dxc_popup_open_menu cancelTracking]; });
}

/*
 * The Windows window's own edit menu. This window has one of its own, put up on a right click
 * through dxc_native_set_text_menu, so the Windows call does nothing here; it is answered
 * because the renderer's one body of Kotlin names it on every desktop.
 */
void dxc_native_set_edit_menu(void *window_pointer, int32_t flags) {
    (void)window_pointer;
    (void)flags;
}

/*
 * Calls of the X11 window (graalvm-linux) that the renderer's one native image also carries on
 * macOS, because its code can reach them. A native image links every C function its reachable
 * code names, and macOS binds them lazily, so a name left undefined here kills the process the
 * first time anything near it runs. None of them is used on this desktop: the AppKit window
 * is woken by its run loop, joins no AT-SPI bus, composes text through NSTextInputClient and
 * counts its resize with appkit_resize.h. Each answers that it has nothing.
 */
void dxc_native_wake(void) {}

void dxc_native_window_origin(int32_t *x, int32_t *y) {
    *x = 0;
    *y = 0;
}

int32_t dxc_native_window_focused(void) {
    return atomic_load(&dxc_window_key) ? 1 : 0;
}

int64_t dxc_native_resize_serial(void) {
    return 0;
}

void dxc_native_window_server_size(int32_t *width, int32_t *height) {
    *width = 0;
    *height = 0;
}
