#!/usr/bin/env bash
# The window buttons can be centred in a bar lower than the system's, and stay there.
#
# With a unified toolbar the system centres the close, minimise and zoom buttons in a band
# taller than an application's own bar may be. AppKit has no setting for their height, and
# lays the title bar out again whenever it likes. This opens a window built the way
# MacosWindow.kt's applyChrome builds it and moves the buttons with public calls only
# (standardWindowButton and setFrameOrigin), in two ways:
#
#   once    moved one time. Printed only: it says when AppKit puts them back.
#   kept    moved again whenever AppKit says the window or a button's frame changed, and
#           before each commit to the screen. This has
#           to hold after resizes, a change of title, appearance and key window, and a real
#           trip through full screen, and it has to hold in every frame drawn on the way
#           outside full screen, or the buttons would be seen jumping.
#
# It also checks that a press at a moved button still finds that button, and that its place
# along the bar is the system's own.
#
# Opens windows and enters full screen; --compile-only does neither.
# Usage: scripts/check-macos-button-position.sh [--compile-only]   (macOS only)
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"

if [[ "$(uname -s)" != Darwin ]]; then
    echo "skipped: AppKit is only available on macOS"
    exit 0
fi

work="$root/build/button-position"
rm -rf "$work"
mkdir -p "$work"

cat > "$work/probe.m" <<'PROBE'
#import <AppKit/AppKit.h>
#import <math.h>

static const NSWindowButton KINDS[3] = {
    NSWindowCloseButton, NSWindowMiniaturizeButton, NSWindowZoomButton};
static int failures = 0;

static void pump(double seconds) {
    NSDate *until = [NSDate dateWithTimeIntervalSinceNow:seconds];
    while ([until timeIntervalSinceNow] > 0) {
        NSEvent *event = [NSApp nextEventMatchingMask:NSEventMaskAny untilDate:until
                                               inMode:NSDefaultRunLoopMode dequeue:YES];
        if (event) [NSApp sendEvent:event];
    }
}

// A button's centre, in points from the window's top left corner.
static NSPoint centre_of(NSWindow *window, NSButton *button) {
    NSRect r = [button.superview convertRect:button.frame toView:nil];
    return NSMakePoint(NSMidX(r), window.frame.size.height - NSMidY(r));
}

@interface Keeper : NSObject
@property(strong) NSWindow *window;
@property double bar;
@property BOOL fullScreen;  // from the start of entering to the end of leaving
@property BOOL left;
@property BOOL kept;
@property(strong) id beforeCommit;
@property BOOL entered;
@property int moves;
@property int frames;
@property int wrongFrames;
@end

@implementation Keeper
- (void)place {
    if (self.fullScreen) return;
    for (int i = 0; i < 3; i++) {
        NSButton *button = [self.window standardWindowButton:KINDS[i]];
        double off = centre_of(self.window, button).y - self.bar / 2;
        if (fabs(off) < 0.25) continue;
        NSPoint origin = button.frame.origin;
        origin.y += button.superview.isFlipped ? -off : off;
        [button setFrameOrigin:origin];
        self.moves++;
    }
}
- (void)keep {
    NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
    [center addObserver:self selector:@selector(changed:)
                   name:NSWindowDidResizeNotification object:self.window];
    for (int i = 0; i < 3; i++) {
        NSButton *button = [self.window standardWindowButton:KINDS[i]];
        button.postsFrameChangedNotifications = YES;
        [center addObserver:self selector:@selector(changed:)
                       name:NSViewFrameDidChangeNotification object:button];
        // The title bar can move or grow under the buttons without changing their frames.
        button.superview.postsFrameChangedNotifications = YES;
        [center addObserver:self selector:@selector(changed:)
                       name:NSViewFrameDidChangeNotification object:button.superview];
    }
    // A new title or appearance puts the buttons back with no notice at all: no resize, no
    // frame change, and NSWindowDidUpdateNotification only with the next event, which is
    // some frames late. So they are also looked at before each commit of Core Animation
    // (its observer has order 2000000), once the window has done the layout it owes.
    __weak Keeper *me = self;
    self.beforeCommit = CFBridgingRelease(CFRunLoopObserverCreateWithHandler(
        NULL, kCFRunLoopBeforeWaiting | kCFRunLoopExit, true, 1999999,
        ^(CFRunLoopObserverRef o, CFRunLoopActivity a) {
            if (me.fullScreen) return;
            [me.window layoutIfNeeded];
            [me place];
        }));
    CFRunLoopAddObserver(CFRunLoopGetMain(), (__bridge CFRunLoopObserverRef)self.beforeCommit,
                         kCFRunLoopCommonModes);
    self.kept = YES;
    [self place];
}
- (void)changed:(NSNotification *)note { [self place]; }
- (void)watchFullScreen {
    NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
    [center addObserver:self selector:@selector(willEnter:)
                   name:NSWindowWillEnterFullScreenNotification object:self.window];
    [center addObserver:self selector:@selector(didEnter:)
                   name:NSWindowDidEnterFullScreenNotification object:self.window];
    [center addObserver:self selector:@selector(didExit:)
                   name:NSWindowDidExitFullScreenNotification object:self.window];
}
- (void)willEnter:(NSNotification *)note { self.fullScreen = YES; }
- (void)didEnter:(NSNotification *)note { self.entered = YES; }
- (void)didExit:(NSNotification *)note { 
    self.left = YES;
    self.fullScreen = NO;
    if (self.kept) [self place];
}
@end

static void report(Keeper *keeper, NSPoint before[3], const char *how, const char *when, BOOL must) {
    NSWindow *window = keeper.window;
    double worst = 0, aside = 0;
    BOOL found = YES;
    for (int i = 0; i < 3; i++) {
        NSButton *button = [window standardWindowButton:KINDS[i]];
        NSPoint at = centre_of(window, button);
        worst = fmax(worst, fabs(at.y - keeper.bar / 2));
        aside = fmax(aside, fabs(at.x - before[i].x));
        NSView *top = window.contentView.superview;
        NSPoint inWindow = NSMakePoint(at.x, window.frame.size.height - at.y);
        NSPoint inTop = top.superview ? [top.superview convertPoint:inWindow fromView:nil] : inWindow;
        NSView *hit = [top hitTest:inTop];
        if (hit != button && ![hit isDescendantOf:button]) found = NO;
    }
    BOOL good = worst <= 0.5 && aside <= 0.5 && found;
    printf("%s bar %.0f, %s: %.2fpt from the bar's centre, %.2fpt sideways, press %s%s\n", how,
           keeper.bar, when, worst, aside, found ? "finds the button" : "misses the button",
           good ? "" : must ? "  FAIL" : "  (moved back)");
    if (must && !good) failures++;
}

static void run(double bar, BOOL kept) {
    NSWindow *window = [[NSWindow alloc]
        initWithContentRect:NSMakeRect(120, 120, 640, 420)
                  styleMask:NSWindowStyleMaskTitled | NSWindowStyleMaskMiniaturizable |
                            NSWindowStyleMaskClosable | NSWindowStyleMaskResizable |
                            NSWindowStyleMaskFullSizeContentView
                    backing:NSBackingStoreBuffered
                      defer:NO];
    window.releasedWhenClosed = NO;
    window.titlebarAppearsTransparent = YES;
    window.titleVisibility = NSWindowTitleHidden;
    window.collectionBehavior |= NSWindowCollectionBehaviorFullScreenPrimary;
    NSToolbar *toolbar = [[NSToolbar alloc] initWithIdentifier:@"button-position"];
    toolbar.showsBaselineSeparator = NO;
    window.toolbar = toolbar;
    window.toolbarStyle = NSWindowToolbarStyleUnified;
    NSView *content = [[NSView alloc] initWithFrame:NSMakeRect(0, 0, 640, 420)];
    content.wantsLayer = YES;
    window.contentView = content;
    [window makeKeyAndOrderFront:nil];
    [NSApp activateIgnoringOtherApps:YES];
    pump(1.0);

    NSPoint before[3];
    for (int i = 0; i < 3; i++) before[i] = centre_of(window, [window standardWindowButton:KINDS[i]]);
    const char *how = kept ? "kept" : "once";
    NSButton *first = [window standardWindowButton:NSWindowCloseButton];
    printf("%s bar %.0f: the system's centre is at %.2fpt\n", how, bar, before[0].y);

    Keeper *keeper = [Keeper new];
    keeper.window = window;
    keeper.bar = bar;
    [keeper watchFullScreen];
    if (kept) [keeper keep]; else [keeper place];
    report(keeper, before, how, "moved", kept);

    // After Core Animation has committed (its observer has order 2000000), what is on the
    // screen is where the buttons are now.
    CFRunLoopObserverRef drawn = CFRunLoopObserverCreateWithHandler(
        NULL, kCFRunLoopBeforeWaiting, true, 2000001, ^(CFRunLoopObserverRef o, CFRunLoopActivity a) {
            if (keeper.fullScreen) return;
            keeper.frames++;
            for (int i = 0; i < 3; i++) {
                NSButton *button = [window standardWindowButton:KINDS[i]];
                if (fabs(centre_of(window, button).y - bar / 2) > 0.5) {
                    keeper.wrongFrames++;
                    break;
                }
            }
        });
    CFRunLoopAddObserver(CFRunLoopGetMain(), drawn, kCFRunLoopCommonModes);

    for (int step = 0; step <= 40; step++) {
        double t = step <= 20 ? step : 40 - step;
        [window setFrame:NSMakeRect(120, 120, 640 + 14 * t, 420 + 11 * t) display:YES];
        pump(0.02);
    }
    report(keeper, before, how, "after 41 resizes", kept);
    [window setFrame:NSMakeRect(120, 120, 760, 520) display:YES animate:YES];
    pump(0.3);
    report(keeper, before, how, "after an animated resize", kept);
    window.title = @"another title";
    pump(0.3);
    report(keeper, before, how, "after a new title", kept);
    window.appearance = [NSAppearance appearanceNamed:NSAppearanceNameDarkAqua];
    pump(0.3);
    report(keeper, before, how, "after a new appearance", kept);
    printf("%s bar %.0f: the close button is %s object as at the start\n", how, bar,
           first == [window standardWindowButton:NSWindowCloseButton] ? "the same" : "not the same");
    NSWindow *other = [[NSWindow alloc] initWithContentRect:NSMakeRect(700, 100, 200, 120)
                                                  styleMask:NSWindowStyleMaskTitled
                                                    backing:NSBackingStoreBuffered defer:NO];
    other.releasedWhenClosed = NO;
    [other makeKeyAndOrderFront:nil];
    pump(0.3);
    report(keeper, before, how, "while another window is key", kept);
    [other close];
    [window makeKeyAndOrderFront:nil];
    pump(0.3);

    [window toggleFullScreen:nil];
    for (int i = 0; i < 100 && !keeper.entered; i++) pump(0.1);
    pump(0.5);
    if (keeper.entered) {
        [window toggleFullScreen:nil];
        for (int i = 0; i < 100 && !keeper.left; i++) pump(0.1);
    }
    if (!keeper.entered || !keeper.left) {
        printf("FAIL: the window did not %s full screen, so nothing is known about it\n",
               keeper.entered ? "leave" : "enter");
        failures++;
    } else {
        pump(1.0);
        report(keeper, before, how, "after full screen", kept);
        [window setFrame:NSMakeRect(140, 140, 700, 460) display:YES];
        pump(0.3);
        report(keeper, before, how, "after full screen and a resize", kept);
    }
    printf("%s bar %.0f: %d moves, %d of %d frames with a button out of place\n", how, bar,
           keeper.moves, keeper.wrongFrames, keeper.frames);
    if (kept && (keeper.wrongFrames > 0 || keeper.frames == 0)) {
        puts("FAIL: a button was seen out of place, or no frame was looked at");
        failures++;
    }
    CFRunLoopRemoveObserver(CFRunLoopGetMain(), drawn, kCFRunLoopCommonModes);
    CFRelease(drawn);
    [NSNotificationCenter.defaultCenter removeObserver:keeper];
    if (keeper.beforeCommit) {
        CFRunLoopObserverInvalidate((__bridge CFRunLoopObserverRef)keeper.beforeCommit);
    }
    [window close];
    pump(0.3);
}

int main(void) {
    @autoreleasepool {
        setvbuf(stdout, NULL, _IOLBF, 0);
        [NSApplication sharedApplication];
        [NSApp setActivationPolicy:NSApplicationActivationPolicyRegular];
        [NSApp finishLaunching];
        run(36, NO);
        run(28, YES);
        run(36, YES);
        run(44, YES);
    }
    return failures ? 1 : 0;
}
PROBE

cc -fobjc-arc -Wall -Wno-deprecated-declarations "$work/probe.m" -framework AppKit -framework QuartzCore \
    -o "$work/probe" || { echo "FAIL: the probe did not compile"; exit 1; }
if [[ "${1:-}" == --compile-only ]]; then echo "compiled"; exit 0; fi
echo "macOS $(sw_vers -productVersion)"
"$work/probe" || { echo "FAIL: moved window buttons do not stay in the bar"; exit 1; }
echo "moved window buttons stay in the bar: ok"
