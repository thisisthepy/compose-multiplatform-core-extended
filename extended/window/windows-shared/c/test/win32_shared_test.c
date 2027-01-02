// Checks the parts of the shared Win32 window that are arithmetic (and the resize probe's
// judges, c/test/win32_probe_judge.h), that the objects the
// window is made of resolve every symbol the header declares, and that the records have
// the sizes the Kotlin/Native reader (src/.../Win32Records.kt) assumes. Compiled and run by the
// extended-window-windows-shared workflow with MSVC.
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <windows.h>
#include <wchar.h>
#include <io.h>
#include <fcntl.h>

#include "win32_buttons.h"
#include "win32_resize.h"
#include "win32_adapter.h"
#include "win32_ime_text.h"
#include "win32_wheel.h"
#include "win32_pan.h"
#include "win32_direct_manipulation.h"
#include "win32_keys.h"
#include "win32_caption.h"
#include "win32_multi.h"
#include "win32_file_dialog_spec.h"
#include "win32_placement.h"
#include "win32_scheme.h"
#include "win32_edit_menu.h"
#include "win32_popup_menu.h"
#include "win32_dpi.h"
#include "win32_native_views.h"
#include "win32_media_queue.h"
#include "win32_window.h"
#include "win32_probe_judge.h"
#include "win32_uia.h"
#include "win32_uia_client.h"

// The records the Kotlin side reads and writes by offset. A field added on one side only is
// a reader that silently reads the wrong bytes, so the sizes are fixed here.
_Static_assert(sizeof(struct dxc_event) == 136, "struct dxc_event is 136 bytes");
_Static_assert(offsetof(struct dxc_event, text) == 28, "dxc_event text starts at 28");
_Static_assert(offsetof(struct dxc_event, time_millis) == 128, "dxc_event time_millis starts at 128");
_Static_assert(sizeof(struct dxc_element) == 512, "struct dxc_element is 512 bytes");
_Static_assert(offsetof(struct dxc_element, row_count) == 504, "dxc_element row_count starts at 504");
_Static_assert(offsetof(struct dxc_element, row_index) == 508, "dxc_element row_index starts at 508");
_Static_assert(offsetof(struct dxc_element, role) == 0, "dxc_element role starts at 0");
_Static_assert(offsetof(struct dxc_element, x) == 4, "dxc_element x starts at 4");
_Static_assert(offsetof(struct dxc_element, y) == 8, "dxc_element y starts at 8");
_Static_assert(offsetof(struct dxc_element, width) == 12, "dxc_element width starts at 12");
_Static_assert(offsetof(struct dxc_element, height) == 16, "dxc_element height starts at 16");
_Static_assert(offsetof(struct dxc_element, label) == 20, "dxc_element label starts at 20");
_Static_assert(offsetof(struct dxc_element, id) == 116, "dxc_element id starts at 116");
_Static_assert(offsetof(struct dxc_element, parent_id) == 120, "dxc_element parent_id starts at 120");
_Static_assert(offsetof(struct dxc_element, states) == 124, "dxc_element states starts at 124");
_Static_assert(offsetof(struct dxc_element, actions) == 128, "dxc_element actions starts at 128");
_Static_assert(offsetof(struct dxc_element, flags) == 132, "dxc_element flags starts at 132");
_Static_assert(offsetof(struct dxc_element, range_min) == 136, "dxc_element range_min starts at 136");
_Static_assert(offsetof(struct dxc_element, range_max) == 140, "dxc_element range_max starts at 140");
_Static_assert(offsetof(struct dxc_element, range_value) == 144, "dxc_element range_value starts at 144");
_Static_assert(offsetof(struct dxc_element, value) == 148, "dxc_element value starts at 148");
_Static_assert(offsetof(struct dxc_element, hint) == 404, "dxc_element hint starts at 404");
_Static_assert(offsetof(struct dxc_element, active_option_id) == 500, "dxc_element active_option_id starts at 500");
_Static_assert(sizeof(struct dxc_native_window) == 5 * sizeof(void *), "five pointers");
// #401: the header's pan kinds are win32_pan.h's, and win32_window.c asserts its own copy against
// win32_pan.h the same way; Win32RecordsTest.kt ties the header to common's WindowEvent.
_Static_assert(DXC_EVENT_PAN_START == DXC_PAN_START, "the header's PAN_START is win32_pan.h's");
_Static_assert(DXC_EVENT_PAN_MOVE == DXC_PAN_MOVE, "the header's PAN_MOVE is win32_pan.h's");
_Static_assert(DXC_EVENT_PAN_END == DXC_PAN_END, "the header's PAN_END is win32_pan.h's");
_Static_assert(DXC_PAN_START == 25 && DXC_PAN_MOVE == 26 && DXC_PAN_END == 27, "common's WindowEvent numbers");

static int failures;

#define CHECK(condition) \
    do { if (!(condition)) { printf("fail: %s (line %d)\n", #condition, __LINE__); failures++; } } while (0)

#include "win32_route_test.h"
#include "win32_icon_test.h"

// EXT-WIN-13: nothing under extended/window names a renderer. The toasts wake whatever the
// application registered with dxc_notify_set_wake when an answer arrives, and no one before.
static int ext_win_13_wakes;
static void ext_win_13_wake(void) { ext_win_13_wakes++; }

static void ext_win_13_toasts_wake_the_registered_callback(void) {
    char key[8];
    int32_t value = 0;
    // Nothing registered: the answer is queued and nothing is called.
    dxc_notify_request_permission();
    CHECK(ext_win_13_wakes == 0);
    CHECK(dxc_notify_next_event(key, sizeof key, &value) == 2);  // DXC_NOTIFY_PERMISSION
    dxc_notify_set_wake(ext_win_13_wake);
    dxc_notify_request_permission();
    CHECK(ext_win_13_wakes == 1);
    CHECK(dxc_notify_next_event(key, sizeof key, &value) == 2);
    CHECK(value == 4);  // not started: DXC_PERMISSION_UNSUPPORTED
    dxc_notify_set_wake(NULL);
    dxc_notify_request_permission();
    CHECK(ext_win_13_wakes == 1);
    CHECK(dxc_notify_next_event(key, sizeof key, &value) == 2);
    CHECK(dxc_notify_next_event(key, sizeof key, &value) == 0);
}


// compose-rust #1168: the media transport controls' presses. The handlers run on threads of
// the system's and push; the UI thread drains. The queue is win32_media_queue.h, checked here
// without the Windows Runtime.
static void media_queue_is_empty_at_first(void) {
    struct dxc_media_queue queue = DXC_MEDIA_QUEUE_INIT;
    int64_t value = 99;
    CHECK(dxc_media_queue_pop(&queue, &value) == 0);
    CHECK(value == 99);  // untouched when there is nothing
}

static void media_queue_keeps_order_and_values(void) {
    struct dxc_media_queue queue = DXC_MEDIA_QUEUE_INIT;
    int64_t value = 0;
    dxc_media_queue_push(&queue, DXC_MEDIA_PLAY, 0);
    dxc_media_queue_push(&queue, DXC_MEDIA_SEEK, 83000);
    dxc_media_queue_push(&queue, DXC_MEDIA_SKIP, -15000);
    dxc_media_queue_push(&queue, DXC_MEDIA_PAUSE, 0);
    CHECK(dxc_media_queue_pop(&queue, &value) == DXC_MEDIA_PLAY);
    CHECK(value == 0);
    CHECK(dxc_media_queue_pop(&queue, &value) == DXC_MEDIA_SEEK);
    CHECK(value == 83000);
    CHECK(dxc_media_queue_pop(&queue, &value) == DXC_MEDIA_SKIP);
    CHECK(value == -15000);
    CHECK(dxc_media_queue_pop(&queue, &value) == DXC_MEDIA_PAUSE);
    CHECK(dxc_media_queue_pop(&queue, &value) == 0);
    // The constants are the ones the renderer reads.
    CHECK(DXC_MEDIA_PLAY == 1 && DXC_MEDIA_PAUSE == 2 && DXC_MEDIA_TOGGLE == 3);
    CHECK(DXC_MEDIA_SEEK == 4 && DXC_MEDIA_SKIP == 5);
}

// A full queue forgets its oldest press rather than the newest: the latest seek is the one wanted.
static void media_queue_drops_the_oldest_when_full(void) {
    struct dxc_media_queue queue = DXC_MEDIA_QUEUE_INIT;
    int64_t value = 0;
    for (int64_t i = 0; i < DXC_MEDIA_QUEUE_CAPACITY + 6; i++) dxc_media_queue_push(&queue, DXC_MEDIA_SEEK, i);
    int count = 0;
    int64_t first = -1, last = -1;
    while (dxc_media_queue_pop(&queue, &value) == DXC_MEDIA_SEEK) {
        if (count == 0) first = value;
        last = value;
        count++;
    }
    CHECK(count == DXC_MEDIA_QUEUE_CAPACITY);
    CHECK(first == 6);
    CHECK(last == DXC_MEDIA_QUEUE_CAPACITY + 5);
}

#define MEDIA_QUEUE_PUSHES 20000
static DWORD WINAPI media_queue_producer(LPVOID queue) {
    for (int64_t i = 0; i < MEDIA_QUEUE_PUSHES; i++) {
        dxc_media_queue_push((struct dxc_media_queue *)queue, DXC_MEDIA_SEEK, i);
        if ((i & 63) == 0) Sleep(0);
    }
    return 0;
}

// Pushed from another thread while this one drains: what arrives is in the order pushed, and
// the last press always arrives.
static void media_queue_takes_presses_from_another_thread(void) {
    static struct dxc_media_queue queue = DXC_MEDIA_QUEUE_INIT;
    HANDLE thread = CreateThread(NULL, 0, media_queue_producer, &queue, 0, NULL);
    CHECK(thread != NULL);
    if (thread == NULL) return;
    int64_t previous = -1, value = 0;
    int ordered = 1, done = 0;
    while (!done) {
        done = WaitForSingleObject(thread, 0) == WAIT_OBJECT_0;
        int32_t kind;
        while ((kind = dxc_media_queue_pop(&queue, &value)) != 0) {
            if (kind != DXC_MEDIA_SEEK || value <= previous) ordered = 0;
            previous = value;
        }
    }
    CloseHandle(thread);
    CHECK(ordered);
    CHECK(previous == MEDIA_QUEUE_PUSHES - 1);
}

// Before start, and where there is no window to attach to, every call is a quiet no.
static void media_controls_are_safe_without_a_window(void) {
    int64_t value = 7;
    dxc_media_controls_update("before start", 1, 1000, 60000, 1.0);
    dxc_media_controls_update(NULL, 0, 0, 0, 0.0);
    dxc_media_controls_clear();
    CHECK(dxc_media_controls_next_event(&value) == 0);
    dxc_media_controls_set_wake(NULL);
    int32_t started = dxc_media_controls_start();
    CHECK(started == 0 || started == 1);
    dxc_media_controls_update("t\xC3\xADtulo \xF0\x9F\x8E\xB5", 1, 5000, 60000, 1.5);
    dxc_media_controls_update("live", 0, 5000, 0, 1.0);
    dxc_media_controls_clear();
    CHECK(dxc_media_controls_start() == started);  // a second start answers the same
    CHECK(dxc_media_controls_next_event(&value) == 0);
}

// The first window's outside against the work area of its monitor (#185).
static int placement_is(struct dxc_placement_rect r, int32_t l, int32_t t, int32_t rt, int32_t b) {
    return r.left == l && r.top == t && r.right == rt && r.bottom == b;
}

static void first_window_placement(void) {
    // A 1280x800 monitor whose taskbar leaves 1280x752.
    struct dxc_placement_rect work = {0, 0, 1280, 752};
    // Too big: shrunk to the work area and placed on it.
    CHECK(placement_is(dxc_placement_fit(work, 1616, 1039, 0, 0, 0, 0, 0), 0, 0, 1280, 752));
    // Too wide only: the height is kept and the window centred vertically.
    CHECK(placement_is(dxc_placement_fit(work, 1600, 600, 0, 0, 0, 0, 0), 0, 76, 1280, 676));
    // Fits: unchanged in size, centred as before.
    CHECK(placement_is(dxc_placement_fit(work, 800, 600, 0, 0, 0, 0, 0), 240, 76, 1040, 676));
    // Fits at an explicit position: left where it was asked for.
    CHECK(placement_is(dxc_placement_fit(work, 800, 600, 0, 0, 1, 100, 50), 100, 50, 900, 650));
    // Explicit position off the left and the top: pulled in so the caption is reachable.
    CHECK(placement_is(dxc_placement_fit(work, 800, 600, 0, 0, 1, -300, -40), 0, 0, 800, 600));
    // Off the right and the bottom: pulled back so the whole outside is on the monitor.
    CHECK(placement_is(dxc_placement_fit(work, 800, 600, 0, 0, 1, 1000, 700), 480, 152, 1280, 752));
    // Too big and positioned: shrunk, then placed at the work area's corner.
    CHECK(placement_is(dxc_placement_fit(work, 2000, 1200, 0, 0, 1, 300, 300), 0, 0, 1280, 752));
    // A minimum larger than the work area gives way to it; a smaller one still holds.
    CHECK(placement_is(dxc_placement_fit(work, 1600, 1000, 1400, 900, 0, 0, 0), 0, 0, 1280, 752));
    CHECK(placement_is(dxc_placement_fit(work, 200, 100, 400, 300, 0, 0, 0), 440, 226, 840, 526));

    // A secondary monitor left of and above the primary one, 1920x1040 of work area.
    struct dxc_placement_rect second = {-1920, -200, 0, 840};
    CHECK(placement_is(dxc_placement_fit(second, 2400, 1400, 0, 0, 0, 0, 0), -1920, -200, 0, 840));
    CHECK(placement_is(dxc_placement_fit(second, 800, 600, 0, 0, 0, 0, 0), -1360, 20, -560, 620));
    CHECK(placement_is(dxc_placement_fit(second, 800, 600, 0, 0, 1, -2500, -900), -1920, -200, -1120, 400));
    CHECK(placement_is(dxc_placement_fit(second, 800, 600, 0, 0, 1, -100, 600), -800, 240, 0, 840));

    // 150%: 1600x1000 points are 2400x1500 pixels plus the frame, on a monitor whose work
    // area is 2560x1392 pixels (1706x928 points).
    struct dxc_placement_rect scaled = {0, 0, 2560, 1392};
    CHECK(placement_is(dxc_placement_fit(scaled, 2422, 1556, 0, 0, 0, 0, 0), 69, 0, 2491, 1392));
    // 800x600 points at 150% fit and keep their size.
    CHECK(placement_is(dxc_placement_fit(scaled, 1222, 956, 0, 0, 0, 0, 0), 669, 218, 1891, 1174));
}

// A size given outside a drag is drawn before the window takes it (FR-19.8, compose-rust#684).
static void resize_predraw_decisions(void) {
    struct dxc_resize resize;
    memset(&resize, 0, sizeof resize);
    // Maximised from 624x472: drawn ahead (resize frames are always on the CPU).
    CHECK(dxc_resize_predraw_wanted(&resize, 0, 1024, 728, 624, 472, 624, 472) == 1);
    // Not while a frame is being drawn, not for a minimised window.
    CHECK(dxc_resize_predraw_wanted(&resize, 1, 1024, 728, 624, 472, 624, 472) == 0);
    CHECK(dxc_resize_predraw_wanted(&resize, 0, 0, 0, 624, 472, 624, 472) == 0);
    // A frame change that keeps the client size, or a size already on screen: nothing to draw.
    CHECK(dxc_resize_predraw_wanted(&resize, 0, 624, 472, 624, 472, 624, 472) == 0);
    CHECK(dxc_resize_predraw_wanted(&resize, 0, 496, 720, 624, 472, 496, 720) == 0);
    // Inside a drag WM_SIZE draws each step.
    dxc_resize_begin_drag(&resize);
    CHECK(dxc_resize_predraw_wanted(&resize, 0, 1024, 728, 624, 472, 624, 472) == 0);
    dxc_resize_end_drag(&resize);

    // Issue 245: inside a drag each step is drawn ahead too, by its own rule, so the window
    // never has a new rectangle for the length of a draw with the old picture in it.
    CHECK(dxc_resize_drag_predraw_wanted(&resize, 0, 1, 616, 472, 624, 472) == 0);
    dxc_resize_begin_drag(&resize);
    CHECK(dxc_resize_drag_predraw_wanted(&resize, 0, 1, 616, 472, 624, 472) == 1);
    CHECK(dxc_resize_drag_predraw_wanted(&resize, 0, 1, 632, 480, 624, 472) == 1);
    // Not for a move that keeps the size, an empty client area, a frame already
    // being drawn, or where it is turned off.
    CHECK(dxc_resize_drag_predraw_wanted(&resize, 0, 1, 624, 472, 624, 472) == 0);
    CHECK(dxc_resize_drag_predraw_wanted(&resize, 0, 1, 0, 472, 624, 472) == 0);
    CHECK(dxc_resize_drag_predraw_wanted(&resize, 1, 1, 616, 472, 624, 472) == 0);
    CHECK(dxc_resize_drag_predraw_wanted(&resize, 0, 0, 616, 472, 624, 472) == 0);
    dxc_resize_end_drag(&resize);
    struct dxc_predrawn predrawn;
    memset(&predrawn, 0, sizeof predrawn);
    CHECK(dxc_predrawn_take(&predrawn, 1024, 728) == 0);
    dxc_predrawn_set(&predrawn, 1024, 728);
    CHECK(dxc_predrawn_take(&predrawn, 1024, 728) == 1);
    // Shown once.
    CHECK(dxc_predrawn_take(&predrawn, 1024, 728) == 0);
    // Drawn for a size the window did not get: dropped, and the size is drawn as usual.
    dxc_predrawn_set(&predrawn, 1024, 728);
    CHECK(dxc_predrawn_take(&predrawn, 1008, 728) == 0);
    CHECK(dxc_predrawn_take(&predrawn, 1024, 728) == 0);
}

static void resize_decisions(void) {
    struct dxc_resize resize;
    memset(&resize, 0, sizeof resize);
    int32_t width = 0, height = 0;

    CHECK(dxc_resize_take(&resize, &width, &height) == 0);

    dxc_resize_fitted(&resize, 800, 600);
    dxc_resize_note(&resize, 800, 600);
    CHECK(dxc_resize_take(&resize, &width, &height) == 0);
    CHECK(resize.wanted_width == 0);

    dxc_resize_note(&resize, 1024, 768);
    CHECK(dxc_resize_take(&resize, &width, &height) == 1);
    CHECK(width == 1024 && height == 768);
    CHECK(dxc_resize_take(&resize, &width, &height) == 0);

    CHECK(dxc_resize_draw_here(&resize) == 0);

    // A refused refit asks again for the size, a few frames in a row, then waits for the next.
    struct dxc_resize refused;
    memset(&refused, 0, sizeof refused);
    dxc_resize_fitted(&refused, 800, 600);
    dxc_resize_note(&refused, 1024, 768);
    for (int i = 0; i < DXC_RESIZE_RETRIES; i++) {
        CHECK(dxc_resize_take(&refused, &width, &height) == 1);
        CHECK(width == 1024 && height == 768);
        CHECK(dxc_resize_refused(&refused, width, height) == 1);
    }
    CHECK(dxc_resize_take(&refused, &width, &height) == 1);
    CHECK(dxc_resize_refused(&refused, width, height) == 0);
    CHECK(dxc_resize_take(&refused, &width, &height) == 0);
    CHECK(refused.fitted_width == 800 && refused.fitted_height == 600);
    // A new size starts the count again, and a refit that succeeds ends it.
    dxc_resize_note(&refused, 1280, 720);
    CHECK(dxc_resize_take(&refused, &width, &height) == 1);
    CHECK(dxc_resize_refused(&refused, width, height) == 1);
    CHECK(dxc_resize_take(&refused, &width, &height) == 1);
    dxc_resize_fitted(&refused, width, height);
    CHECK(refused.refusals == 0);
    CHECK(dxc_resize_take(&refused, &width, &height) == 0);
    // A size given while the refused one was waiting is the one asked for next.
    dxc_resize_note(&refused, 640, 480);
    CHECK(dxc_resize_take(&refused, &width, &height) == 1);
    dxc_resize_note(&refused, 700, 500);
    CHECK(dxc_resize_refused(&refused, 640, 480) == 1);
    CHECK(dxc_resize_take(&refused, &width, &height) == 1);
    CHECK(width == 700 && height == 500);

    dxc_resize_begin_drag(&resize);
    CHECK(dxc_resize_draw_here(&resize) == 1);
    dxc_resize_end_drag(&resize);
    CHECK(dxc_resize_draw_here(&resize) == 0);
}

// The values Kotlin's WindowEvent names, and a right-button press carrying its own flag.
static void pointer_buttons(void) {
    CHECK(DXC_PRIMARY_HELD == 1 && DXC_SECONDARY_HELD == 2 && DXC_MIDDLE_HELD == 4);
    CHECK(DXC_BACK_HELD == 8 && DXC_FORWARD_HELD == 16);
    CHECK(DXC_SECONDARY_BUTTON == (1 << 16) && DXC_MIDDLE_BUTTON == (1 << 17));
    CHECK(DXC_BACK_BUTTON == (1 << 18) && DXC_FORWARD_BUTTON == (1 << 19));
    CHECK(dxc_pointer_buttons(DXC_SECONDARY_HELD, DXC_SECONDARY_BUTTON) == (DXC_SECONDARY_HELD | DXC_SECONDARY_BUTTON));
    CHECK(dxc_pointer_buttons(DXC_PRIMARY_HELD, DXC_SECONDARY_BUTTON) == (DXC_PRIMARY_HELD | DXC_SECONDARY_BUTTON));
    CHECK(dxc_pointer_buttons(DXC_MIDDLE_HELD, DXC_MIDDLE_BUTTON) == (DXC_MIDDLE_HELD | DXC_MIDDLE_BUTTON));
    CHECK(dxc_pointer_buttons(0, DXC_BACK_BUTTON) == DXC_BACK_BUTTON);
    CHECK(dxc_pointer_buttons(DXC_PRIMARY_HELD, 0) == DXC_PRIMARY_HELD);
}

static void wheel_direction(void) {
    float x = 1.0f, y = 1.0f;
    // A notch away from the reader is a scroll up, which Compose reads as a negative y.
    dxc_wheel_to_scroll(120, 0, 3.0f, &x, &y);
    CHECK(x == 0.0f && y == -3.0f);
    dxc_wheel_to_scroll(-120, 0, 3.0f, &x, &y);
    CHECK(x == 0.0f && y == 3.0f);
    // A tilt to the right is a positive x on both sides.
    dxc_wheel_to_scroll(120, 1, 3.0f, &x, &y);
    CHECK(x == 3.0f && y == 0.0f);
    // A touchpad step of a quarter notch stays a quarter, not zero.
    dxc_wheel_to_scroll(30, 0, 1.0f, &x, &y);
    CHECK(x == 0.0f && y == -0.25f);
    dxc_wheel_to_scroll(30, 1, 1.0f, &x, &y);
    CHECK(x == 0.25f && y == 0.0f);
}

static void utf8_conversion(void) {
    const uint16_t pair[] = { 0xd83d, 0xde00 };
    char out[16];
    CHECK(dxc_utf16_to_utf8(pair, 2, out, sizeof out) == 4);
    CHECK((unsigned char)out[0] == 0xf0 && out[4] == '\0');
    const uint16_t lone[] = { 0xd800 };
    CHECK(dxc_utf16_to_utf8(lone, 1, out, sizeof out) == 3);
    const uint16_t ascii[] = { 'h', 'i' };
    CHECK(dxc_utf16_to_utf8(ascii, 2, out, sizeof out) == 2);
    CHECK(strcmp(out, "hi") == 0);
}

// The frame time is the performance counter in nanoseconds: it never goes backwards and it
// moves at the counter's rate.
static void frame_time(void) {
    int64_t first = dxc_native_frame_time_nanos();
    int64_t second = dxc_native_frame_time_nanos();
    CHECK(first > 0);
    CHECK(second >= first);
}

// The X11 calls the native image carries here answer that they have nothing.
static void x11_names(void) {
    int32_t x = 7, y = 7, width = 7, height = 7;
    char text[4] = "abc";
    dxc_native_window_origin(&x, &y);
    dxc_native_window_server_size(&width, &height);
    CHECK(x == 0 && y == 0 && width == 0 && height == 0);
    CHECK(dxc_native_window_focused() == 0);
    // Not one of them any more, but with no window and nothing composed it answers the same.
    CHECK(dxc_native_ime_reset(text, sizeof text) == 0 && text[0] == 0);
    CHECK(dxc_native_ime_reset(NULL, 0) == 0);
    CHECK(dxc_native_resize_serial() == 0);
}

// The caption hit test at 100%, 150% and 200%: maximise answers as the maximise button so
// Snap Layouts shows, minimise and close stay client area, the rest drags the window.
static void caption_zones(void) {
    const int32_t dpis[] = {96, 144, 192};
    for (int i = 0; i < 3; i++) {
        int32_t dpi = dpis[i];
        int32_t button = dxc_caption_scale(46, dpi);
        int32_t height = dxc_caption_scale(32, dpi);
        int32_t width = 1200;
        int32_t mid = height / 2;
        CHECK(button == 46 * dpi / 96 && height == 32 * dpi / 96);
        CHECK(dxc_caption_zone_at(width - button / 2, mid, width, dpi, 0, 8, 1, 0) == DXC_CAPTION_ZONE_CLOSE);
        CHECK(dxc_caption_zone_at(width - button * 3 / 2, mid, width, dpi, 0, 8, 1, 0) == DXC_CAPTION_ZONE_MAXIMISE);
        CHECK(dxc_caption_zone_at(width - button * 5 / 2, mid, width, dpi, 0, 8, 1, 0) == DXC_CAPTION_ZONE_MINIMISE);
        CHECK(dxc_caption_zone_at(width - button * 3 - 1, mid, width, dpi, 0, 8, 1, 0) == DXC_CAPTION_ZONE_CAPTION);
        CHECK(dxc_caption_zone_at(width / 2, mid, width, dpi, 0, 8, 1, 0) == DXC_CAPTION_ZONE_CAPTION);
        CHECK(dxc_caption_zone_at(width - button * 3 / 2, height, width, dpi, 0, 8, 1, 0) == DXC_CAPTION_ZONE_CLIENT);
        CHECK(dxc_caption_zone_at(width / 2, 2, width, dpi, 0, 8, 1, 0) == DXC_CAPTION_ZONE_TOP);
        // Maximised or fixed size: no top band, the buttons reach the top edge.
        CHECK(dxc_caption_zone_at(width - button * 3 / 2, 2, width, dpi, 0, 8, 1, 1) == DXC_CAPTION_ZONE_MAXIMISE);
        CHECK(dxc_caption_zone_at(width / 2, 2, width, dpi, 0, 8, 0, 0) == DXC_CAPTION_ZONE_CAPTION);
    }
}

// FR-19.7: the caption strip is as tall as the window was configured (a Normal title bar is
// taller than Simple's 32). A point below 32 but inside the taller strip is still caption, under
// the buttons too, which stay 32 at the top of it; 0 is the 32 point default.
static void fr19_7_caption_height_is_the_configured_one(void) {
    const int32_t dpis[] = {96, 144, 192};
    for (int i = 0; i < 3; i++) {
        int32_t dpi = dpis[i];
        int32_t width = 1200;
        int32_t button = dxc_caption_scale(46, dpi);
        int32_t low = dxc_caption_scale(40, dpi);
        CHECK(dxc_caption_zone_at(width / 2, low, width, dpi, 44, 8, 1, 0) == DXC_CAPTION_ZONE_CAPTION);
        // The buttons are 32 at the top of the strip, however tall it is: just above their
        // bottom edge each is a button, and from there down the strip moves the window.
        int32_t buttons = dxc_caption_scale(32, dpi);
        CHECK(dxc_caption_zone_at(width - button / 2, buttons - 1, width, dpi, 44, 8, 1, 0) == DXC_CAPTION_ZONE_CLOSE);
        CHECK(dxc_caption_zone_at(width - button * 3 / 2, buttons - 1, width, dpi, 44, 8, 1, 0) == DXC_CAPTION_ZONE_MAXIMISE);
        CHECK(dxc_caption_zone_at(width - button * 5 / 2, buttons - 1, width, dpi, 44, 8, 1, 0) == DXC_CAPTION_ZONE_MINIMISE);
        for (int32_t from_right = button / 2; from_right < button * 3; from_right += button) {
            CHECK(dxc_caption_zone_at(width - from_right, buttons, width, dpi, 44, 8, 1, 0) == DXC_CAPTION_ZONE_CAPTION);
            CHECK(dxc_caption_zone_at(width - from_right, low, width, dpi, 44, 8, 1, 0) == DXC_CAPTION_ZONE_CAPTION);
        }
        // A maximised window's top right corner is close, in the taller strip as well.
        CHECK(dxc_caption_zone_at(width - 1, 0, width, dpi, 44, 8, 1, 1) == DXC_CAPTION_ZONE_CLOSE);
        CHECK(dxc_caption_zone_at(width / 2, low, width, dpi, 0, 8, 1, 0) == DXC_CAPTION_ZONE_CLIENT);
        CHECK(dxc_caption_zone_at(width / 2, low, width, dpi, 32, 8, 1, 0) == DXC_CAPTION_ZONE_CLIENT);
        CHECK(dxc_caption_zone_at(width / 2, dxc_caption_scale(44, dpi), width, dpi, 44, 8, 1, 0) == DXC_CAPTION_ZONE_CLIENT);
    }
}

// What the scene hears while the pointer crosses between the maximise button (non-client)
// and the buttons beside it (client area): every hover ends, none ends twice, none ends
// while a button is held (#171).
static void caption_pointer_crossings(void) {
    struct dxc_caption_pointer pointer = {0};
    // Onto the maximise button and along it.
    CHECK(dxc_caption_nc_move(&pointer, 1) == DXC_CAPTION_FORWARD_MOVE);
    CHECK(dxc_caption_nc_move(&pointer, 1) == DXC_CAPTION_FORWARD_MOVE);
    // Up onto the top band or left onto the caption: Windows sends no leave, the scene is told.
    CHECK(dxc_caption_nc_move(&pointer, 0) == DXC_CAPTION_FORWARD_LEAVE);
    // Further along the caption says nothing more, and neither does leaving the window from there.
    CHECK(dxc_caption_nc_move(&pointer, 0) == DXC_CAPTION_FORWARD_NONE);
    CHECK(dxc_caption_nc_leave(&pointer, 0) == DXC_CAPTION_FORWARD_NONE);

    // Off the maximise button and out of the window.
    CHECK(dxc_caption_nc_move(&pointer, 1) == DXC_CAPTION_FORWARD_MOVE);
    CHECK(dxc_caption_nc_leave(&pointer, 0) == DXC_CAPTION_FORWARD_LEAVE);
    CHECK(dxc_caption_nc_leave(&pointer, 0) == DXC_CAPTION_FORWARD_NONE);

    // Maximise to close, the client move first: the late non-client leave must not end the
    // hover the close button has just been given.
    CHECK(dxc_caption_nc_move(&pointer, 1) == DXC_CAPTION_FORWARD_MOVE);
    dxc_caption_client_move(&pointer);
    CHECK(dxc_caption_nc_leave(&pointer, 0) == DXC_CAPTION_FORWARD_NONE);
    // Close to maximise, the non-client move first: the late client leave is not passed on.
    CHECK(dxc_caption_nc_move(&pointer, 1) == DXC_CAPTION_FORWARD_MOVE);
    CHECK(dxc_caption_client_leave(&pointer, 0) == DXC_CAPTION_FORWARD_NONE);
    CHECK(pointer.over_maximise == 1);
    // The same crossings with the leave first: a leave, then the move that follows it.
    CHECK(dxc_caption_nc_leave(&pointer, 0) == DXC_CAPTION_FORWARD_LEAVE);
    dxc_caption_client_move(&pointer);
    CHECK(dxc_caption_client_leave(&pointer, 0) == DXC_CAPTION_FORWARD_LEAVE);
    CHECK(dxc_caption_nc_move(&pointer, 1) == DXC_CAPTION_FORWARD_MOVE);

    // Pressed on the maximise button: the mouse is captured, Windows says the pointer left the
    // non-client area, and the scene keeps its press.
    CHECK(dxc_caption_nc_leave(&pointer, 1) == DXC_CAPTION_FORWARD_NONE);
    CHECK(pointer.over_maximise == 0);
    // A drag that leaves the window with a button down is not the end of the drag.
    dxc_caption_client_move(&pointer);
    CHECK(dxc_caption_client_leave(&pointer, 1) == DXC_CAPTION_FORWARD_NONE);
    // Off the close button and out of the window with nothing held.
    CHECK(dxc_caption_client_leave(&pointer, 0) == DXC_CAPTION_FORWARD_LEAVE);
    // The point of a leave is outside every window, whatever its size.
    CHECK(DXC_CAPTION_OUTSIDE < 0);
}

// ---- Several windows in one process (FR-53) -------------------------------------------------

// The table finds the state of a window from its handle, and only that window's.
static void fr53_window_table_finds_state_by_handle(void) {
    struct dxc_window_table table;
    memset(&table, 0, sizeof table);
    int first_state = 1, second_state = 2;
    void *first = (void *)(uintptr_t)0x1000;
    void *second = (void *)(uintptr_t)0x2000;
    CHECK(dxc_table_find(&table, first) == NULL);
    CHECK(dxc_table_add(&table, first, &first_state) == 0);
    CHECK(dxc_table_add(&table, second, &second_state) == 0);
    CHECK(dxc_table_add(&table, first, &second_state) == 1);
    CHECK(table.count == 2);
    CHECK(dxc_table_find(&table, first) == &first_state);
    CHECK(dxc_table_find(&table, second) == &second_state);
    CHECK(dxc_table_handle_of(&table, &second_state) == second);
    CHECK(dxc_table_remove(&table, first) == &first_state);
    CHECK(dxc_table_find(&table, first) == NULL);
    CHECK(dxc_table_find(&table, second) == &second_state);
    CHECK(table.count == 1);
    CHECK(dxc_table_remove(&table, first) == NULL);
    for (uintptr_t index = 1; index <= DXC_MAX_WINDOWS; index++) {
        dxc_table_add(&table, (void *)(index * 16), &first_state);
    }
    CHECK(table.count == DXC_MAX_WINDOWS);
    CHECK(dxc_table_add(&table, (void *)(uintptr_t)0x99990, &first_state) == 1);
}

// The first window sets the process-wide state up and the last one takes it down.
static void fr53_shared_state_is_counted_by_windows(void) {
    struct dxc_shared shared;
    memset(&shared, 0, sizeof shared);
    CHECK(dxc_shared_release(&shared) == 0);
    CHECK(dxc_shared_acquire(&shared) == 1);
    CHECK(dxc_shared_acquire(&shared) == 0);
    CHECK(dxc_shared_release(&shared) == 0);
    CHECK(dxc_shared_release(&shared) == 1);
    CHECK(dxc_shared_acquire(&shared) == 1);
}

// Points to pixels and back, at the scales Windows offers, for positions either side of zero.
static void fr53_points_round_trip_at_every_scale(void) {
    const uint32_t dpis[] = {96, 120, 144, 168, 192, 288};
    const int32_t values[] = {0, 1, 7, 100, 333, 1919, -1, -7, -640, -1920};
    for (int d = 0; d < 6; d++) {
        for (int v = 0; v < 10; v++) {
            int32_t pixels = dxc_points_to_pixels(values[v], dpis[d]);
            CHECK(dxc_pixels_to_points(pixels, dpis[d]) == values[v]);
        }
    }
    CHECK(dxc_points_to_pixels(100, 96) == 100);
    CHECK(dxc_points_to_pixels(100, 144) == 150);
    CHECK(dxc_points_to_pixels(-100, 144) == -150);
    CHECK(dxc_points_to_pixels(1, 120) == 1);
    CHECK(dxc_points_to_pixels(3, 120) == 4);
    CHECK(dxc_points_to_pixels(-3, 120) == -4);
}

// Following the pointer: wherever the pointer is, the anchor point of the content is under it.
static void fr53_follow_pointer_keeps_anchor_under_pointer(void) {
    const uint32_t dpis[] = {96, 144, 192};
    for (int d = 0; d < 3; d++) {
        uint32_t dpi = dpis[d];
        int32_t pointers[] = {0, 17, 640, 1333, -250};
        for (int p = 0; p < 5; p++) {
            // The content starts 8 pixels inside the frame on the sides and 31 below the top.
            int32_t offset_x = 8, offset_y = 31;
            int32_t left = dxc_follow_origin(pointers[p], 24.0f, dpi, offset_x);
            int32_t top = dxc_follow_origin(pointers[p] + 9, 12.5f, dpi, offset_y);
            int32_t anchor_x_pixels = dxc_points_to_pixels(24, dpi);
            CHECK(left + offset_x + anchor_x_pixels == pointers[p]);
            int32_t anchor_y = top + offset_y;
            int32_t expected_anchor_y = (int32_t)(12.5f * (float)dpi / 96.0f + 0.5f);
            CHECK(anchor_y + expected_anchor_y == pointers[p] + 9);
        }
    }
    CHECK(dxc_follow_decide(1, 0) == DXC_FOLLOW_KEEP);
    CHECK(dxc_follow_decide(0, 0) == DXC_FOLLOW_RELEASED);
    CHECK(dxc_follow_decide(1, 1) == DXC_FOLLOW_CANCELLED);
    CHECK(dxc_follow_decide(0, 1) == DXC_FOLLOW_CANCELLED);
}

// One window pumps as it always has; with several, a second pump in the same turn does not wait.
static void fr53_second_pump_in_the_same_turn_does_not_wait(void) {
    CHECK(dxc_pump_waits(0, 1000, 999, 2000) == 1);
    CHECK(dxc_pump_waits(1, 1000, 999, 2000) == 1);
    CHECK(dxc_pump_waits(2, 1000, 999, 2000) == 0);
    CHECK(dxc_pump_waits(2, 10000, 999, 2000) == 1);
}

static int real_windows_ok;

static int open_test_window(struct dxc_native_window *window, const char *title) {
    return dxc_native_window_open(title, 320, 240, window) == 0;
}

static void pump_all(void) {
    dxc_native_pump(0.0);
    dxc_native_pump(0.0);
}

// Where the application owns the caption strip (Chrome::FullSize) the strip is its content and
// the scene moves the window from it; elsewhere the system's caption takes the press. A drag
// the scene begins is handed to the system with the hit test code of its edge.
static void fr19_9_app_caption_decisions(void) {
    CHECK(dxc_caption_zone_is_system_caption(DXC_CAPTION_ZONE_CAPTION, 0));
    CHECK(!dxc_caption_zone_is_system_caption(DXC_CAPTION_ZONE_CAPTION, 1));
    CHECK(!dxc_caption_zone_is_system_caption(DXC_CAPTION_ZONE_CLOSE, 0));
    CHECK(!dxc_caption_zone_is_system_caption(DXC_CAPTION_ZONE_CLIENT, 0));
    CHECK(dxc_drag_hit_code(0) == HTCAPTION);
    CHECK(dxc_drag_hit_code(1) == HTLEFT);
    CHECK(dxc_drag_hit_code(2) == HTRIGHT);
    CHECK(dxc_drag_hit_code(3) == HTTOP);
    CHECK(dxc_drag_hit_code(4) == HTBOTTOM);
    CHECK(dxc_drag_hit_code(5) == HTTOPLEFT);
    CHECK(dxc_drag_hit_code(6) == HTTOPRIGHT);
    CHECK(dxc_drag_hit_code(7) == HTBOTTOMLEFT);
    CHECK(dxc_drag_hit_code(8) == HTBOTTOMRIGHT);
    CHECK(dxc_drag_hit_code(9) == -1 && dxc_drag_hit_code(-1) == -1);
}

// A real window asked what is under a point in the empty part of its caption strip: the
// caption, which the system moves, by default; client area, which the scene gets, once the
// application owns the strip. The setting is the next window's and is cleared by configure.
static void fr19_9_app_caption_strip_is_client_area(void) {
    for (int app = 0; app <= 1; app++) {
        dxc_native_window_configure(1, 0, 0, 0, 0);
        if (app) {
            dxc_native_window_configure_app_caption(1);
        }
        struct dxc_native_window window;
        memset(&window, 0, sizeof window);
        if (!open_test_window(&window, app ? "app caption" : "system caption")) {
            printf("skip: fr19_9_app_caption_strip_is_client_area (no window here)\n");
            return;
        }
        pump_all();
        HWND hwnd = (HWND)window.window;
        RECT client;
        CHECK(GetClientRect(hwnd, &client));
        int32_t dpi = (int32_t)GetDpiForWindow(hwnd);
        if (dpi == 0) {
            dpi = 96;
        }
        // A third of the way across, half way down the strip: clear of the buttons and the
        // top resize band.
        POINT point = {client.right / 3, dxc_caption_scale(DXC_CAPTION_HEIGHT_DIP, dpi) / 2};
        CHECK(ClientToScreen(hwnd, &point));
        LRESULT where = SendMessageW(hwnd, WM_NCHITTEST, 0, MAKELPARAM(point.x, point.y));
        if (app) {
            CHECK(where == HTCLIENT);
        } else {
            CHECK(where == HTCAPTION);
        }
        dxc_native_window_destroy(window.window);
        pump_all();
    }
    // configure cleared it: the next window has the system's caption again.
    dxc_native_window_configure(1, 0, 0, 0, 0);
}

// Two real windows, on the software Direct3D 12 adapter if the machine has no other. Where the
// runner cannot make a window at all, the checks that need one say so and are skipped.
static void fr53_two_windows_have_independent_state(void) {
    struct dxc_native_window a, b;
    memset(&a, 0, sizeof a);
    memset(&b, 0, sizeof b);
    if (!open_test_window(&a, "a")) {
        printf("skip: fr53 real windows (the first window could not be made here)\n");
        return;
    }
    if (!open_test_window(&b, "b")) {
        printf("fail: fr53 the second window could not be made\n");
        failures++;
        return;
    }
    real_windows_ok = 1;
    CHECK(a.window != b.window);
    CHECK(dxc_native_window_count() == 2);

    dxc_native_window_select(a.window);
    dxc_native_window_set_position(120, 140);
    dxc_native_window_set_close_deferred(1);
    dxc_native_window_select(b.window);
    dxc_native_window_set_position(480, 320);

    int32_t x = 0, y = 0, width = 0, height = 0;
    dxc_native_window_select(a.window);
    CHECK(dxc_native_window_bounds(&x, &y, &width, &height) == 1);
    CHECK(x == 120 && y == 140);
    dxc_native_window_select(b.window);
    CHECK(dxc_native_window_bounds(&x, &y, &width, &height) == 1);
    CHECK(x == 480 && y == 320);

    // Each keeps its own events and its own size, set apart from the other's.
    dxc_native_window_select(a.window);
    dxc_native_window_set_content_size(300, 200);
    dxc_native_window_select(b.window);
    dxc_native_window_set_content_size(500, 360);
    pump_all();
    RECT a_client, b_client;
    CHECK(GetClientRect((HWND)a.window, &a_client));
    CHECK(GetClientRect((HWND)b.window, &b_client));
    CHECK(a_client.right != b_client.right && a_client.bottom != b_client.bottom);
    CHECK(a_client.right > 0 && b_client.right > a_client.right);
    dxc_native_window_destroy(a.window);
    dxc_native_window_destroy(b.window);
    pump_all();
    dxc_native_window_release(a.window);
    dxc_native_window_release(b.window);
}

static void fr53_window_position_round_trips(void) {
    if (!real_windows_ok) { printf("skip: fr53_window_position_round_trips\n"); return; }
    struct dxc_native_window c;
    memset(&c, 0, sizeof c);
    if (!open_test_window(&c, "c")) return;
    int32_t x = 0, y = 0, width = 0, height = 0;
    dxc_native_window_select(c.window);
    const int32_t positions[][2] = {{0, 0}, {37, 91}, {250, 40}, {-30, 60}};
    for (int index = 0; index < 4; index++) {
        dxc_native_window_set_position(positions[index][0], positions[index][1]);
        CHECK(dxc_native_window_bounds(&x, &y, &width, &height) == 1);
        CHECK(x == positions[index][0] && y == positions[index][1]);
    }
    // The content size comes back as the client area of the frame, in points.
    dxc_native_window_set_content_size(410, 270);
    RECT client;
    CHECK(GetClientRect((HWND)c.window, &client));
    UINT dpi = GetDpiForWindow((HWND)c.window);
    CHECK(dxc_pixels_to_points(client.right - client.left, dpi) == 410);
    CHECK(dxc_pixels_to_points(client.bottom - client.top, dpi) >= 270);
    dxc_native_window_destroy(c.window);
    pump_all();
    dxc_native_window_release(c.window);
}

// The size a window keeps across a change of DPI, as arithmetic (win32_dpi.h): its size in
// points times the new scale, a half rounded up, remembered rather than re-derived from the
// pixels at each change, so changes back and forth come back to the same size.
static void fr82_dpi_size_arithmetic(void) {
    // 320x240 points at the DPIs of 100, 125, 150 and 200 percent.
    CHECK(dxc_dpi_length(320, 96, 192) == 640 && dxc_dpi_length(240, 96, 192) == 480);
    CHECK(dxc_dpi_length(320, 96, 120) == 400 && dxc_dpi_length(240, 96, 120) == 300);
    CHECK(dxc_dpi_length(320, 96, 144) == 480 && dxc_dpi_length(240, 96, 144) == 360);
    CHECK(dxc_dpi_length(640, 192, 120) == 400 && dxc_dpi_length(480, 192, 120) == 300);
    CHECK(dxc_dpi_length(400, 120, 192) == 640 && dxc_dpi_length(300, 120, 192) == 480);
    // The rounding of dxc_points_to_pixels and X11Scale.pixelsAtScale: a half goes up.
    CHECK(dxc_dpi_length(333, 96, 144) == 500);
    CHECK(dxc_dpi_length(333, 96, 120) == 416);
    for (int32_t points = 1; points < 2000; points += 37) {
        CHECK(dxc_dpi_length(points, 96, 120) == dxc_points_to_pixels(points, 120));
        CHECK(dxc_dpi_length(points, 96, 168) == dxc_points_to_pixels(points, 168));
    }
    // The same DPI, or none, leaves the length alone; nothing comes to less than a pixel.
    CHECK(dxc_dpi_length(417, 120, 120) == 417);
    CHECK(dxc_dpi_length(417, 0, 120) == 417);
    CHECK(dxc_dpi_length(1, 192, 96) == 1);

    // Re-deriving from the pixels drifts: 416 pixels at 120 DPI are 499 at 144, where the
    // 333 points they came from are 500.
    CHECK(dxc_dpi_length(dxc_dpi_length(333, 96, 120), 120, 144) == 499);
    struct dxc_dpi_size kept = {333, 201, 96};
    const uint32_t chain[] = {120, 144, 192, 120, 96, 144, 96};
    for (int index = 0; index < 7; index++) {
        int32_t width = 0, height = 0;
        dxc_dpi_size_client(kept, chain[index], 0, 0, &width, &height);
        CHECK(width == dxc_points_to_pixels(333, chain[index]));
        CHECK(height == dxc_points_to_pixels(201, chain[index]));
        // The WM_SIZE that applies it keeps the size in points.
        struct dxc_dpi_size noted = dxc_dpi_size_note(kept, width, height, chain[index]);
        CHECK(noted.width == 333 && noted.height == 201 && noted.dpi == 96);
        kept = noted;
    }
    // A size the user dragged to is kept in the pixels of the DPI it was dragged at.
    struct dxc_dpi_size dragged = dxc_dpi_size_note(kept, 641, 480, 192);
    CHECK(dragged.width == 641 && dragged.height == 480 && dragged.dpi == 192);
    int32_t width = 0, height = 0;
    dxc_dpi_size_client(dragged, 120, 0, 0, &width, &height);
    CHECK(width == 401 && height == 300);
    dxc_dpi_size_client(dragged, 192, 0, 0, &width, &height);
    CHECK(width == 641 && height == 480);
    // Never under the window's minimum, which is in points.
    struct dxc_dpi_size tiny = {100, 50, 96};
    dxc_dpi_size_client(tiny, 120, 200, 40, &width, &height);
    CHECK(width == 250 && height == 63);

    // Only a window that is neither maximised, minimised nor snapped is resized.
    CHECK(dxc_dpi_change_resizes(0, 0, 0) == 1);
    CHECK(dxc_dpi_change_resizes(1, 0, 0) == 0);
    CHECK(dxc_dpi_change_resizes(0, 1, 0) == 0);
    CHECK(dxc_dpi_change_resizes(0, 0, 1) == 0);
}

// The client area this window would get from a rectangle Windows suggests by scaling the
// outer rectangle linearly, against the frame AdjustWindowRectExForDpi gives the style, for
// the log: it shows what the window would be without the fix, at the frames of this machine.
static void fr82_note_linear_suggestion(int system_chrome) {
    const UINT dpis[] = {96, 120, 144, 192};
    for (int index = 0; index < 4; index++) {
        RECT frame = {0, 0, 0, 0};
        AdjustWindowRectExForDpi(&frame, WS_OVERLAPPEDWINDOW, FALSE, 0, dpis[index]);
        printf("note: fr82 frame at %u dpi: left %ld top %ld right %ld bottom %ld\n", dpis[index],
               (long)-frame.left, (long)-frame.top, (long)frame.right, (long)frame.bottom);
    }
    RECT at_192 = {0, 0, 640, 480};
    RECT at_120 = {0, 0, 0, 0};
    AdjustWindowRectExForDpi(&at_192, WS_OVERLAPPEDWINDOW, FALSE, 0, 192);
    AdjustWindowRectExForDpi(&at_120, WS_OVERLAPPEDWINDOW, FALSE, 0, 120);
    long outer_width = at_192.right - at_192.left;
    long outer_height = system_chrome ? at_192.bottom - at_192.top : at_192.bottom;
    long width = MulDiv(outer_width, 120, 192) - (at_120.right - at_120.left);
    long height = MulDiv(outer_height, 120, 192) - (system_chrome ? at_120.bottom - at_120.top : at_120.bottom);
    printf("note: fr82 %s chrome: 640x480 at 192 dpi in a linearly scaled rectangle at 120 dpi is %ldx%ld\n",
           system_chrome ? "system" : "custom", width, height);
}

// What Windows hands a window in WM_DPICHANGED: the outer rectangle scaled from the DPI it
// had to the new one, its top left kept. The window's DPI itself does not change here (it
// is the monitor's), so the frame Windows draws stays the one of this monitor and the
// window corrects its outer size by what it measures.
static void deliver_dpi_change(HWND hwnd, UINT from, UINT to) {
    RECT outer;
    CHECK(GetWindowRect(hwnd, &outer));
    RECT suggested = {outer.left, outer.top,
                      outer.left + MulDiv(outer.right - outer.left, (int)to, (int)from),
                      outer.top + MulDiv(outer.bottom - outer.top, (int)to, (int)from)};
    SendMessageW(hwnd, WM_DPICHANGED, MAKEWPARAM(to, to), (LPARAM)&suggested);
    pump_all();
}

static int client_is(HWND hwnd, int32_t width, int32_t height) {
    RECT client;
    if (!GetClientRect(hwnd, &client)) return 0;
    if (client.right - client.left == width && client.bottom - client.top == height) return 1;
    printf("note: client %ldx%ld, wanted %dx%d\n", (long)(client.right - client.left),
           (long)(client.bottom - client.top), (int)width, (int)height);
    return 0;
}

// A real window opened at 320x240 points, its DPI changed from 192 to 120, from 120 to 192,
// from 96 to 144 and back: its client area is 320x240 points at each new scale exactly, and
// coming back gives the first size with no drift. With the window's own caption and with the
// system's. And a window of 333x201 points, whose sizes at 120 and 144 DPI round.
static void fr82_dpi_change_keeps_the_size_in_points(void) {
    if (!real_windows_ok) { printf("skip: fr82_dpi_change_keeps_the_size_in_points\n"); return; }
    for (int system_chrome = 0; system_chrome <= 1; system_chrome++) {
        fr82_note_linear_suggestion(system_chrome);
        dxc_native_window_configure(1, 0, 0, system_chrome, 0);
        struct dxc_native_window w;
        memset(&w, 0, sizeof w);
        if (!open_test_window(&w, "dpi")) {
            printf("fail: fr82 the window could not be made\n");
            failures++;
            continue;
        }
        pump_all();
        HWND hwnd = (HWND)w.window;
        UINT dpi = GetDpiForWindow(hwnd);
        if (dpi == 0) dpi = 96;
        CHECK(client_is(hwnd, dxc_points_to_pixels(320, dpi), dxc_points_to_pixels(240, dpi)));
        const UINT steps[] = {192, 120, 192, 96, 144, 96, 192};
        UINT from = dpi;
        for (int index = 0; index < 7; index++) {
            deliver_dpi_change(hwnd, from, steps[index]);
            CHECK(client_is(hwnd, dxc_points_to_pixels(320, steps[index]), dxc_points_to_pixels(240, steps[index])));
            from = steps[index];
        }
        CHECK(client_is(hwnd, 640, 480));
        dxc_native_window_destroy(w.window);
        pump_all();
        dxc_native_window_release(w.window);
    }
    dxc_native_window_configure(1, 0, 0, 0, 0);

    struct dxc_native_window odd;
    memset(&odd, 0, sizeof odd);
    if (!open_test_window(&odd, "dpi odd")) {
        printf("fail: fr82 the window could not be made\n");
        failures++;
        return;
    }
    pump_all();
    HWND hwnd = (HWND)odd.window;
    UINT dpi = GetDpiForWindow(hwnd);
    if (dpi == 0) dpi = 96;
    dxc_native_window_select(odd.window);
    dxc_native_window_set_content_size(333, 201);
    pump_all();
    CHECK(client_is(hwnd, dxc_points_to_pixels(333, dpi), dxc_points_to_pixels(201, dpi)));
    const UINT steps[] = {120, 144, 120, 96, 144};
    UINT from = dpi;
    for (int index = 0; index < 5; index++) {
        deliver_dpi_change(hwnd, from, steps[index]);
        CHECK(client_is(hwnd, dxc_points_to_pixels(333, steps[index]), dxc_points_to_pixels(201, steps[index])));
        from = steps[index];
    }
    // 500x302, where restating 416x251 pixels at 120 DPI would have given 499x301.
    CHECK(client_is(hwnd, 500, 302));
    dxc_native_window_destroy(odd.window);
    pump_all();
    dxc_native_window_release(odd.window);
}

// A maximised window keeps filling its place when the DPI changes, and stays maximised.
// Restored afterwards, it gets its size in points at the new scale.
static void fr82_maximised_window_stays_maximised_across_a_dpi_change(void) {
    if (!real_windows_ok) { printf("skip: fr82_maximised_window_stays_maximised_across_a_dpi_change\n"); return; }
    struct dxc_native_window w;
    memset(&w, 0, sizeof w);
    if (!open_test_window(&w, "dpi maximised")) {
        printf("fail: fr82 the window could not be made\n");
        failures++;
        return;
    }
    pump_all();
    HWND hwnd = (HWND)w.window;
    ShowWindow(hwnd, SW_MAXIMIZE);
    pump_all();
    if (!IsZoomed(hwnd)) {
        printf("skip: fr82_maximised_window_stays_maximised_across_a_dpi_change (the window could not be maximised here)\n");
    } else {
        RECT before;
        CHECK(GetWindowRect(hwnd, &before));
        // For a maximised window Windows suggests the place it fills.
        RECT suggested = before;
        SendMessageW(hwnd, WM_DPICHANGED, MAKEWPARAM(144, 144), (LPARAM)&suggested);
        pump_all();
        CHECK(IsZoomed(hwnd));
        RECT after;
        CHECK(GetWindowRect(hwnd, &after));
        CHECK(EqualRect(&before, &after));
        ShowWindow(hwnd, SW_RESTORE);
        pump_all();
        CHECK(!IsZoomed(hwnd));
        CHECK(client_is(hwnd, 480, 360));
    }
    dxc_native_window_destroy(w.window);
    pump_all();
    dxc_native_window_release(w.window);
}

// A press is dated by when the system posted it (GetMessageTime, read unsigned), and the
// double-click interval is the one set in the mouse settings.
static void pointer_events_carry_the_message_time(void) {
    CHECK(dxc_native_double_click_millis() == (int64_t)GetDoubleClickTime());
    if (!real_windows_ok) { printf("skip: pointer_events_carry_the_message_time\n"); return; }
    struct dxc_native_window d;
    memset(&d, 0, sizeof d);
    if (!open_test_window(&d, "d")) return;
    dxc_native_window_select(d.window);
    struct dxc_event event;
    pump_all();
    while (dxc_native_poll_event(&event)) {}
    DWORD before = GetTickCount();
    PostMessageW((HWND)d.window, WM_LBUTTONDOWN, MK_LBUTTON, MAKELPARAM(10, 10));
    PostMessageW((HWND)d.window, WM_LBUTTONUP, 0, MAKELPARAM(10, 10));
    pump_all();
    int64_t pressed = 0;
    while (dxc_native_poll_event(&event)) {
        if (event.kind == DXC_EVENT_POINTER_DOWN) pressed = event.time_millis;
    }
    CHECK(pressed != 0);
    // Within ten seconds of the tick count when it was posted, on the same unsigned clock.
    CHECK((uint32_t)((uint32_t)pressed - (uint32_t)before) < 10000u ||
          (uint32_t)((uint32_t)before - (uint32_t)pressed) < 10000u);
    dxc_native_window_destroy(d.window);
    pump_all();
    dxc_native_window_release(d.window);
}

// A real wheel message reaches the event queue with the sign WindowEvent.SCROLL documents:
// a notch away from the reader (WM_MOUSEWHEEL, positive delta) asks for what is above, a
// negative y, and a tilt to the right (WM_MOUSEHWHEEL, positive) for what is to the right, a
// positive x. Both in lines, the notches times the lines a notch moves in the mouse settings.
// The lines of standard error written while [body] ran, into [into] (at most [room] bytes).
static void capture_stderr(void (*body)(void *), void *argument, char *into, int room) {
    const char *path = "win32_shared_test_stderr.txt";
    fflush(stderr);
    int saved = _dup(_fileno(stderr));
    // Binary, so the CRT writes each line's "\n" as it is and not as "\r\n" (the file is read
    // back with "rb" and matched against the window's exact lines).
    int file = _open(path, _O_CREAT | _O_TRUNC | _O_WRONLY | _O_BINARY, _S_IREAD | _S_IWRITE);
    _dup2(file, _fileno(stderr));
    body(argument);
    fflush(stderr);
    _dup2(saved, _fileno(stderr));
    _close(saved);
    _close(file);
    into[0] = 0;
    FILE *read = fopen(path, "rb");
    if (read != NULL) {
        size_t length = fread(into, 1, (size_t)room - 1, read);
        into[length] = 0;
        fclose(read);
    }
    remove(path);
}

static int count_of(const char *text, const char *part) {
    int count = 0;
    for (const char *at = strstr(text, part); at != NULL; at = strstr(at + 1, part)) count++;
    return count;
}

// Two windows: the first with DirectManipulation made to fail at CreateViewport, through the
// test-only seam, the second as the system gives it; each pumped, resized and scrolled.
static void dm_failure_windows(void *argument) {
    int *scrolled = (int *)argument;
    struct dxc_native_window failed, fine;
    memset(&failed, 0, sizeof failed);
    memset(&fine, 0, sizeof fine);
    dxc_dm_fail_next_for_test("CreateViewport", (long)0x80004005L);
    if (!open_test_window(&failed, "dm failed")) return;
    if (!open_test_window(&fine, "dm fine")) { dxc_native_window_destroy(failed.window); return; }
    dxc_native_window_select(failed.window);
    pump_all();
    SetWindowPos((HWND)failed.window, NULL, 0, 0, 400, 300, SWP_NOMOVE | SWP_NOZORDER);
    pump_all();
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
    POINT at = {20, 20};
    ClientToScreen((HWND)failed.window, &at);
    SendMessageW((HWND)failed.window, WM_MOUSEWHEEL, MAKEWPARAM(0, WHEEL_DELTA / 4), MAKELPARAM(at.x, at.y));
    pump_all();
    while (dxc_native_poll_event(&event)) {
        if (event.kind == DXC_EVENT_SCROLL) (*scrolled)++;
    }
    dxc_native_window_destroy(failed.window);
    dxc_native_window_destroy(fine.window);
    pump_all();
}

// #401 follow-up: DirectManipulation exists on every supported Windows, so a failure to set it
// up is an error. The window logs it once, with the call and its HRESULT, and the touchpad
// stays SCROLL; a window where it did not fail logs nothing.
static void direct_manipulation_failure_is_logged_once_per_window(void) {
    if (!real_windows_ok) { printf("skip: direct_manipulation_failure_is_logged_once_per_window\n"); return; }
    static char log[16384];
    int scrolled = 0;
    capture_stderr(dm_failure_windows, &scrolled, log, (int)sizeof log);
    CHECK(count_of(log, "DirectManipulation") == 1);
    CHECK(count_of(log,
        "compose-rust: error: DirectManipulation CreateViewport failed hr=0x80004005; trackpad stays SCROLL\n") == 1);
    CHECK(scrolled == 1);
    if (count_of(log, "compose-rust: error: DirectManipulation CreateViewport failed hr=0x80004005; "
                      "trackpad stays SCROLL\n") != 1) {
        printf("stderr was:\n%s\n", log);
    }
}

static void wheel_messages_reach_the_scene_with_the_documented_sign(void) {
    if (!real_windows_ok) { printf("skip: wheel_messages_reach_the_scene_with_the_documented_sign\n"); return; }
    UINT lines = 3;
    if (!SystemParametersInfoW(SPI_GETWHEELSCROLLLINES, 0, &lines, 0) || lines == 0 || lines == WHEEL_PAGESCROLL) {
        lines = 3;
    }
    struct dxc_native_window w;
    memset(&w, 0, sizeof w);
    if (!open_test_window(&w, "wheel")) return;
    dxc_native_window_select(w.window);
    struct dxc_event event;
    pump_all();
    while (dxc_native_poll_event(&event)) {}
    POINT at = {20, 20};
    ClientToScreen((HWND)w.window, &at);
    LPARAM where = MAKELPARAM(at.x, at.y);
    float seen[4][2];
    int count = 0;
    SendMessageW((HWND)w.window, WM_MOUSEWHEEL, MAKEWPARAM(0, WHEEL_DELTA), where);
    SendMessageW((HWND)w.window, WM_MOUSEWHEEL, MAKEWPARAM(0, (WORD)(-WHEEL_DELTA)), where);
    SendMessageW((HWND)w.window, WM_MOUSEHWHEEL, MAKEWPARAM(0, WHEEL_DELTA), where);
    // A precision touchpad's quarter notch.
    SendMessageW((HWND)w.window, WM_MOUSEWHEEL, MAKEWPARAM(0, WHEEL_DELTA / 4), where);
    pump_all();
    while (dxc_native_poll_event(&event)) {
        if (event.kind == DXC_EVENT_SCROLL && count < 4) {
            seen[count][0] = event.x;
            seen[count][1] = event.y;
            count++;
        }
    }
    float l = (float)lines;
    CHECK(count == 4);
    if (count == 4) {
        CHECK(seen[0][0] == 0.0f && seen[0][1] == -l);
        CHECK(seen[1][0] == 0.0f && seen[1][1] == l);
        CHECK(seen[2][0] == l && seen[2][1] == 0.0f);
        CHECK(seen[3][0] == 0.0f && seen[3][1] == -l / 4.0f);
    }
    dxc_native_window_destroy(w.window);
    pump_all();
    dxc_native_window_release(w.window);
}

// A close the system asks for reaches the window it was asked of, and no other.
static void fr53_close_request_reaches_only_its_window(void) {
    if (!real_windows_ok) { printf("skip: fr53_close_request_reaches_only_its_window\n"); return; }
    struct dxc_native_window a, b;
    memset(&a, 0, sizeof a);
    memset(&b, 0, sizeof b);
    if (!open_test_window(&a, "a2") || !open_test_window(&b, "b2")) return;
    dxc_native_window_select(a.window);
    dxc_native_window_set_close_deferred(1);
    dxc_native_window_select(b.window);
    dxc_native_window_set_close_deferred(1);
    PostMessageW((HWND)b.window, WM_CLOSE, 0, 0);
    pump_all();
    dxc_native_window_select(a.window);
    CHECK(dxc_native_take_close_request() == 0);
    dxc_native_window_select(b.window);
    CHECK(dxc_native_take_close_request() == 1);
    CHECK(dxc_native_take_close_request() == 0);
    // Asked, not closed: the window stays until the application closes it.
    CHECK(IsWindow((HWND)b.window));
    CHECK(IsWindow((HWND)a.window));
    dxc_native_window_destroy(a.window);
    dxc_native_window_destroy(b.window);
    pump_all();
    dxc_native_window_release(a.window);
    dxc_native_window_release(b.window);
}

// Destroying a window ends that window. Another stays, and the process is not asked to quit.
static void fr53_destroying_one_window_does_not_quit(void) {
    if (!real_windows_ok) { printf("skip: fr53_destroying_one_window_does_not_quit\n"); return; }
    struct dxc_native_window a, b;
    memset(&a, 0, sizeof a);
    memset(&b, 0, sizeof b);
    if (!open_test_window(&a, "a3") || !open_test_window(&b, "b3")) return;
    int32_t before = dxc_native_window_count();
    dxc_native_window_destroy(b.window);
    pump_all();
    CHECK(dxc_native_window_count() == before - 1);
    int32_t code = 0;
    CHECK(dxc_native_quit_posted(&code) == 0);
    CHECK(IsWindow((HWND)a.window));
    CHECK(!IsWindow((HWND)b.window));
    dxc_native_window_select(a.window);
    CHECK(dxc_native_window_closed() == 0);
    // Not closing is not the same as the application never quitting: it can ask, and hears.
    dxc_native_post_quit(7);
    pump_all();
    CHECK(dxc_native_quit_posted(&code) == 1 && code == 7);
    dxc_native_window_release(b.window);
}

// Activation is what the system said, once per change, per window.
static void fr53_activate_reports_focus(void) {
    if (!real_windows_ok) { printf("skip: fr53_activate_reports_focus\n"); return; }
    struct dxc_native_window a, b;
    memset(&a, 0, sizeof a);
    memset(&b, 0, sizeof b);
    if (!open_test_window(&a, "a4") || !open_test_window(&b, "b4")) return;
    int32_t active = -1;
    // Drain whatever opening the two said.
    dxc_native_window_select(a.window);
    dxc_native_take_activation(&active);
    dxc_native_window_select(b.window);
    dxc_native_take_activation(&active);
    SendMessageW((HWND)a.window, WM_ACTIVATE, WA_INACTIVE, 0);
    dxc_native_window_select(a.window);
    CHECK(dxc_native_take_activation(&active) == 1 && active == 0);
    CHECK(dxc_native_window_is_active() == 0);
    CHECK(dxc_native_take_activation(&active) == 0);
    dxc_native_window_select(b.window);
    CHECK(dxc_native_take_activation(&active) == 0);
    SendMessageW((HWND)a.window, WM_ACTIVATE, WA_ACTIVE, 0);
    dxc_native_window_select(a.window);
    CHECK(dxc_native_take_activation(&active) == 1 && active == 1);
    CHECK(dxc_native_window_is_active() == 1);
    dxc_native_window_destroy(a.window);
    dxc_native_window_destroy(b.window);
    pump_all();
    dxc_native_window_release(a.window);
    dxc_native_window_release(b.window);
}

// The type list a dialog is given: one line per filter, a label, a tab and the extensions.
static void fr72_filter_lines_become_dialog_patterns(void) {
    const char *filters = "Images\tpng,jpg\n\nAll files\nDocuments\t\nOdd\t,a,,b,";
    const char *label, *extensions, *first;
    size_t label_length, extensions_length;
    char pattern[64];
    CHECK(dxc_file_filter_count(filters) == 4);
    CHECK(dxc_file_filter_count("") == 0);
    CHECK(dxc_file_filter_count(NULL) == 0);
    CHECK(dxc_file_filter_at(filters, 0, &label, &label_length, &extensions, &extensions_length) == 1);
    CHECK(label_length == 6 && memcmp(label, "Images", 6) == 0);
    CHECK(dxc_file_filter_pattern(extensions, extensions_length, NULL, 0) == 11);
    CHECK(dxc_file_filter_pattern(extensions, extensions_length, pattern, sizeof pattern) == 11);
    CHECK(strcmp(pattern, "*.png;*.jpg") == 0);
    // A buffer too small is filled and ended, and the whole length is still reported.
    CHECK(dxc_file_filter_pattern(extensions, extensions_length, pattern, 5) == 11);
    CHECK(strcmp(pattern, "*.pn") == 0);
    CHECK(dxc_file_filter_first_extension(extensions, extensions_length, &first) == 3);
    CHECK(memcmp(first, "png", 3) == 0);
    // No tab, and a tab with nothing after it, are both every file.
    CHECK(dxc_file_filter_at(filters, 1, &label, &label_length, &extensions, &extensions_length) == 1);
    CHECK(label_length == 9 && extensions_length == 0);
    CHECK(dxc_file_filter_pattern(extensions, extensions_length, pattern, sizeof pattern) == 3);
    CHECK(strcmp(pattern, "*.*") == 0);
    CHECK(dxc_file_filter_first_extension(extensions, extensions_length, &first) == 0);
    CHECK(dxc_file_filter_at(filters, 2, &label, &label_length, &extensions, &extensions_length) == 1);
    CHECK(label_length == 9 && extensions_length == 0);
    // Empty entries are skipped.
    CHECK(dxc_file_filter_at(filters, 3, &label, &label_length, &extensions, &extensions_length) == 1);
    CHECK(dxc_file_filter_pattern(extensions, extensions_length, pattern, sizeof pattern) == 7);
    CHECK(strcmp(pattern, "*.a;*.b") == 0);
    CHECK(dxc_file_filter_first_extension(extensions, extensions_length, &first) == 1 && *first == 'a');
    CHECK(dxc_file_filter_at(filters, 4, &label, &label_length, &extensions, &extensions_length) == 0);
}

// What cannot be a dialog starts nothing and leaves no answer behind.
static void fr72_a_dialog_that_cannot_start_answers_nothing(void) {
    int64_t request = 0;
    int32_t status = 0, filter = 0, count = 0, bytes = 0;
    CHECK(dxc_native_file_dialog_show(NULL, 1, DXC_FILE_DIALOG_OPEN_FILE, "", "", "", "", 0) != 0);
    CHECK(dxc_native_file_dialog_show((void *)(intptr_t)0x7ffffff0, 2, DXC_FILE_DIALOG_OPEN_FILE, "", "", "", "", 0) != 0);
    CHECK(dxc_native_file_dialog_next(&request, &status, &filter, &count, &bytes) == 0);
    CHECK(dxc_native_file_dialog_take(1, NULL, 0) == -1);
    // Nothing is open under this number, so this is a call that does nothing.
    dxc_native_file_dialog_cancel(1);
}

// Pumps this thread until the oldest answer is there, for at most [millis].
static int wait_for_dialog_answer(int64_t *request, int32_t *status, int32_t *filter, int32_t *count,
                                  int32_t *bytes, DWORD millis) {
    DWORD start = GetTickCount();
    while (GetTickCount() - start < millis) {
        if (dxc_native_file_dialog_next(request, status, filter, count, bytes)) return 1;
        dxc_native_pump(0.02);
    }
    return 0;
}

// A dialog on a real window: the window's thread is not held while the dialog is open, a
// second dialog under the same number is refused, and a dialog told to close answers once,
// as cancelled. A runner that cannot show a dialog answers unavailable, also once.
static void fr72_an_open_dialog_does_not_hold_the_loop_and_answers_once(void) {
    if (!real_windows_ok) { printf("skip: fr72_an_open_dialog_does_not_hold_the_loop_and_answers_once\n"); return; }
    struct dxc_native_window a;
    memset(&a, 0, sizeof a);
    if (!open_test_window(&a, "dialog")) return;
    int64_t request = 0;
    int32_t status = 0, filter = 0, count = 0, bytes = 0;
    DWORD before = GetTickCount();
    CHECK(dxc_native_file_dialog_show(a.window, 41, DXC_FILE_DIALOG_OPEN_FILES, "Pick", "", "",
                                      "Text\ttxt,md\nAll files", 0) == 0);
    // Show came back without waiting for the reader.
    CHECK(GetTickCount() - before < 2000);
    CHECK(dxc_native_file_dialog_show(a.window, 41, DXC_FILE_DIALOG_SAVE, "", "", "", "", 0) != 0);
    CHECK(dxc_native_file_dialog_show(a.window, 43, 0, "", "", "", "", 0) != 0);
    CHECK(dxc_native_file_dialog_show(a.window, 43, 6, "", "", "", "", 0) != 0);
    CHECK(dxc_native_file_dialog_show(a.window, 43, DXC_FILE_DIALOG_SAVE, "\xff", "", "", "", 0) != 0);
    // The loop turns while the dialog is opening and open.
    for (int turn = 0; turn < 25; turn++) dxc_native_pump(0.02);
    dxc_native_file_dialog_cancel(41);
    CHECK(wait_for_dialog_answer(&request, &status, &filter, &count, &bytes, 20000) == 1);
    CHECK(request == 41);
    CHECK(status == DXC_FILE_DIALOG_CANCELLED || status == DXC_FILE_DIALOG_UNAVAILABLE);
    CHECK(count == 0 && bytes == 0 && filter == -1);
    printf("fr72 dialog answered %s\n", status == DXC_FILE_DIALOG_CANCELLED ? "cancelled" : "unavailable");
    CHECK(dxc_native_file_dialog_take(41, NULL, 0) == 0);
    // Taken once: there is no second answer.
    CHECK(dxc_native_file_dialog_take(41, NULL, 0) == -1);
    for (int turn = 0; turn < 10; turn++) dxc_native_pump(0.02);
    CHECK(dxc_native_file_dialog_next(&request, &status, &filter, &count, &bytes) == 0);
    // The owner takes input again once its dialog is gone.
    CHECK(IsWindowEnabled((HWND)a.window));

    // A dialog whose owner is destroyed closes by itself and still answers, once.
    CHECK(dxc_native_file_dialog_show(a.window, 42, DXC_FILE_DIALOG_OPEN_FOLDER, "", "", "", "", 0) == 0);
    for (int turn = 0; turn < 25; turn++) dxc_native_pump(0.02);
    dxc_native_window_destroy(a.window);
    CHECK(wait_for_dialog_answer(&request, &status, &filter, &count, &bytes, 20000) == 1);
    CHECK(request == 42);
    CHECK(status == DXC_FILE_DIALOG_CANCELLED || status == DXC_FILE_DIALOG_UNAVAILABLE);
    CHECK(dxc_native_file_dialog_take(42, NULL, 0) == 0);
    pump_all();
    dxc_native_window_release(a.window);
}

// ---- a dialog played through, with this thread as the reader ---------------------------------
//
// The runner has a desktop, so the dialog is real. What a reader would do with the keyboard
// is done here with messages to the dialog's own controls: the name goes into its name field
// and its default button is pressed. This thread goes on pumping throughout, which is the
// point: the dialog is on a thread of its own.

static HWND dialog_owner;

static BOOL CALLBACK find_owned_dialog(HWND window, LPARAM out) {
    WCHAR name[64];
    if (IsWindowVisible(window) && GetWindow(window, GW_OWNER) == dialog_owner &&
        GetClassNameW(window, name, 64) > 0 && wcscmp(name, L"#32770") == 0) {
        *(HWND *)out = window;
        return FALSE;
    }
    return TRUE;
}

static BOOL CALLBACK find_name_field(HWND window, LPARAM out) {
    WCHAR name[64];
    if (IsWindowVisible(window) && GetClassNameW(window, name, 64) > 0 && wcscmp(name, L"Edit") == 0) {
        *(HWND *)out = window;
        return FALSE;
    }
    return TRUE;
}

static HWND owned_dialog(HWND owner) {
    HWND dialog = NULL;
    dialog_owner = owner;
    EnumWindows(find_owned_dialog, (LPARAM)&dialog);
    return dialog;
}

struct played_dialog {
    int answered;
    int64_t request;
    int32_t status, filter, count, bytes;
    char paths[4096];
    // The loop of this thread while the dialog was open.
    int turns;
    DWORD longest_turn;
    // 1 once a second window (the system's own question) stood over the dialog.
    int asked;
};

// Pumps until the dialog of [request] answers. Once the dialog is up and has settled, types
// [text] into its name field and presses its default button, again every second until it
// answers ([type_once] types only before the first press). With [stop_when_asked], a question over the dialog (replace this file?) ends the
// play instead, by cancelling the dialog.
static void play_dialog_typing(HWND owner, int64_t request, const WCHAR *text, int stop_when_asked,
                               int type_once, struct played_dialog *played) {
    memset(played, 0, sizeof *played);
    DWORD start = GetTickCount(), last_turn = start, seen_at = 0, pressed_at = 0;
    int cancelled = 0;
    while (GetTickCount() - start < 30000) {
        dxc_native_pump(0.01);
        DWORD now = GetTickCount();
        if (now - last_turn > played->longest_turn) played->longest_turn = now - last_turn;
        last_turn = now;
        played->turns++;
        if (dxc_native_file_dialog_next(&played->request, &played->status, &played->filter,
                                        &played->count, &played->bytes)) {
            if (played->bytes < (int32_t)sizeof played->paths) {
                dxc_native_file_dialog_take(request, played->paths, (int32_t)sizeof played->paths - 1);
                played->answered = 1;
            }
            return;
        }
        HWND dialog = owned_dialog(owner);
        if (dialog == NULL || cancelled) continue;
        if (seen_at == 0) seen_at = now;
        HWND question = GetWindow(dialog, GW_ENABLEDPOPUP);
        if (question != NULL && question != dialog && !IsWindowEnabled(dialog)) {
            played->asked = 1;
            if (stop_when_asked) {
                dxc_native_file_dialog_cancel(request);
                cancelled = 1;
            }
            continue;
        }
        // A moment for the dialog to fill itself in, then once a second.
        if (now - seen_at < 1500 || (pressed_at != 0 && now - pressed_at < 1000)) continue;
        HWND field = NULL;
        EnumChildWindows(dialog, find_name_field, (LPARAM)&field);
        if (field == NULL) continue;
        DWORD_PTR ignored = 0;
        // A folder picker opens the folder named on the first press and chooses the folder it
        // is in on the next, so there the name is typed once. No text is the name the dialog
        // came up with, accepted as it stands.
        if (text != NULL && (pressed_at == 0 || !type_once)) {
            SendMessageTimeoutW(field, WM_SETTEXT, 0, (LPARAM)text, SMTO_ABORTIFHUNG, 2000, &ignored);
        }
        PostMessageW(dialog, WM_COMMAND, MAKEWPARAM(IDOK, BN_CLICKED), (LPARAM)GetDlgItem(dialog, IDOK));
        pressed_at = now;
    }
    // Nobody answered: close it so the checks that follow start clean.
    dxc_native_file_dialog_cancel(request);
    DWORD wait = GetTickCount();
    while (GetTickCount() - wait < 10000) {
        dxc_native_pump(0.01);
        if (dxc_native_file_dialog_next(&played->request, &played->status, &played->filter,
                                        &played->count, &played->bytes)) {
            dxc_native_file_dialog_take(played->request, played->paths, (int32_t)sizeof played->paths - 1);
            break;
        }
    }
    played->answered = 0;
}

static void play_dialog(HWND owner, int64_t request, const WCHAR *text, int stop_when_asked,
                        struct played_dialog *played) {
    play_dialog_typing(owner, request, text, stop_when_asked, 0, played);
}

static void utf8_of(const WCHAR *wide, char *out, int capacity) {
    if (WideCharToMultiByte(CP_UTF8, 0, wide, -1, out, capacity, NULL, NULL) == 0) out[0] = '\0';
}

static void make_file(const WCHAR *directory, const WCHAR *name) {
    WCHAR path[MAX_PATH];
    swprintf(path, MAX_PATH, L"%ls\\%ls", directory, name);
    HANDLE file = CreateFileW(path, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
    if (file != INVALID_HANDLE_VALUE) CloseHandle(file);
}

// The whole path of a dialog, for each kind: what the reader chose reaches the asking thread
// whole and in UTF-8, the loop of that thread never stops while the dialog is open, a save
// takes its extension from the selected type and asks before replacing a file.
static void fr72_dialogs_answer_what_the_reader_chose(void) {
    if (!real_windows_ok) { printf("skip: fr72_dialogs_answer_what_the_reader_chose\n"); return; }
    WCHAR temp[MAX_PATH], directory[MAX_PATH], sub[MAX_PATH];
    GetTempPathW(MAX_PATH, temp);
    // The long form: the dialog answers with it, whatever form it was given.
    WCHAR long_temp[MAX_PATH];
    if (GetLongPathNameW(temp, long_temp, MAX_PATH) == 0) wcscpy(long_temp, temp);
    swprintf(directory, MAX_PATH, L"%lsdxc-dialog-%lu", long_temp, GetCurrentProcessId());
    CreateDirectoryW(directory, NULL);
    swprintf(sub, MAX_PATH, L"%ls\\sub one", directory);
    CreateDirectoryW(sub, NULL);
    make_file(directory, L"alpha.txt");
    make_file(directory, L"\xd55c\xae00 \xd30c\xc77c.txt");
    char directory_utf8[1024], expected[2048];
    utf8_of(directory, directory_utf8, sizeof directory_utf8);

    struct dxc_native_window a;
    memset(&a, 0, sizeof a);
    if (!open_test_window(&a, "dialogs")) return;
    const char *filters = "Text\ttxt,md\nAll files";
    struct played_dialog played;

    // One file.
    CHECK(dxc_native_file_dialog_show(a.window, 51, DXC_FILE_DIALOG_OPEN_FILE, "One file", directory_utf8, "",
                                      filters, 0) == 0);
    play_dialog((HWND)a.window, 51, L"alpha.txt", 0, &played);
    if (played.status == DXC_FILE_DIALOG_UNAVAILABLE) {
        // A runner with no shell to show the dialog. Said, so the log shows what was not checked.
        printf("skip: fr72_dialogs_answer_what_the_reader_chose (the dialog is unavailable here)\n");
        dxc_native_window_destroy(a.window);
        pump_all();
        dxc_native_window_release(a.window);
        return;
    }
    CHECK(played.answered == 1 && played.request == 51);
    CHECK(played.status == DXC_FILE_DIALOG_CHOSEN && played.count == 1 && played.filter == 0);
    snprintf(expected, sizeof expected, "%s\\alpha.txt", directory_utf8);
    CHECK(played.bytes == (int32_t)strlen(expected) && _stricmp(played.paths, expected) == 0);
    // The dialog was open for more than a second and this thread kept turning all the while.
    CHECK(played.turns > 20);
    CHECK(played.longest_turn < 1000);
    printf("fr72 open file: %d loop turns while the dialog was open, longest %lu ms, answer %s\n",
           played.turns, played.longest_turn, played.paths);
    CHECK(IsWindowEnabled((HWND)a.window));

    // Several files, one of them with a name outside ASCII: both whole, a NUL between.
    CHECK(dxc_native_file_dialog_show(a.window, 52, DXC_FILE_DIALOG_OPEN_FILES, "", directory_utf8, "",
                                      "All files", 0) == 0);
    play_dialog((HWND)a.window, 52, L"\"alpha.txt\" \"\xd55c\xae00 \xd30c\xc77c.txt\"", 0, &played);
    CHECK(played.answered == 1 && played.status == DXC_FILE_DIALOG_CHOSEN && played.count == 2);
    {
        char korean[1024], second_expected[2048];
        utf8_of(L"\xd55c\xae00 \xd30c\xc77c.txt", korean, sizeof korean);
        snprintf(second_expected, sizeof second_expected, "%s\\%s", directory_utf8, korean);
        const char *first = played.paths;
        const char *second = first + strlen(first) + 1;
        CHECK(played.bytes == (int32_t)(strlen(first) + 1 + strlen(second)));
        // The dialog chooses the order; both are there.
        CHECK((_stricmp(first, expected) == 0 && strcmp(second, second_expected) == 0) ||
              (_stricmp(second, expected) == 0 && strcmp(first, second_expected) == 0));
    }

    // A folder. The picker opens the folder named on the first press and chooses it on the next.
    CHECK(dxc_native_file_dialog_show(a.window, 53, DXC_FILE_DIALOG_OPEN_FOLDER, "", directory_utf8, "",
                                      filters, 0) == 0);
    play_dialog_typing((HWND)a.window, 53, sub, 0, 1, &played);
    snprintf(expected, sizeof expected, "%s\\sub one", directory_utf8);
    printf("fr72 folder: answered=%d status=%d count=%d filter=%d paths=%s\n", played.answered, played.status,
           played.count, played.filter, played.paths);
    CHECK(played.answered == 1 && played.status == DXC_FILE_DIALOG_CHOSEN && played.count == 1);
    // A folder picker has no type list.
    CHECK(played.filter == -1);
    CHECK(_stricmp(played.paths, expected) == 0);

    // A save: the suggested name is in the name field, and accepted as it stands, without an
    // extension, it takes the selected type's first one.
    CHECK(dxc_native_file_dialog_show(a.window, 54, DXC_FILE_DIALOG_SAVE, "", directory_utf8, "report",
                                      "All files\nMarkdown\tmd,markdown", 1) == 0);
    play_dialog_typing((HWND)a.window, 54, NULL, 0, 0, &played);
    snprintf(expected, sizeof expected, "%s\\report.md", directory_utf8);
    printf("fr72 save: answered=%d status=%d count=%d filter=%d paths=%s\n", played.answered, played.status,
           played.count, played.filter, played.paths);
    CHECK(played.answered == 1 && played.status == DXC_FILE_DIALOG_CHOSEN && played.count == 1);
    CHECK(played.filter == 1);
    CHECK(_stricmp(played.paths, expected) == 0);
    // Only the path is answered: nothing was written.
    {
        WCHAR made[MAX_PATH];
        swprintf(made, MAX_PATH, L"%ls\\report.md", directory);
        CHECK(GetFileAttributesW(made) == INVALID_FILE_ATTRIBUTES);
    }

    // A save over a file that is there: the system asks first, and no answer comes until the
    // reader has said yes. Here nobody says yes; the dialog is told to close while the
    // question is up, and it closes, answers cancelled and gives the window back its input.
    _putenv("DXC_FILE_DIALOG_TRACE=1");
    CHECK(dxc_native_file_dialog_show(a.window, 55, DXC_FILE_DIALOG_SAVE, "", directory_utf8, "", filters, 0) == 0);
    play_dialog((HWND)a.window, 55, L"alpha.txt", 1, &played);
    printf("fr72 save over a file: asked=%d answered=%d status=%d count=%d owner_enabled=%d\n", played.asked,
           played.answered, played.status, played.count, IsWindowEnabled((HWND)a.window));
    CHECK(played.asked == 1);
    CHECK(played.answered == 1 && played.status == DXC_FILE_DIALOG_CANCELLED && played.count == 0);
    CHECK(IsWindowEnabled((HWND)a.window));
    CHECK(owned_dialog((HWND)a.window) == NULL);
    fflush(stdout);

    // Whatever is still open goes with its owner, and its answer is taken.
    dxc_native_window_destroy(a.window);
    {
        int64_t request = 0;
        int32_t status = 0, filter = 0, count = 0, bytes = 0;
        DWORD wait = GetTickCount();
        while (GetTickCount() - wait < 3000) {
            dxc_native_pump(0.01);
            if (dxc_native_file_dialog_next(&request, &status, &filter, &count, &bytes)) {
                dxc_native_file_dialog_take(request, played.paths, (int32_t)sizeof played.paths - 1);
            }
        }
    }
    pump_all();
    dxc_native_window_release(a.window);
}

// native view checks begin
// Where a native view slot's container and view go, what of it shows and what its holes cut
// (win32_native_views.h, compose-rust FR-81): the rules of common's NativeViewRegion.
static int nv_rect_is(struct dxc_nv_rect r, int32_t x, int32_t y, int32_t width, int32_t height) {
    return r.x == x && r.y == y && r.width == width && r.height == height;
}

static void fr81_native_view_placement_arithmetic(void) {
    struct dxc_nv_rect frame = dxc_nv_rect_of(100, 100, 200, 200);
    struct dxc_nv_rect clip = dxc_nv_rect_of(0, 150, 1000, 1000);
    // Cut by the clip above: the container is the lower part, the view keeps its whole frame
    // and starts 50 pixels above the container, so its lower part is what shows.
    struct dxc_nv_rect bounds = dxc_nv_bounds(frame, 1, clip);
    CHECK(nv_rect_is(bounds, 100, 150, 200, 150));
    CHECK(nv_rect_is(dxc_nv_view_in_container(frame, bounds), 0, -50, 200, 200));
    // No clip: the frame, and the view fills the container.
    CHECK(nv_rect_is(dxc_nv_bounds(frame, 0, clip), 100, 100, 200, 200));
    CHECK(nv_rect_is(dxc_nv_view_in_container(frame, frame), 0, 0, 200, 200));
    // A clip on the right and bottom leaves the view where it was in the container.
    struct dxc_nv_rect right = dxc_nv_bounds(frame, 1, dxc_nv_rect_of(0, 0, 250, 260));
    CHECK(nv_rect_is(right, 100, 100, 150, 160));
    CHECK(nv_rect_is(dxc_nv_view_in_container(frame, right), 0, 0, 200, 200));
    // Scrolled all the way out of its clip: nothing shows, and a hidden slot never shows.
    struct dxc_nv_rect gone = dxc_nv_bounds(frame, 1, dxc_nv_rect_of(0, 400, 1000, 100));
    CHECK(dxc_nv_rect_empty(gone));
    CHECK(!dxc_nv_shows(1, gone));
    CHECK(dxc_nv_shows(1, bounds));
    CHECK(!dxc_nv_shows(0, bounds));
    // A negative size is no size.
    CHECK(nv_rect_is(dxc_nv_rect_of(5, 5, -3, 4), 5, 5, 0, 4));
    CHECK(dxc_nv_rect_empty(dxc_nv_intersect(dxc_nv_rect_of(0, 0, 10, 10), dxc_nv_rect_of(20, 20, 5, 5))));
    // A hole is cut in the container's own coordinates, and only where it meets it.
    struct dxc_nv_rect local = {0, 0, 0, 0};
    CHECK(dxc_nv_hole_in_container(dxc_nv_rect_of(250, 250, 100, 100), bounds, &local));
    CHECK(nv_rect_is(local, 150, 100, 100, 100));
    CHECK(!dxc_nv_hole_in_container(dxc_nv_rect_of(400, 400, 10, 10), bounds, &local));
    CHECK(!dxc_nv_hole_in_container(dxc_nv_rect_of(150, 160, 0, 10), bounds, &local));
    // Corners: at most half the shorter side, never negative.
    CHECK(dxc_nv_hole_radius(dxc_nv_rect_of(0, 0, 100, 40), 30) == 20);
    CHECK(dxc_nv_hole_radius(dxc_nv_rect_of(0, 0, 100, 100), -5) == 0);
    CHECK(dxc_nv_hole_radius(dxc_nv_rect_of(0, 0, 10, 10), 3) == 3);
    // A rounded hole's region box is a pixel wider and taller; a square one is the hole.
    CHECK(nv_rect_is(dxc_nv_round_region_box(dxc_nv_rect_of(4, 6, 20, 10), 3), 4, 6, 21, 11));
    CHECK(nv_rect_is(dxc_nv_round_region_box(dxc_nv_rect_of(4, 6, 20, 10), 0), 4, 6, 20, 10));
}

static int nv_focus_is(const struct dxc_nv_focus_event *event, int32_t in, int32_t id) {
    return event->in == in && event->id == id;
}

// The focus reports of common's NativeViewsTest, on the window's own copy of the rules, and
// the event numbers they go out as, which are common's WindowEvent kinds.
static void fr81_native_view_focus_reports(void) {
    CHECK(DXC_EVENT_NATIVE_VIEW_FOCUS_IN == 19 && DXC_EVENT_NATIVE_VIEW_FOCUS_OUT == 20);
    CHECK(DXC_EVENT_POINTER_ENTER == 21 && DXC_EVENT_POINTER_EXIT == 22);
    struct dxc_nv_focus focus = {1, 0, 0};
    struct dxc_nv_focus_event events[2];
    CHECK(dxc_nv_focus_moved(&focus, 1, 1, events) == 1 && nv_focus_is(&events[0], 1, 1));
    CHECK(dxc_nv_focus_moved(&focus, 1, 1, events) == 0);
    CHECK(dxc_nv_focus_moved(&focus, 1, 2, events) == 2 && nv_focus_is(&events[0], 0, 1) &&
          nv_focus_is(&events[1], 1, 2));
    CHECK(dxc_nv_focus_moved(&focus, 0, 0, events) == 1 && nv_focus_is(&events[0], 0, 2));
    CHECK(!focus.has_focused);
    CHECK(dxc_nv_focus_moved(&focus, 0, 0, events) == 0);

    // Deactivated: out; again: nothing; activated: in. The scene's focus is never reported.
    CHECK(dxc_nv_focus_moved(&focus, 1, 3, events) == 1);
    CHECK(dxc_nv_focus_key(&focus, 0, events) == 1 && nv_focus_is(&events[0], 0, 3));
    CHECK(dxc_nv_focus_key(&focus, 0, events) == 0);
    CHECK(dxc_nv_focus_key(&focus, 1, events) == 1 && nv_focus_is(&events[0], 1, 3));
    CHECK(dxc_nv_focus_moved(&focus, 0, 0, events) == 1);
    CHECK(dxc_nv_focus_key(&focus, 0, events) == 0);
    CHECK(dxc_nv_focus_key(&focus, 1, events) == 0);

    // A move while not active is kept and reported on activation.
    struct dxc_nv_focus inactive = {0, 0, 0};
    CHECK(dxc_nv_focus_moved(&inactive, 1, 4, events) == 0);
    CHECK(inactive.has_focused && inactive.focused == 4);
    CHECK(dxc_nv_focus_key(&inactive, 1, events) == 1 && nv_focus_is(&events[0], 1, 4));
    // Slot 0 is a slot like any other.
    struct dxc_nv_focus zero = {1, 0, 0};
    CHECK(dxc_nv_focus_moved(&zero, 1, 0, events) == 1 && nv_focus_is(&events[0], 1, 0));
    CHECK(dxc_nv_focus_moved(&zero, 0, 0, events) == 1 && nv_focus_is(&events[0], 0, 0));
}
// native view checks end

// The native view events in the selected window's queue, in order: kind and slot (or x).
static int nv_events(int32_t *kinds, int32_t *ids, int capacity) {
    struct dxc_event event;
    int count = 0;
    while (dxc_native_poll_event(&event)) {
        if (event.kind < DXC_EVENT_NATIVE_VIEW_FOCUS_IN || event.kind > DXC_EVENT_POINTER_EXIT) continue;
        if (count < capacity) {
            kinds[count] = event.kind;
            ids[count] = event.key_code;
        }
        count++;
    }
    return count;
}

static int nv_client_rect_is(HWND parent, HWND child, LONG left, LONG top, LONG right, LONG bottom) {
    RECT rect;
    if (!GetWindowRect(child, &rect)) return 0;
    MapWindowPoints(HWND_DESKTOP, parent, (POINT *)&rect, 2);
    if (rect.left == left && rect.top == top && rect.right == right && rect.bottom == bottom) return 1;
    printf("note: rect %ld,%ld,%ld,%ld, expected %ld,%ld,%ld,%ld\n", (long)rect.left, (long)rect.top,
           (long)rect.right, (long)rect.bottom, (long)left, (long)top, (long)right, (long)bottom);
    return 0;
}

/** Whether [above] is above [below] among their parent's children. */
static int nv_above(HWND above, HWND below) {
    for (HWND at = GetWindow(above, GW_HWNDNEXT); at != NULL; at = GetWindow(at, GW_HWNDNEXT)) {
        if (at == below) return 1;
    }
    return 0;
}

// DirectComposition is the window's only route (compose-rust #1175), with no swapchain child
// window (the GDI route had one). The window keeps its redirection surface: size changes are
// painted into it (#319), so it is not made with WS_EX_NOREDIRECTIONBITMAP. What the window took
// is read from the window itself, not from the log.
static int dcomp_window_is_on_composition(HWND hwnd) {
    LONG_PTR ex = GetWindowLongPtrW(hwnd, GWL_EXSTYLE);
    if ((ex & WS_EX_NOREDIRECTIONBITMAP) != 0) {
        printf("note: the window has no redirection surface to paint a size change into (ex style 0x%08lx)\n",
               (unsigned long)ex);
        return 0;
    }
    // The GDI route's swapchain child was of this class.
    if (FindWindowExW(hwnd, NULL, L"ComposeRustSurface", NULL) != NULL) {
        printf("note: the window has the GDI route's swapchain child\n");
        return 0;
    }
    return 1;
}

static void dcomp_open_and_check(const char *title) {
    struct dxc_native_window w;
    memset(&w, 0, sizeof w);
    if (!open_test_window(&w, title)) {
        printf("fail: %s: the window could not be made\n", title);
        failures++;
        return;
    }
    pump_all();
    CHECK(dcomp_window_is_on_composition((HWND)w.window));
    dxc_native_window_destroy(w.window);
    pump_all();
    dxc_native_window_release(w.window);
}

// With nothing asked, the window opens on DirectComposition.
/**
 * The adapter is chosen without being asked: a hardware one where any makes a device, WARP
 * otherwise (a VM or a CI runner with no GPU). No environment variable decides it.
 */
static void adapter_choice_is_hardware_else_warp(void) {
    CHECK(dxc_adapter_choice(0) == DXC_ADAPTER_WARP);
    CHECK(dxc_adapter_choice(1) == DXC_ADAPTER_HARDWARE);
    CHECK(dxc_adapter_choice(3) == DXC_ADAPTER_HARDWARE);
    CHECK(strcmp(dxc_adapter_choice_reason(0), "no hardware adapter") == 0);
    // Software is not hardware: the flag, and the Microsoft Basic Render Driver without it
    // (the GitHub runners, run 48233676984).
    CHECK(dxc_adapter_is_hardware(0, 0x10DE, 0x2204));
    CHECK(!dxc_adapter_is_hardware(DXC_ADAPTER_FLAG_SOFTWARE, 0x10DE, 0x2204));
    CHECK(!dxc_adapter_is_hardware(0, 0x1414, 0x8C));
    CHECK(dxc_adapter_is_hardware(0, 0x1414, 0x1234));
}

static void dcomp_is_the_only_route(void) {
    if (!real_windows_ok) { printf("skip: dcomp_is_the_only_route\n"); return; }
    _putenv("DXC_DCOMP=");
    dcomp_open_and_check("dcomp default");
}

// DXC_DCOMP is no longer read: neither 0 nor 1 changes the route.
static void dcomp_switch_is_gone(void) {
    if (!real_windows_ok) { printf("skip: dcomp_switch_is_gone\n"); return; }
    _putenv("DXC_DCOMP=0");
    dcomp_open_and_check("dcomp with DXC_DCOMP=0");
    _putenv("DXC_DCOMP=1");
    dcomp_open_and_check("dcomp with DXC_DCOMP=1");
    _putenv("DXC_DCOMP=");
}

// The window library's test seam: while set, an open acts as if DirectComposition could not
// be set up. Defined in win32_window.c and kept out of the public header.
extern void dxc_test_fail_composition(int32_t fail);

// Where DirectComposition cannot be set up, the open fails with DXC_OPEN_COMP_FAILED (13) and
// leaves no window behind. There is no quiet GDI window instead.
static void dcomp_failure_fails_the_open(void) {
    if (!real_windows_ok) { printf("skip: dcomp_failure_fails_the_open\n"); return; }
    int32_t before = dxc_native_window_count();
    dxc_test_fail_composition(1);
    struct dxc_native_window w;
    memset(&w, 0, sizeof w);
    int32_t result = dxc_native_window_open("dcomp failed", 320, 240, &w);
    dxc_test_fail_composition(0);
    CHECK(result == 13);
    CHECK(dxc_native_window_count() == before);
    if (result == 0) {
        dxc_native_window_destroy(w.window);
        pump_all();
        dxc_native_window_release(w.window);
    }
    // The next open, with nothing failing, is a window on DirectComposition again.
    dcomp_open_and_check("dcomp after a failure");
}

// FR-81 on a real window: two plain views of the application's (a
// STATIC and an EDIT) attached, placed, clipped, holed, ordered, focused and detached, and
// alive after the window closed. Pixels are not read; what the windows were given is.
static void fr81_native_views_in_a_real_window(void) {
    if (!real_windows_ok) { printf("skip: fr81_native_views_in_a_real_window\n"); return; }
    struct dxc_native_window w;
    memset(&w, 0, sizeof w);
    int opened = open_test_window(&w, "native views");
    if (!opened) {
        printf("fail: fr81 the window could not be made\n");
        failures++;
        return;
    }
    HWND hwnd = (HWND)w.window;
    dxc_native_window_select(w.window);
    pump_all();
    int32_t kinds[16], ids[16];
    nv_events(kinds, ids, 16);

    CHECK(dxc_native_view_parent(w.window) == (int64_t)(intptr_t)hwnd);
    HWND view = CreateWindowExW(0, L"STATIC", L"view", WS_CHILD | WS_VISIBLE, 0, 0, 10, 10, hwnd, NULL, NULL, NULL);
    HWND field = CreateWindowExW(0, L"EDIT", L"", WS_CHILD | WS_VISIBLE | WS_TABSTOP, 0, 0, 10, 10, hwnd, NULL, NULL, NULL);
    CHECK(view != NULL && field != NULL);
    if (view == NULL || field == NULL) return;

    // What is refused: no handle, the window itself, a view already in a slot, an id in use.
    CHECK(dxc_native_view_attach(w.window, 1, 0) == 0);
    CHECK(dxc_native_view_attach(w.window, 1, (int64_t)(intptr_t)hwnd) == 0);
    CHECK(dxc_native_view_attach(w.window, 1, (int64_t)(intptr_t)view) == 1);
    CHECK(dxc_native_view_attach(w.window, 2, (int64_t)(intptr_t)view) == 0);
    CHECK(dxc_native_view_attach(w.window, 1, (int64_t)(intptr_t)field) == 0);
    HWND box = GetParent(view);
    CHECK(box != NULL && box != hwnd && GetParent(box) == hwnd);
    // Hidden until placed and shown.
    CHECK(!IsWindowVisible(box));

    dxc_native_view_place(w.window, 1, 10, 20, 100, 80, 0, 0, 0, 0, 0, NULL, 0);
    dxc_native_view_set_visible(w.window, 1, 1);
    pump_all();
    CHECK(IsWindowVisible(box) && IsWindowVisible(view));
    CHECK(nv_client_rect_is(hwnd, box, 10, 20, 110, 100));
    CHECK(nv_client_rect_is(box, view, 0, 0, 100, 80));

    // Clipped from above by 40 pixels: the container is the lower part, the view starts above it.
    dxc_native_view_place(w.window, 1, 10, 20, 100, 80, 1, 0, 60, 300, 300, NULL, 0);
    pump_all();
    CHECK(nv_client_rect_is(hwnd, box, 10, 60, 110, 100));
    CHECK(nv_client_rect_is(box, view, 0, -40, 100, 40));

    // A hole: cut out of the container's region, in its own coordinates.
    int32_t hole[5] = {30, 70, 20, 20, 0};
    dxc_native_view_place(w.window, 1, 10, 20, 100, 80, 0, 0, 0, 0, 0, hole, 1);
    pump_all();
    HRGN shape = CreateRectRgn(0, 0, 0, 0);
    CHECK(GetWindowRgn(box, shape) != ERROR);
    CHECK(!PtInRegion(shape, 30, 60));
    CHECK(PtInRegion(shape, 5, 5));
    CHECK(PtInRegion(shape, 50, 70));
    // No hole any more: no region.
    dxc_native_view_place(w.window, 1, 10, 20, 100, 80, 0, 0, 0, 0, 0, NULL, 0);
    pump_all();
    CHECK(GetWindowRgn(box, shape) == ERROR);
    DeleteObject(shape);

    // Clipped away entirely, hidden; back, shown.
    dxc_native_view_place(w.window, 1, 10, 20, 100, 80, 1, 0, 200, 300, 10, NULL, 0);
    pump_all();
    CHECK(!IsWindowVisible(box));
    dxc_native_view_place(w.window, 1, 10, 20, 100, 80, 0, 0, 0, 0, 0, NULL, 0);
    pump_all();
    CHECK(IsWindowVisible(box));

    // The second slot is above the first, and both are above the swapchain's child.
    CHECK(dxc_native_view_attach(w.window, 2, (int64_t)(intptr_t)field) == 1);
    HWND field_box = GetParent(field);
    dxc_native_view_place(w.window, 2, 50, 50, 120, 30, 0, 0, 0, 0, 0, NULL, 0);
    dxc_native_view_set_visible(w.window, 2, 1);
    pump_all();
    CHECK(nv_above(field_box, box));
    // DirectComposition is the only route: no swapchain child, and the containers are layered.
    CHECK(FindWindowExW(hwnd, NULL, L"ComposeRustSurface", NULL) == NULL);
    printf("note: fr81 dcomp container layered=%d\n",
           (GetWindowLongPtrW(box, GWL_EXSTYLE) & WS_EX_LAYERED) != 0 ? 1 : 0);

    // The pointer over a view: the window sets no cursor and the scene hears it leave, once;
    // back over the scene, it hears it come in before the move.
    nv_events(kinds, ids, 16);
    CHECK(SendMessageW(hwnd, WM_SETCURSOR, (WPARAM)view, MAKELPARAM(HTCLIENT, WM_MOUSEMOVE)) == FALSE);
    SendMessageW(hwnd, WM_SETCURSOR, (WPARAM)view, MAKELPARAM(HTCLIENT, WM_MOUSEMOVE));
    SendMessageW(hwnd, WM_MOUSEMOVE, 0, MAKELPARAM(200, 150));
    SendMessageW(hwnd, WM_MOUSEMOVE, 0, MAKELPARAM(201, 150));
    int count = nv_events(kinds, ids, 16);
    CHECK(count == 2 && kinds[0] == DXC_EVENT_POINTER_EXIT && kinds[1] == DXC_EVENT_POINTER_ENTER);

    // Focus, with the window active as the system would make it.
    SendMessageW(hwnd, WM_ACTIVATE, WA_ACTIVE, 0);
    nv_events(kinds, ids, 16);
    if (GetFocus() != hwnd) {
        printf("skip: fr81 focus (the window has no keyboard here)\n");
    } else {
        int32_t id = -1;
        dxc_native_view_focus(w.window, 2);
        CHECK(GetFocus() == field);
        CHECK(dxc_native_view_focused(w.window, &id) == 1 && id == 2);
        count = nv_events(kinds, ids, 16);
        CHECK(count == 1 && kinds[0] == DXC_EVENT_NATIVE_VIEW_FOCUS_IN && ids[0] == 2);
        dxc_native_view_focus_scene(w.window);
        CHECK(GetFocus() == hwnd);
        count = nv_events(kinds, ids, 16);
        CHECK(count == 1 && kinds[0] == DXC_EVENT_NATIVE_VIEW_FOCUS_OUT && ids[0] == 2);
        // Deactivated and activated again: out, then in, and the field has the keyboard back.
        dxc_native_view_focus(w.window, 2);
        nv_events(kinds, ids, 16);
        SendMessageW(hwnd, WM_ACTIVATE, WA_INACTIVE, 0);
        count = nv_events(kinds, ids, 16);
        CHECK(count == 1 && kinds[0] == DXC_EVENT_NATIVE_VIEW_FOCUS_OUT && ids[0] == 2);
        SendMessageW(hwnd, WM_ACTIVATE, WA_ACTIVE, 0);
        CHECK(GetFocus() == field);
        count = nv_events(kinds, ids, 16);
        CHECK(count == 1 && kinds[0] == DXC_EVENT_NATIVE_VIEW_FOCUS_IN && ids[0] == 2);
        // A press in the scene takes it back.
        SendMessageW(hwnd, WM_LBUTTONDOWN, MK_LBUTTON, MAKELPARAM(250, 200));
        SendMessageW(hwnd, WM_LBUTTONUP, 0, MAKELPARAM(250, 200));
        CHECK(GetFocus() == hwnd);
        count = nv_events(kinds, ids, 16);
        CHECK(count == 1 && kinds[0] == DXC_EVENT_NATIVE_VIEW_FOCUS_OUT && ids[0] == 2);
        // Hidden with the keyboard: it goes to the scene at once.
        dxc_native_view_focus(w.window, 2);
        nv_events(kinds, ids, 16);
        dxc_native_view_set_visible(w.window, 2, 0);
        CHECK(GetFocus() == hwnd);
        count = nv_events(kinds, ids, 16);
        CHECK(count == 1 && kinds[0] == DXC_EVENT_NATIVE_VIEW_FOCUS_OUT && ids[0] == 2);
        CHECK(dxc_native_view_focused(w.window, &id) == 0);
        dxc_native_view_set_visible(w.window, 2, 1);
        pump_all();
    }

    // Detached: out of the window, hidden, alive, and the container gone.
    dxc_native_view_detach(w.window, 1);
    CHECK(IsWindow(view));
    CHECK(!IsWindowVisible(view));
    CHECK(GetParent(view) != box && !IsChild(hwnd, view));
    CHECK(!IsWindow(box));
    // A detached view can be attached again.
    CHECK(dxc_native_view_attach(w.window, 1, (int64_t)(intptr_t)view) == 1);

    // The window closes with both still attached: both are taken out, neither destroyed.
    dxc_native_window_destroy(w.window);
    pump_all();
    CHECK(IsWindow(view) && IsWindow(field));
    CHECK(!IsChild(hwnd, view) && !IsChild(hwnd, field));
    CHECK(dxc_native_view_parent(w.window) == 0);
    DestroyWindow(view);
    DestroyWindow(field);
    dxc_native_window_release(w.window);
}

// Changing an open window's resizable and color scheme (FR-53).
/** How wide the icon of kind [which] is that [window] answers WM_GETICON with, or 0 for none. */
static int worn_icon_width(HWND window, WPARAM which) {
    HICON icon = (HICON)SendMessageW(window, WM_GETICON, which, 0);
    ICONINFO info;
    if (icon == NULL || !GetIconInfo(icon, &info)) return 0;
    BITMAP color;
    memset(&color, 0, sizeof color);
    if (info.hbmColor != NULL) GetObjectW(info.hbmColor, sizeof color, &color);
    if (info.hbmColor != NULL) DeleteObject(info.hbmColor);
    if (info.hbmMask != NULL) DeleteObject(info.hbmMask);
    return (int)color.bmWidth;
}

/** An application's 1024 pixel icon is worn at the sizes Windows draws, also after a change of DPI. */
static void fr53_window_wears_its_icon_at_the_sizes_windows_asks_for(void) {
    if (!real_windows_ok) { printf("skip: fr53_window_wears_its_icon_at_the_sizes_windows_asks_for\n"); return; }
    struct dxc_native_window w;
    memset(&w, 0, sizeof w);
    if (!open_test_window(&w, "icon")) {
        printf("fail: fr53 the icon window could not be made\n");
        failures++;
        return;
    }
    pump_all();
    HWND hwnd = (HWND)w.window;
    CHECK(worn_icon_width(hwnd, ICON_BIG) == 0);
    const int32_t large = 1024;
    uint8_t *picture = (uint8_t *)malloc((size_t)large * large * 4);
    CHECK(picture != NULL);
    if (picture != NULL) {
        memset(picture, 255, (size_t)large * large * 4);
        dxc_native_window_select(w.window);
        dxc_native_set_icon(picture, large, large);
        free(picture);
        UINT dpi = GetDpiForWindow(hwnd);
        if (dpi == 0) dpi = 96;
        CHECK(worn_icon_width(hwnd, ICON_BIG) == GetSystemMetricsForDpi(SM_CXICON, dpi));
        CHECK(worn_icon_width(hwnd, ICON_SMALL) == GetSystemMetricsForDpi(SM_CXSMICON, dpi));
        UINT other = dpi == 192 ? 96 : 192;
        deliver_dpi_change(hwnd, dpi, other);
        CHECK(worn_icon_width(hwnd, ICON_BIG) == GetSystemMetricsForDpi(SM_CXICON, other));
        CHECK(worn_icon_width(hwnd, ICON_SMALL) == GetSystemMetricsForDpi(SM_CXSMICON, other));
    }
    dxc_native_window_destroy(w.window);
    pump_all();
    dxc_native_window_release(w.window);
}

static void open_window_scheme(void) {
    uint32_t base = 0x10CF0000u; // WS_OVERLAPPEDWINDOW | WS_VISIBLE
    CHECK(dxc_scheme_style(base, 0) == (base & ~0x00050000u));
    CHECK(dxc_scheme_style(dxc_scheme_style(base, 0), 1) == base);
    CHECK(dxc_scheme_style(base, 1) == base);
    CHECK(dxc_scheme_valid(0) && dxc_scheme_valid(1) && dxc_scheme_valid(2));
    CHECK(!dxc_scheme_valid(3) && !dxc_scheme_valid(-1));
    CHECK(dxc_scheme_caption_dark(2, 0) == 1);
    CHECK(dxc_scheme_caption_dark(1, 1) == 0);
    CHECK(dxc_scheme_caption_dark(0, 1) == 1);
    CHECK(dxc_scheme_caption_dark(0, 0) == 0);
    static const uint16_t theme[] = {'I','m','m','e','r','s','i','v','e','C','o','l','o','r','S','e','t',0};
    static const uint16_t longer[] = {'I','m','m','e','r','s','i','v','e','C','o','l','o','r','S','e','t','s',0};
    static const uint16_t other[] = {'P','o','l','i','c','y',0};
    CHECK(dxc_scheme_is_theme_change(theme));
    CHECK(!dxc_scheme_is_theme_change(longer));
    CHECK(!dxc_scheme_is_theme_change(other));
    CHECK(!dxc_scheme_is_theme_change(NULL));
}

// F1 to F12, Shift with F10 and the menu key are the scene's, press and release, plain or
// as a system key, and never reach the default handler that would enter menu mode on F10 or
// put up its own context menu. Only Alt with F4 goes on to it, to close the window.
static void function_keys_reach_the_scene(void) {
    const UINT messages[] = {WM_KEYDOWN, WM_SYSKEYDOWN, WM_KEYUP, WM_SYSKEYUP};
    for (int index = 0; index < 4; index++) {
        UINT message = messages[index];
        int press = message == WM_KEYDOWN || message == WM_SYSKEYDOWN;
        CHECK(dxc_key_is_press(message) == press);
        for (WPARAM key = VK_F1; key <= VK_F12; key++) {
            int closes = message == WM_SYSKEYDOWN && key == VK_F4;
            CHECK(dxc_key_passes_to_system(message, key) == closes);
        }
        CHECK(!dxc_key_passes_to_system(message, VK_F10));
        CHECK(!dxc_key_passes_to_system(message, VK_APPS));
        CHECK(!dxc_key_passes_to_system(message, VK_MENU));
        CHECK(!dxc_key_passes_to_system(message, VK_SHIFT));
    }
    CHECK(VK_F10 == 0x79 && VK_APPS == 0x5D);
    // A modifier pressed alone reaches the scene with its side (fork #337): the right Alt and
    // Control by the extended bit, the right Shift by its scan code.
    CHECK(dxc_sided_key(VK_MENU, (LPARAM)(0x38 << 16)) == VK_LMENU);
    CHECK(dxc_sided_key(VK_MENU, (LPARAM)((0x38 << 16) | (1 << 24))) == VK_RMENU);
    CHECK(dxc_sided_key(VK_CONTROL, (LPARAM)(0x1D << 16)) == VK_LCONTROL);
    CHECK(dxc_sided_key(VK_CONTROL, (LPARAM)((0x1D << 16) | (1 << 24))) == VK_RCONTROL);
    CHECK(dxc_sided_key(VK_SHIFT, (LPARAM)(0x2A << 16)) == VK_LSHIFT);
    CHECK(dxc_sided_key(VK_SHIFT, (LPARAM)(0x36 << 16)) == VK_RSHIFT);
    CHECK(dxc_sided_key(VK_LWIN, (LPARAM)((0x5B << 16) | (1 << 24))) == VK_LWIN);
    CHECK(dxc_sided_key('A', (LPARAM)(0x1E << 16)) == 'A');
    CHECK(!dxc_key_is_press(WM_CHAR));
    CHECK(!dxc_key_is_press(WM_SYSCHAR));
}

// The window's own text edit menu (#142): which entries can be chosen, what a choice
// presses, and which keys ask for the menu.
static int entry_is(struct dxc_edit_entry entry, int32_t id, int32_t enabled, int32_t separator) {
    return entry.id == id && entry.enabled == enabled && entry.separator_before == separator;
}

// FR-33.2 (compose-rust): an entry menu built from common's lines holds the entries in order and
// state, as common's describePopupMenu writes them (the text the macOS paths' tests read too); an
// item's command id names its path; a shortcut is text after a tab, never an accelerator; an
// ampersand is shown, not read as a mnemonic.
static void fr33_2_popup_menu_holds_the_entries(void) {
    const char *lines =
        "I\t0\t1\t0\t0\tOpen\tCtrl+O\n"
        "I\t0\t0\t0\t-1\tSave & close\tCtrl+Shift+S\n"
        "S\t0\t0\t0\t-1\t\t\n"
        "I\t0\t1\t1\t-1\tWrap lines\t\n"
        "M\t0\t1\t0\t-1\tRecent\t\n"
        "I\t1\t1\t0\t-1\ta.txt\t\n"
        "S\t1\t0\t0\t-1\t\t\n"
        "I\t1\t1\t0\t1\tb.txt\t\n"
        "M\t0\t0\t0\t-1\tEmpty\t\n";
    uint8_t icons[2 * 2 * 4 * 2];
    memset(icons, 0xFF, sizeof icons);
    int32_t sizes[] = {2, 2, 2, 2};
    struct dxc_popup_menu *menu = dxc_popup_menu_build(lines, icons, sizes, 2);
    CHECK(menu != NULL);
    if (menu == NULL) return;
    char described[4096];
    described[0] = 0;
    dxc_popup_menu_describe(menu->root, 0, described, sizeof described);
    const char *expected =
        "item \"Open\" shortcut=\"Ctrl+O\" enabled=true checked=false icon=true\n"
        "item \"Save & close\" shortcut=\"Ctrl+Shift+S\" enabled=false checked=false icon=false\n"
        "separator\n"
        "item \"Wrap lines\" shortcut=\"\" enabled=true checked=true icon=false\n"
        "submenu \"Recent\" enabled=true icon=false\n"
        "  item \"a.txt\" shortcut=\"\" enabled=true checked=false icon=false\n"
        "  separator\n"
        "  item \"b.txt\" shortcut=\"\" enabled=true checked=false icon=true\n"
        "submenu \"Empty\" enabled=false icon=false\n";
    if (strcmp(described, expected) != 0) printf("the menu is:\n%s", described);
    CHECK(strcmp(described, expected) == 0);
    // Five items, numbered 1 to 5 in order, each with its path.
    CHECK(menu->count == 5);
    CHECK(strcmp(menu->paths[1], "0") == 0 && strcmp(menu->paths[2], "1") == 0 && strcmp(menu->paths[3], "3") == 0);
    CHECK(strcmp(menu->paths[4], "4/0") == 0 && strcmp(menu->paths[5], "4/2") == 0);
    // The text Windows draws: the ampersand doubled, the shortcut after a tab.
    WCHAR text[64];
    CHECK(GetMenuStringW(menu->root, 1, text, 64, MF_BYPOSITION) > 0);
    CHECK(wcscmp(text, L"Save && close\tCtrl+Shift+S") == 0);
    CHECK(menu->bitmap_count == 2);
    dxc_popup_menu_free(menu);
}

static void edit_menu_entries(void) {
    struct dxc_edit_entry e[DXC_EDIT_ENTRY_COUNT];
    // Off: no menu at all, whatever else is said.
    CHECK(dxc_edit_menu_entries(0, 1, e) == 0);
    CHECK(dxc_edit_menu_entries(DXC_EDIT_MENU_KNOWN | DXC_EDIT_MENU_SELECTION, 1, e) == 0);
    // On with the field undescribed: everything but a Paste with nothing to paste.
    CHECK(dxc_edit_menu_entries(DXC_EDIT_MENU_ON, 0, e) == 4);
    CHECK(entry_is(e[0], DXC_EDIT_CUT, 1, 0) && entry_is(e[1], DXC_EDIT_COPY, 1, 0));
    CHECK(entry_is(e[2], DXC_EDIT_PASTE, 0, 0) && entry_is(e[3], DXC_EDIT_SELECT_ALL, 1, 1));
    CHECK(dxc_edit_menu_entries(DXC_EDIT_MENU_ON, 1, e) == 4 && e[2].enabled == 1);
    // An editable field with a selection: all four, Paste when the clipboard has text.
    int32_t editing = DXC_EDIT_MENU_ON | DXC_EDIT_MENU_KNOWN | DXC_EDIT_MENU_EDITABLE | DXC_EDIT_MENU_HAS_TEXT;
    dxc_edit_menu_entries(editing | DXC_EDIT_MENU_SELECTION, 1, e);
    CHECK(e[0].enabled && e[1].enabled && e[2].enabled && e[3].enabled);
    // Nothing selected: no Cut and no Copy.
    dxc_edit_menu_entries(editing, 1, e);
    CHECK(!e[0].enabled && !e[1].enabled && e[2].enabled && e[3].enabled);
    // Read only with a selection: Copy and Select All, never Cut or Paste.
    dxc_edit_menu_entries(DXC_EDIT_MENU_ON | DXC_EDIT_MENU_KNOWN | DXC_EDIT_MENU_SELECTION | DXC_EDIT_MENU_HAS_TEXT, 1, e);
    CHECK(!e[0].enabled && e[1].enabled && !e[2].enabled && e[3].enabled);
    // An empty field: only Paste, and only with something to paste.
    dxc_edit_menu_entries(DXC_EDIT_MENU_ON | DXC_EDIT_MENU_KNOWN | DXC_EDIT_MENU_EDITABLE, 0, e);
    CHECK(!e[0].enabled && !e[1].enabled && !e[2].enabled && !e[3].enabled);
    // A masked field (#416): Cut and Copy greyed even with a selection, the rest as before.
    dxc_edit_menu_entries(editing | DXC_EDIT_MENU_SELECTION | DXC_EDIT_MENU_MASKED, 1, e);
    CHECK(entry_is(e[0], DXC_EDIT_CUT, 0, 0) && entry_is(e[1], DXC_EDIT_COPY, 0, 0));
    CHECK(e[2].enabled && e[3].enabled);
    dxc_edit_menu_entries(DXC_EDIT_MENU_ON | DXC_EDIT_MENU_MASKED, 1, e);
    CHECK(!e[0].enabled && !e[1].enabled && e[2].enabled && e[3].enabled);

    // A choice presses Control and the entry's letter; a dismissed menu (0) presses nothing.
    CHECK(dxc_edit_menu_key(DXC_EDIT_CUT) == 'X' && dxc_edit_menu_key(DXC_EDIT_COPY) == 'C');
    CHECK(dxc_edit_menu_key(DXC_EDIT_PASTE) == 'V' && dxc_edit_menu_key(DXC_EDIT_SELECT_ALL) == 'A');
    CHECK(dxc_edit_menu_key(0) == 0 && dxc_edit_menu_key(5) == 0);

    // The Menu key, alone or with Shift, and Shift and F10; nothing else.
    CHECK(dxc_edit_menu_key_opens(VK_APPS, 0) && dxc_edit_menu_key_opens(VK_APPS, 1));
    CHECK(dxc_edit_menu_key_opens(VK_F10, 1));
    CHECK(!dxc_edit_menu_key_opens(VK_F10, 0) && !dxc_edit_menu_key_opens(VK_F10, 1 | 2));
    CHECK(!dxc_edit_menu_key_opens(VK_APPS, 2) && !dxc_edit_menu_key_opens('C', 1));

    // The system's edit control names its entries by these commands, and an entry it lacks
    // still has a label.
    CHECK(dxc_edit_menu_system_command(DXC_EDIT_CUT) == WM_CUT);
    CHECK(dxc_edit_menu_system_command(DXC_EDIT_COPY) == WM_COPY);
    CHECK(dxc_edit_menu_system_command(DXC_EDIT_PASTE) == WM_PASTE);
    CHECK(dxc_edit_menu_system_command(DXC_EDIT_SELECT_ALL) == EM_SETSEL);
    CHECK(wcscmp(dxc_edit_menu_fallback_label(DXC_EDIT_SELECT_ALL), L"Select &All") == 0);
}

// probe judge checks begin: the resize probe's picture and judges (win32_probe_judge.h).
// A desktop as the capture sees it: the green backdrop, a window's border of [thick] px
// around [inner] in the border colour, and inside it a picture of [width] x [height] drawn
// with its top left at (inner.left + dx, inner.top + dy), cut by the area inside the border
// (where it does not reach, the backdrop shows). The border is drawn over the picture.
#define PROBE_DESK_WIDTH 480
#define PROBE_DESK_HEIGHT 360
static uint32_t probe_desk[PROBE_DESK_WIDTH * PROBE_DESK_HEIGHT];
static uint32_t probe_picture[PROBE_DESK_WIDTH * PROBE_DESK_HEIGHT];

static struct probe_image probe_desk_draw(struct probe_box inner, int32_t thick, int32_t width, int32_t height,
                                          int32_t dx, int32_t dy) {
    for (int32_t i = 0; i < PROBE_DESK_WIDTH * PROBE_DESK_HEIGHT; i++) probe_desk[i] = 0xFF00C800u;
    probe_fill_marked((uint8_t *)probe_picture, width * 4, width, height);
    for (int32_t y = 0; y < height; y++) {
        for (int32_t x = 0; x < width; x++) {
            int32_t at_x = inner.left + dx + x, at_y = inner.top + dy + y;
            if (at_x >= inner.left - thick && at_x < inner.right && at_y >= inner.top - thick && at_y < inner.bottom) {
                probe_desk[at_y * PROBE_DESK_WIDTH + at_x] = probe_picture[y * width + x];
            }
        }
    }
    for (int32_t y = inner.top - thick; y < inner.bottom + thick; y++) {
        for (int32_t x = inner.left - thick; x < inner.right + thick; x++) {
            if (x < inner.left || x >= inner.right || y < inner.top || y >= inner.bottom) {
                probe_desk[y * PROBE_DESK_WIDTH + x] = 0xFF0000FFu;
            }
        }
    }
    struct probe_image image = {(const uint8_t *)probe_desk, PROBE_DESK_WIDTH * 4, PROBE_DESK_WIDTH, PROBE_DESK_HEIGHT};
    return image;
}

static int probe_box_is(struct probe_box box, int32_t left, int32_t top, int32_t right, int32_t bottom) {
    return box.left == left && box.top == top && box.right == right && box.bottom == bottom;
}

static void probe_judge_arithmetic(void) {
    // The markers: 8 px, 16 px in from each corner.
    CHECK(probe_box_is(probe_mark_box(PROBE_MARK_TOP_LEFT, 300, 200), 16, 16, 24, 24));
    CHECK(probe_box_is(probe_mark_box(PROBE_MARK_TOP_RIGHT, 300, 200), 276, 16, 284, 24));
    CHECK(probe_box_is(probe_mark_box(PROBE_MARK_BOTTOM_LEFT, 300, 200), 16, 176, 24, 184));
    CHECK(probe_box_is(probe_mark_box(PROBE_MARK_BOTTOM_RIGHT, 300, 200), 276, 176, 284, 184));
    // Room for them and the code: 192 x 72 at least.
    CHECK(probe_marks_fit(192, 72) && !probe_marks_fit(191, 72) && !probe_marks_fit(192, 71));

    // The size code reads back what it spells, and nothing when a block is lost.
    static const int32_t sizes[][2] = {{1, 1}, {640, 480}, {2880, 1800}, {65535, 65535}, {12345, 321}};
    for (size_t i = 0; i < sizeof sizes / sizeof sizes[0]; i++) {
        uint8_t bits[PROBE_CODE_BLOCKS];
        int32_t w = 0, h = 0;
        probe_code_bits(sizes[i][0], sizes[i][1], bits);
        CHECK(probe_code_read(bits, &w, &h) && w == sizes[i][0] && h == sizes[i][1]);
        bits[5] = 2;
        CHECK(!probe_code_read(bits, &w, &h));
    }
    uint8_t bits[PROBE_CODE_BLOCKS];
    int32_t w = 0, h = 0;
    probe_code_bits(640, 480, bits);
    bits[0] = 0;
    CHECK(!probe_code_read(bits, &w, &h));
    probe_code_bits(0, 480, bits);
    CHECK(!probe_code_read(bits, &w, &h));

    // A picture read straight from its buffer: its top-left marker and its size.
    probe_fill_marked((uint8_t *)probe_picture, 300 * 4, 300, 200);
    struct probe_image picture = {(const uint8_t *)probe_picture, 300 * 4, 300, 200};
    struct probe_box all = {0, 0, 300, 200}, found;
    CHECK(probe_find_mark(&picture, all, PROBE_MARK_TOP_LEFT, &found) && probe_box_is(found, 16, 16, 24, 24));
    CHECK(probe_find_mark(&picture, all, PROBE_MARK_BOTTOM_RIGHT, &found) && probe_box_is(found, 276, 176, 284, 184));
    CHECK(probe_read_size(&picture, probe_mark_box(PROBE_MARK_TOP_LEFT, 300, 200), &w, &h) && w == 300 && h == 200);
    // The picture's own colours are none of the judges' others: no border, no backdrop.
    int stray = 0;
    for (int32_t i = 0; i < 300 * 200; i++) {
        const uint8_t *pixel = (const uint8_t *)&probe_picture[i];
        if (probe_is_border(pixel) || probe_is_backdrop(pixel)) stray++;
    }
    CHECK(stray == 0);

    // The border found where it was drawn, 1 px and 2 px thick.
    struct probe_calibration calibration;
    struct probe_box inner = {60, 50, 360, 250};
    struct probe_border border;
    struct probe_image desk = probe_desk_draw(inner, 1, 300, 200, 0, 0);
    CHECK(probe_find_border(&desk, 4, &border));
    CHECK(border.left == 59 && border.top == 49 && border.right == 360 && border.bottom == 250);
    CHECK(probe_box_is(border.inner, 60, 50, 360, 250));
    desk = probe_desk_draw(inner, 2, 300, 200, 0, 0);
    CHECK(probe_find_border(&desk, 4, &border) && probe_box_is(border.inner, 60, 50, 360, 250));
    // No line along the top (the client area covers it): the side lines' ends stand for it.
    desk = probe_desk_draw(inner, 1, 300, 200, 0, 0);
    for (int32_t x = inner.left; x < inner.right; x++) probe_desk[(inner.top - 1) * PROBE_DESK_WIDTH + x] = PROBE_GREY;
    CHECK(probe_find_border(&desk, 4, &border) && probe_box_is(border.inner, 60, 49, 360, 250));
    CHECK(probe_calibrate(&desk, 300, 200, &calibration) && calibration.extra_height == -1);
    CHECK(calibration.bottom_left_y == 16 && calibration.top_right_x == 16);
    // No border, no rectangle.
    for (int32_t i = 0; i < PROBE_DESK_WIDTH * PROBE_DESK_HEIGHT; i++) probe_desk[i] = 0xFF00C800u;
    CHECK(!probe_find_border(&desk, 4, &border));

    // At rest: the far markers 16 px inside the border, the picture the inner size.
    desk = probe_desk_draw(inner, 1, 300, 200, 0, 0);
    CHECK(probe_calibrate(&desk, 300, 200, &calibration));
    CHECK(calibration.ok && calibration.top_right_x == 16 && calibration.bottom_right_x == 16);
    CHECK(calibration.bottom_left_y == 16 && calibration.bottom_right_y == 16);
    CHECK(calibration.extra_width == 0 && calibration.extra_height == 0);
    // A client size the code does not spell is no calibration.
    CHECK(!probe_calibrate(&desk, 301, 200, &calibration) && !calibration.ok);
    // A border drawn over the picture's top row: the inner area is a row shorter.
    struct probe_box covered = {60, 50, 360, 249};
    desk = probe_desk_draw(covered, 1, 300, 200, 0, -1);
    CHECK(probe_calibrate(&desk, 300, 200, &calibration) && calibration.extra_height == 1);
    CHECK(calibration.extra_width == 0 && calibration.bottom_left_y == 16 && calibration.top_right_x == 16);

    // Judged against the calibration at rest.
    struct probe_box nowhere = {0, 0, 0, 0};
    desk = probe_desk_draw(inner, 1, 300, 200, 0, 0);
    CHECK(probe_calibrate(&desk, 300, 200, &calibration));
    struct probe_anchor anchor;
    struct probe_see see;
    // A frame in its place: nothing.
    CHECK(probe_find_border(&desk, 4, &border));
    probe_judge_anchor(&desk, &border, &calibration, nowhere, &anchor);
    probe_judge_see(&desk, &border, &calibration, NULL, 0, &see);
    CHECK(!anchor.faulty && anchor.shift == 0 && anchor.missing == 0 && anchor.cut == 0);
    CHECK(!see.faulty && see.total == 0 && see.picture_width == 300 && see.picture_height == 200);
    // The pointer drawn over the top-right marker: faulty unless the judge is told where it
    // is, and then not judged there.
    for (int32_t y = 50 + 10; y < 50 + 42; y++) {
        for (int32_t x = 360 - 34; x < 360 - 2; x++) probe_desk[y * PROBE_DESK_WIDTH + x] = 0xFFFFFFFFu;
    }
    CHECK(probe_find_border(&desk, 4, &border));
    probe_judge_anchor(&desk, &border, &calibration, nowhere, &anchor);
    CHECK(anchor.faulty);
    struct probe_box pointer = {360 - 34, 50 + 10, 360 - 2, 50 + 42};
    probe_judge_anchor(&desk, &border, &calibration, pointer, &anchor);
    CHECK(!anchor.faulty && anchor.covered == 1);
    // Several places of the pointer make one box over all of them, for the markers.
    struct probe_box places = {0, 0, 0, 0};
    probe_cover_pointer(&places, 400, 300);
    CHECK(probe_box_is(places, 400, 300, 512, 412));
    probe_cover_pointer(&places, 60 + 70, 50 + 30);
    CHECK(probe_box_is(places, 130, 80, 512, 412));
    // One pixel off: within the tolerance.
    desk = probe_desk_draw(inner, 1, 300, 200, 1, 0);
    CHECK(probe_find_border(&desk, 4, &border));
    probe_judge_anchor(&desk, &border, &calibration, nowhere, &anchor);
    CHECK(!anchor.faulty && anchor.shift == -1);

    // The left edge dragged 20 px in, and the new (smaller) frame shown at the old origin:
    // the right markers 20 px left of their place, the top-left marker cut, the desktop
    // showing through 20 px at the right.
    struct probe_box shrunk = {80, 50, 360, 250};
    desk = probe_desk_draw(shrunk, 1, 280, 200, -20, 0);
    CHECK(probe_find_border(&desk, 4, &border) && probe_box_is(border.inner, 80, 50, 360, 250));
    probe_judge_anchor(&desk, &border, &calibration, nowhere, &anchor);
    probe_judge_see(&desk, &border, &calibration, NULL, 0, &see);
    CHECK(anchor.faulty && anchor.shift == 20 && anchor.missing == 0);
    CHECK(see.faulty && see.px == 20 && see.edge == PROBE_EDGE_RIGHT && see.unreadable);

    // The left edge dragged 20 px out, and the old frame shown at the new origin: shifted by
    // 20, a strip at the right, and a frame of another size.
    struct probe_box grown = {40, 50, 360, 250};
    desk = probe_desk_draw(grown, 1, 300, 200, 0, 0);
    CHECK(probe_find_border(&desk, 4, &border));
    probe_judge_anchor(&desk, &border, &calibration, nowhere, &anchor);
    probe_judge_see(&desk, &border, &calibration, NULL, 0, &see);
    CHECK(anchor.faulty && anchor.shift == 20 && anchor.worst == PROBE_MARK_TOP_RIGHT);
    CHECK(see.faulty && see.px == 20 && see.edge == PROBE_EDGE_RIGHT && !see.unreadable && see.other_size);
    CHECK(see.picture_width == 300 && see.picture_height == 200);

    // The bottom edge grown 20 px with the old frame: the strip at the bottom, the bottom
    // markers 20 px above their place.
    struct probe_box taller = {60, 50, 360, 270};
    desk = probe_desk_draw(taller, 1, 300, 200, 0, 0);
    CHECK(probe_find_border(&desk, 4, &border));
    probe_judge_anchor(&desk, &border, &calibration, nowhere, &anchor);
    probe_judge_see(&desk, &border, &calibration, NULL, 0, &see);
    CHECK(anchor.faulty && anchor.shift == 20 && anchor.worst == PROBE_MARK_BOTTOM_LEFT);
    CHECK(see.faulty && see.px == 20 && see.edge == PROBE_EDGE_BOTTOM && see.other_size);

    // The top-left corner dragged in by 30 and 10 with the new frame at the old origin: the
    // picture 30 px left and 10 px up of its place.
    struct probe_box corner = {90, 60, 360, 250};
    desk = probe_desk_draw(corner, 1, 270, 190, -30, -10);
    CHECK(probe_find_border(&desk, 4, &border));
    probe_judge_anchor(&desk, &border, &calibration, nowhere, &anchor);
    CHECK(anchor.faulty && anchor.shift == 30);

    // The right edge grown fast, the frame of the new size in place: nothing, however large.
    struct probe_box wide = {60, 50, 420, 250};
    desk = probe_desk_draw(wide, 1, 360, 200, 0, 0);
    CHECK(probe_find_border(&desk, 4, &border));
    probe_judge_anchor(&desk, &border, &calibration, nowhere, &anchor);
    probe_judge_see(&desk, &border, &calibration, NULL, 0, &see);
    CHECK(!anchor.faulty && !see.faulty && see.picture_width == 360);

    // The drags' pointer paths: steps of 40 to 120 px, through each target in turn, back where
    // they started, the same for the same seed.
    struct probe_rng rng = {7}, again = {7};
    static const int32_t targets[] = {200, -150, 200, 0};
    int32_t path[256], path_again[256];
    int count = probe_path(&rng, targets, 4, 40, 120, path, 256);
    CHECK(count > 0 && count == probe_path(&again, targets, 4, 40, 120, path_again, 256));
    CHECK(memcmp(path, path_again, (size_t)count * sizeof path[0]) == 0);
    CHECK(path[count - 1] == 0);
    int32_t at = 0, low = 0, high = 0;
    int bad_step = 0, reached = 0;
    for (int i = 0; i < count; i++) {
        int32_t step = path[i] - at;
        if (step < 0) step = -step;
        int on_target = path[i] == targets[reached];
        if (step > 120 || (step < 40 && !on_target)) bad_step++;
        if (on_target && reached < 3) reached++;
        if (path[i] < low) low = path[i];
        if (path[i] > high) high = path[i];
        at = path[i];
    }
    CHECK(bad_step == 0 && low == -150 && high == 200 && reached == 3);
    int ends = 0;
    for (int i = 0; i < 1000; i++) {
        int32_t pause = probe_rng_between(&rng, 4, 8);
        if (pause < 4 || pause > 8) ends = -1000;
        if (pause == 4 || pause == 8) ends++;
    }
    CHECK(ends > 0);
}

/** Draws the diagonal resize arrow of a captured frame with its middle at [x], [y]: 17 x 17 px. */
static void probe_desk_arrow(int32_t x, int32_t y) {
    static const char *const rows[17] = {
        "+++++++          ", "+WWWW++          ", "+WWW+++          ", "+WWW++           ", "+W++W++          ",
        "+++++W++         ", "+++ ++W++        ", "     ++W++       ", "      ++W++      ", "       ++W++     ",
        "        ++W++ +++", "         ++W+++++", "          ++W++W+", "           ++WWW+", "          +++WWW+",
        "          ++WWWW+", "          +++++++",
    };
    for (int32_t row = 0; row < 17; row++) {
        for (int32_t column = 0; column < 17; column++) {
            if (rows[row][column] == ' ') continue;
            probe_desk[(y - 8 + row) * PROBE_DESK_WIDTH + x - 8 + column] =
                rows[row][column] == 'W' ? 0xFFFFFFFFu : 0xFF808080u;
        }
    }
}

/** Paints block [block] of the size code of a picture at [inner] in [color]. */
static void probe_desk_block(struct probe_box inner, int block, uint32_t color) {
    struct probe_box box = {inner.left + PROBE_CODE_X + block * PROBE_CODE_BLOCK, inner.top + PROBE_CODE_Y,
                            inner.left + PROBE_CODE_X + (block + 1) * PROBE_CODE_BLOCK,
                            inner.top + PROBE_CODE_Y + PROBE_CODE_BLOCK};
    probe_fill_box((uint8_t *)probe_desk, PROBE_DESK_WIDTH * 4, box, color);
}

/** Judges [desk] with the pointer sent to [count] places (x, y pairs, newest first). */
static struct probe_see probe_see_sent(const struct probe_image *desk, const struct probe_calibration *calibration,
                                       const int32_t (*sent)[2], int count) {
    struct probe_border border;
    struct probe_box arrows[8];
    struct probe_see see;
    CHECK(probe_find_border(desk, 4, &border));
    for (int i = 0; i < count; i++) arrows[i] = probe_arrow_box(sent[i][0], sent[i][1], 32, 32);
    probe_judge_see(desk, &border, calibration, arrows, count, &see);
    return see;
}

/**
 * The size code with the pointer's arrow drawn into the frame. The judge is not told whether
 * the system calls the pointer shown, because a frame can carry the arrow when it says not:
 * only the places the pointer was sent to count, each alone, and only when the arrow there is
 * all that is wrong with the code.
 */
static void probe_judge_arrow_on_the_code(void) {
    struct probe_box inner = {60, 50, 360, 250};
    struct probe_calibration calibration;
    struct probe_see see;
    struct probe_image desk = probe_desk_draw(inner, 1, 300, 200, 0, 0);
    CHECK(probe_calibrate(&desk, 300, 200, &calibration) && calibration.top_left_x == 16 && calibration.top_left_y == 16);
    CHECK(probe_box_is(probe_arrow_box(100, 99, 32, 32), 84, 83, 116, 115));
    CHECK(probe_box_is(probe_arrow_box(100, 99, 64, 64), 68, 67, 132, 131));

    // The code is at 92,90 to 228,94. The arrow on its first blocks, at the sixth newest place
    // sent, as in the frame this was found in: covered, by that place.
    static const int32_t sent[7][2] = {{20, 20}, {300, 200}, {350, 240}, {400, 300}, {330, 270}, {101, 99}, {40, 120}};
    probe_desk_arrow(101, 99);
    see = probe_see_sent(&desk, &calibration, sent, 7);
    CHECK(!see.faulty && !see.unreadable && !see.other_size && see.covered == 6);
    CHECK(see.code.placed && see.code.mark_whole && see.code.wrong == 3 && see.code.replaced == 0);
    // The other places alone do not explain it, nor does no place at all.
    see = probe_see_sent(&desk, &calibration, sent, 5);
    CHECK(see.faulty && see.unreadable && !see.covered);
    see = probe_see_sent(&desk, &calibration, NULL, 0);
    CHECK(see.faulty && see.unreadable && !see.covered);
    // Near, but not over every wrong block: the pointer sent 18 px to the left of the one drawn.
    static const int32_t beside[1][2] = {{101 - 18, 99}};
    see = probe_see_sent(&desk, &calibration, beside, 1);
    CHECK(see.faulty && see.unreadable && !see.covered);

    // The same arrow, and a block far from it wrong (white for black, or neither): faulty.
    probe_desk_block(inner, 20, PROBE_CODE_ONE);
    see = probe_see_sent(&desk, &calibration, sent, 7);
    CHECK(see.faulty && !see.covered && (see.code.wrong >> 20 & 1) == 1);
    probe_desk_block(inner, 20, PROBE_GREY);
    see = probe_see_sent(&desk, &calibration, sent, 7);
    CHECK(see.faulty && see.unreadable && !see.covered);

    // Two arrows, each at a place sent: no one place explains both, so the frame is faulty.
    desk = probe_desk_draw(inner, 1, 300, 200, 0, 0);
    probe_desk_arrow(101, 99);
    probe_desk_arrow(200, 99);
    static const int32_t two[2][2] = {{101, 99}, {200, 99}};
    see = probe_see_sent(&desk, &calibration, two, 2);
    CHECK(see.faulty && !see.covered);

    // A wrong block with no arrow drawn on it, and a place sent right over it: one block drawn
    // in the other colour, or not drawn, is not what an arrow leaves.
    desk = probe_desk_draw(inner, 1, 300, 200, 0, 0);
    probe_desk_block(inner, 0, PROBE_GREY);
    static const int32_t over[1][2] = {{96, 96}};
    see = probe_see_sent(&desk, &calibration, over, 1);
    CHECK(see.faulty && see.unreadable && !see.covered && see.code.replaced == 1);
    // Nor is half a block, with a place sent right over it but no arrow there.
    desk = probe_desk_draw(inner, 1, 300, 200, 0, 0);
    struct probe_box half = {92, 92, 96, 94};
    probe_fill_box((uint8_t *)probe_desk, PROBE_DESK_WIDTH * 4, half, PROBE_GREY);
    static const int32_t under[1][2] = {{94, 100}};
    see = probe_see_sent(&desk, &calibration, under, 1);
    CHECK(see.faulty && see.unreadable && !see.covered && see.code.wrong == 1 && see.code.replaced == 0);

    // A picture 20 px wider than the window, with the arrow on its first blocks: the width's
    // blocks are wrong beyond the arrow.
    struct probe_box smaller = {60, 50, 340, 250};
    desk = probe_desk_draw(smaller, 1, 300, 200, 0, 0);
    probe_desk_arrow(101, 99);
    see = probe_see_sent(&desk, &calibration, sent, 7);
    CHECK(see.faulty && see.unreadable && !see.covered);
    // And 1 px wider, which the last block of the width says, with the pointer sent near that
    // block but its arrow below it.
    struct probe_box narrower = {60, 50, 359, 250};
    desk = probe_desk_draw(narrower, 1, 300, 200, 0, 0);
    probe_desk_arrow(164, 104);
    static const int32_t below[1][2] = {{164, 104}};
    see = probe_see_sent(&desk, &calibration, below, 1);
    CHECK(see.faulty && see.other_size && !see.covered);

    // An arrow wide enough to cut the top-left marker, by which the code is found, leaves the
    // code itself right.
    desk = probe_desk_draw(inner, 1, 300, 200, 0, 0);
    struct probe_box cut = {80, 64, 100, 80};
    probe_fill_box((uint8_t *)probe_desk, PROBE_DESK_WIDTH * 4, cut, 0xFFFFFFFFu);
    static const int32_t on_mark[1][2] = {{90, 72}};
    see = probe_see_sent(&desk, &calibration, on_mark, 1);
    CHECK(!see.faulty && see.covered == 1 && !see.code.mark_whole && see.code.wrong == 0);
    see = probe_see_sent(&desk, &calibration, NULL, 0);
    CHECK(see.faulty && see.unreadable);

    // A picture that slid with its marker cut by the edge is not explained by an arrow there.
    struct probe_box shrunk = {80, 50, 360, 250};
    desk = probe_desk_draw(shrunk, 1, 280, 200, -20, 0);
    static const int32_t on_edge[1][2] = {{92, 72}};
    see = probe_see_sent(&desk, &calibration, on_edge, 1);
    CHECK(see.faulty && see.unreadable && !see.covered && !see.code.placed);

    // A frame that reads right is judged as such wherever the pointer was sent.
    desk = probe_desk_draw(inner, 1, 300, 200, 0, 0);
    see = probe_see_sent(&desk, &calibration, sent, 7);
    CHECK(!see.faulty && !see.covered && see.picture_width == 300 && see.picture_height == 200);
}
// probe judge checks end

// ---------------------------------------------------------------------------
// UI Automation (NFR-8, NFR-13 criterion 7)
// ---------------------------------------------------------------------------

static struct dxc_element uia_element(int32_t id, int32_t parent, int32_t role, const char *label,
                                      float x, float y, int32_t states, int32_t actions) {
    struct dxc_element el;
    memset(&el, 0, sizeof el);
    el.role = role;
    el.x = x;
    el.y = y;
    el.width = 80;
    el.height = 24;
    strncpy_s(el.label, sizeof el.label, label, _TRUNCATE);
    el.id = id;
    el.parent_id = parent;
    el.states = states;
    el.actions = actions;
    el.active_option_id = -1;
    el.row_count = el.row_index = -1;
    return el;
}

// The list becomes the tree its parent ids describe; an element whose parent is not in the list
// is directly in the window, and siblings keep the list's order.
static void nfr8_uia_parent_ids_make_the_tree(void) {
    struct dxc_element els[5];
    els[0] = uia_element(10, -1, DXC_ROLE_GROUP, "group", 0, 0, DXC_STATE_ENABLED, 0);
    els[1] = uia_element(11, 10, DXC_ROLE_BUTTON, "one", 0, 0, DXC_STATE_ENABLED, DXC_ACTION_PRESS);
    els[2] = uia_element(12, 10, DXC_ROLE_TEXT, "two", 0, 30, DXC_STATE_ENABLED, 0);
    els[3] = uia_element(13, -1, DXC_ROLE_BUTTON, "three", 0, 60, DXC_STATE_ENABLED, DXC_ACTION_PRESS);
    els[4] = uia_element(14, 99, DXC_ROLE_TEXT, "orphan", 0, 90, DXC_STATE_ENABLED, 0);
    struct dxc_uia_links links[5];
    dxc_uia_link(els, 5, links);
    CHECK(links[0].parent == -1 && links[0].first_child == 1 && links[0].last_child == 2);
    CHECK(links[1].parent == 0 && links[1].previous == -1 && links[1].next == 2);
    CHECK(links[2].parent == 0 && links[2].previous == 1 && links[2].next == -1);
    CHECK(links[0].next == 3 && links[3].previous == 0 && links[3].next == 4);
    CHECK(links[4].parent == -1 && links[4].previous == 3 && links[4].next == -1);
    CHECK(links[1].first_child == -1 && links[1].last_child == -1);
    CHECK(dxc_uia_first_root(links, 5) == 0);
    CHECK(dxc_uia_last_root(links, 5) == 4);
}

// Which patterns each kind of control offers.
static void nfr8_uia_each_control_offers_its_patterns(void) {
    struct dxc_element button = uia_element(1, -1, DXC_ROLE_BUTTON, "b", 0, 0, DXC_STATE_ENABLED, DXC_ACTION_PRESS);
    CHECK(dxc_uia_patterns(&button) == DXC_UIA_INVOKE);
    struct dxc_element check = uia_element(2, -1, DXC_ROLE_CHECKBOX, "c", 0, 0,
                                           DXC_STATE_ENABLED | DXC_STATE_CHECKABLE, DXC_ACTION_PRESS);
    CHECK(dxc_uia_patterns(&check) == DXC_UIA_TOGGLE);
    struct dxc_element field = uia_element(3, -1, DXC_ROLE_FIELD, "f", 0, 0,
                                           DXC_STATE_ENABLED | DXC_STATE_EDITABLE, DXC_ACTION_SET_VALUE);
    CHECK(dxc_uia_patterns(&field) == DXC_UIA_VALUE);
    CHECK(dxc_uia_value_settable(&field));
    struct dxc_element shown = uia_element(4, -1, DXC_ROLE_FIELD, "r", 0, 0,
                                           DXC_STATE_ENABLED | DXC_STATE_READ_ONLY, 0);
    CHECK(dxc_uia_patterns(&shown) == DXC_UIA_VALUE);
    CHECK(!dxc_uia_value_settable(&shown));
    struct dxc_element slider = uia_element(5, -1, DXC_ROLE_SLIDER, "s", 0, 0, DXC_STATE_ENABLED,
                                            DXC_ACTION_SET_VALUE | DXC_ACTION_INCREMENT | DXC_ACTION_DECREMENT);
    slider.flags = DXC_ELEMENT_HAS_RANGE | DXC_ELEMENT_HAS_VALUE;
    CHECK(dxc_uia_patterns(&slider) == DXC_UIA_RANGE_VALUE);
    struct dxc_element tab = uia_element(6, -1, DXC_ROLE_TAB, "t", 0, 0,
                                         DXC_STATE_ENABLED | DXC_STATE_SELECTED, DXC_ACTION_PRESS);
    CHECK(dxc_uia_patterns(&tab) == (DXC_UIA_INVOKE | DXC_UIA_SELECTION_ITEM));
    struct dxc_element row = uia_element(7, -1, DXC_ROLE_OUTLINE_ROW, "o", 0, 0,
                                         DXC_STATE_ENABLED | DXC_STATE_EXPANDABLE, DXC_ACTION_PRESS);
    CHECK(dxc_uia_patterns(&row) == (DXC_UIA_INVOKE | DXC_UIA_SELECTION_ITEM | DXC_UIA_EXPAND_COLLAPSE));
    struct dxc_element text = uia_element(8, -1, DXC_ROLE_TEXT, "x", 0, 0, DXC_STATE_ENABLED, 0);
    CHECK(dxc_uia_patterns(&text) == 0);
    // A disabled field is not one a reader may write into.
    field.states &= ~DXC_STATE_ENABLED;
    CHECK(!dxc_uia_value_settable(&field));
}

static void nfr8_uia_states_read_as_uia_states(void) {
    CHECK(dxc_uia_toggle_state(DXC_STATE_CHECKABLE) == DXC_UIA_TOGGLE_OFF);
    CHECK(dxc_uia_toggle_state(DXC_STATE_CHECKABLE | DXC_STATE_CHECKED) == DXC_UIA_TOGGLE_ON);
    CHECK(dxc_uia_toggle_state(DXC_STATE_CHECKABLE | DXC_STATE_MIXED | DXC_STATE_CHECKED) ==
          DXC_UIA_TOGGLE_INDETERMINATE);
    CHECK(dxc_uia_expand_state(0) == DXC_UIA_LEAF);
    CHECK(dxc_uia_expand_state(DXC_STATE_EXPANDABLE) == DXC_UIA_COLLAPSED);
    CHECK(dxc_uia_expand_state(DXC_STATE_EXPANDABLE | DXC_STATE_EXPANDED) == DXC_UIA_EXPANDED);
    // The SDK's own numbers, which the rules repeat so they compile without it.
    int sdk[4];
    dxc_test_uia_sdk_numbers(sdk);
    CHECK(DXC_UIA_TOGGLE_ON == sdk[0] && DXC_UIA_TOGGLE_INDETERMINATE == sdk[1]);
    CHECK(DXC_UIA_EXPANDED == sdk[2] && DXC_UIA_LEAF == sdk[3]);
}

// #419: a combobox points at the option whose id it gives, while focus stays in the field. The
// option offers SelectionItem, so the window can raise ElementSelected on it, and the combobox
// opens and closes.
static void issue419_uia_the_combobox_gives_the_active_option_by_id(void) {
    struct dxc_element els[5];
    els[0] = uia_element(1, -1, DXC_ROLE_COMBO_BOX, "Fruit", 0, 0,
                         DXC_STATE_ENABLED | DXC_STATE_FOCUSED | DXC_STATE_EXPANDABLE | DXC_STATE_EXPANDED,
                         DXC_ACTION_PRESS);
    // Editable: its value is what was typed, which is another option's name here.
    strncpy_s(els[0].value, sizeof els[0].value, "Apple", _TRUNCATE);
    els[0].flags = DXC_ELEMENT_HAS_VALUE;
    els[0].active_option_id = 5;
    els[1] = uia_element(2, -1, DXC_ROLE_LIST, "", 0, 30, DXC_STATE_ENABLED, 0);
    els[2] = uia_element(3, 2, DXC_ROLE_LIST_ITEM, "Apple", 0, 30, DXC_STATE_ENABLED, DXC_ACTION_PRESS);
    els[3] = uia_element(4, 2, DXC_ROLE_LIST_ITEM, "Banana", 0, 60, DXC_STATE_ENABLED, DXC_ACTION_PRESS);
    els[4] = uia_element(5, 2, DXC_ROLE_LIST_ITEM, "Banana", 0, 90, DXC_STATE_ENABLED | DXC_STATE_SELECTED,
                         DXC_ACTION_PRESS);
    CHECK(dxc_uia_active_option(els, 5, 0) == 4);
    els[0].active_option_id = 4;
    CHECK(dxc_uia_active_option(els, 5, 0) == 3);
    CHECK(dxc_uia_patterns(&els[3]) & DXC_UIA_SELECTION_ITEM);
    CHECK(dxc_uia_patterns(&els[0]) & DXC_UIA_EXPAND_COLLAPSE);
    CHECK(dxc_uia_expand_state(els[0].states) == DXC_UIA_EXPANDED);
    // Only a combobox points, and only at an option.
    CHECK(dxc_uia_active_option(els, 5, 1) == -1);
    els[0].active_option_id = 2;
    CHECK(dxc_uia_active_option(els, 5, 0) == -1);
    els[0].active_option_id = 99;
    CHECK(dxc_uia_active_option(els, 5, 0) == -1);
    els[0].active_option_id = -1;
    CHECK(dxc_uia_active_option(els, 5, 0) == -1);
}

static const struct dxc_element *uia_test_element(const void *elements, int32_t index) {
    return &((const struct dxc_element *)elements)[index];
}

// A list says how many rows it has as a grid, and a row which one it is of how many, by the
// nearest counted list around it.
static void nfr8_uia_a_list_and_its_rows_give_the_count(void) {
    struct dxc_element els[6];
    els[0] = uia_element(1, -1, DXC_ROLE_LIST, "Files", 0, 0, DXC_STATE_ENABLED, 0);
    els[0].row_count = 1000;
    els[1] = uia_element(2, 1, DXC_ROLE_GROUP, "", 0, 0, DXC_STATE_ENABLED, 0);
    els[2] = uia_element(3, 2, DXC_ROLE_LIST_ITEM, "f500", 0, 0, DXC_STATE_ENABLED, 0);
    els[2].row_index = 500;
    els[3] = uia_element(4, 1, DXC_ROLE_LIST_ITEM, "past the end", 0, 0, DXC_STATE_ENABLED, 0);
    els[3].row_index = 1000;
    els[4] = uia_element(5, -1, DXC_ROLE_LIST, "Unknown", 0, 0, DXC_STATE_ENABLED, 0);
    els[5] = uia_element(6, 5, DXC_ROLE_LIST_ITEM, "u", 0, 0, DXC_STATE_ENABLED, 0);
    els[5].row_index = 0;
    struct dxc_uia_links links[6];
    dxc_uia_link(els, 6, links);
    CHECK(dxc_uia_patterns(&els[0]) & DXC_UIA_GRID);
    CHECK(!(dxc_uia_patterns(&els[4]) & DXC_UIA_GRID));
    CHECK(dxc_uia_set_size(uia_test_element, els, links, 2) == 1000);
    CHECK(dxc_uia_set_size(uia_test_element, els, links, 0) == -1);
    CHECK(dxc_uia_set_size(uia_test_element, els, links, 3) == -1);
    CHECK(dxc_uia_set_size(uia_test_element, els, links, 5) == -1);
    CHECK(dxc_uia_row(uia_test_element, els, links, 6, 0, 500) == 2);
    CHECK(dxc_uia_row(uia_test_element, els, links, 6, 0, 0) == -1);
}

// Expand and Collapse use the control's own action, then a press that would change the state.
static void nfr8_uia_expand_and_collapse_become_actions(void) {
    struct dxc_element row = uia_element(1, -1, DXC_ROLE_OUTLINE_ROW, "r", 0, 0,
                                         DXC_STATE_ENABLED | DXC_STATE_EXPANDABLE, DXC_ACTION_PRESS);
    CHECK(dxc_uia_expand_action(&row, 1) == DXC_ACTION_PRESS);
    CHECK(dxc_uia_expand_action(&row, 0) == 0);
    row.states |= DXC_STATE_EXPANDED;
    CHECK(dxc_uia_expand_action(&row, 1) == 0);
    CHECK(dxc_uia_expand_action(&row, 0) == DXC_ACTION_PRESS);
    row.actions = DXC_ACTION_EXPAND | DXC_ACTION_COLLAPSE;
    CHECK(dxc_uia_expand_action(&row, 0) == DXC_ACTION_COLLAPSE);
    CHECK(dxc_uia_expand_action(&row, 1) == DXC_ACTION_EXPAND);
    struct dxc_element plain = uia_element(2, -1, DXC_ROLE_BUTTON, "p", 0, 0, DXC_STATE_ENABLED, DXC_ACTION_PRESS);
    CHECK(dxc_uia_expand_action(&plain, 1) == 0);
}

// An element keeps its runtime id across pushes by its scene id; one without keeps it apart.
static void nfr8_uia_runtime_ids_follow_the_scene_id(void) {
    struct dxc_element el = uia_element(5, -1, DXC_ROLE_BUTTON, "b", 0, 0, DXC_STATE_ENABLED, 0);
    CHECK(dxc_uia_runtime_key(&el, 0) == 6);
    CHECK(dxc_uia_runtime_key(&el, 9) == 6);
    el.id = -1;
    CHECK(dxc_uia_runtime_key(&el, 3) == 0x40000003);
    el.id = 0;
    CHECK(dxc_uia_runtime_key(&el, 3) != 0);
}

static void nfr8_uia_focus_and_hit_test(void) {
    struct dxc_element els[3];
    els[0] = uia_element(1, -1, DXC_ROLE_GROUP, "g", 0, 0, DXC_STATE_ENABLED, 0);
    els[0].width = 200;
    els[0].height = 200;
    els[1] = uia_element(2, 1, DXC_ROLE_BUTTON, "b", 10, 10, DXC_STATE_ENABLED, DXC_ACTION_PRESS);
    els[2] = uia_element(3, 1, DXC_ROLE_FIELD, "f", 10, 50, DXC_STATE_ENABLED | DXC_STATE_FOCUSED, 0);
    CHECK(dxc_uia_focused(els, 3) == 2);
    CHECK(dxc_uia_hit(els, 3, 15, 15) == 1);
    CHECK(dxc_uia_hit(els, 3, 150, 150) == 0);
    CHECK(dxc_uia_hit(els, 3, 500, 5) == -1);
    els[2].states = DXC_STATE_ENABLED;
    CHECK(dxc_uia_focused(els, 3) == -1);
}

// A reader finds the button by its type and name and invokes it, toggles the checkbox, writes
// into the field and the slider, and moves focus; each request reaches the window's queue as an
// accessibility action naming the element and the action, and a new value is read beside it.
static void nfr8_uia_reader_requests_reach_the_scene(void) {
    if (!real_windows_ok) { printf("skip: nfr8_uia_reader_requests_reach_the_scene\n"); return; }
    struct dxc_native_window window;
    memset(&window, 0, sizeof window);
    if (!open_test_window(&window, "uia")) return;
    dxc_native_window_select(window.window);

    struct dxc_element els[10];
    els[0] = uia_element(7, -1, DXC_ROLE_BUTTON, "Save", 10, 10, DXC_STATE_ENABLED | DXC_STATE_FOCUSABLE,
                         DXC_ACTION_PRESS | DXC_ACTION_FOCUS);
    strncpy_s(els[0].hint, sizeof els[0].hint, "Saves the file", _TRUNCATE);
    els[0].flags = DXC_ELEMENT_HAS_HINT;
    els[1] = uia_element(8, -1, DXC_ROLE_CHECKBOX, "Wrap", 10, 40,
                         DXC_STATE_ENABLED | DXC_STATE_CHECKABLE | DXC_STATE_CHECKED, DXC_ACTION_PRESS);
    els[2] = uia_element(9, -1, DXC_ROLE_FIELD, "Name", 10, 70,
                         DXC_STATE_ENABLED | DXC_STATE_FOCUSABLE | DXC_STATE_EDITABLE,
                         DXC_ACTION_SET_VALUE | DXC_ACTION_FOCUS);
    strncpy_s(els[2].value, sizeof els[2].value, "draft", _TRUNCATE);
    els[2].flags = DXC_ELEMENT_HAS_VALUE;
    els[3] = uia_element(10, -1, DXC_ROLE_GROUP, "Details", 100, 10, DXC_STATE_ENABLED, 0);
    els[3].width = 200;
    els[3].height = 100;
    els[4] = uia_element(11, 10, DXC_ROLE_TEXT, "Inside", 110, 20, DXC_STATE_ENABLED, 0);
    els[5] = uia_element(12, -1, DXC_ROLE_BUTTON, "Delete", 10, 100, 0, DXC_ACTION_PRESS);
    els[6] = uia_element(13, 10, DXC_ROLE_FIELD, "Focused", 110, 50,
                         DXC_STATE_ENABLED | DXC_STATE_FOCUSABLE | DXC_STATE_FOCUSED | DXC_STATE_EDITABLE,
                         DXC_ACTION_SET_VALUE);
    els[7] = uia_element(15, -1, DXC_ROLE_SLIDER, "Volume", 10, 130, DXC_STATE_ENABLED,
                         DXC_ACTION_SET_VALUE | DXC_ACTION_INCREMENT | DXC_ACTION_DECREMENT);
    els[7].flags = DXC_ELEMENT_HAS_RANGE;
    els[7].range_min = 0;
    els[7].range_max = 1;
    els[7].range_value = 0.5f;
    // A list of 1,000 rows of which one is built, inside Details.
    els[8] = uia_element(16, 10, DXC_ROLE_LIST, "Files", 110, 70, DXC_STATE_ENABLED, 0);
    els[8].row_count = 1000;
    els[9] = uia_element(17, 16, DXC_ROLE_LIST_ITEM, "f500", 110, 70, DXC_STATE_ENABLED, 0);
    els[9].row_index = 500;
    dxc_native_set_accessibility(els, 10, window.window);
    pump_all();

    struct uia_probe probe;
    memset(&probe, 0, sizeof probe);
    probe.window = (HWND)window.window;
    probe.invoke = probe.toggle = probe.set_value = probe.set_range = probe.set_focus = E_FAIL;
    HANDLE thread = CreateThread(NULL, 0, dxc_test_uia_client, &probe, 0, NULL);
    CHECK(thread != NULL);
    ULONGLONG deadline = GetTickCount64() + 20000;
    while (thread != NULL && InterlockedCompareExchange(&probe.done, 0, 0) == 0 && GetTickCount64() < deadline) {
        dxc_native_window_select(window.window);
        dxc_native_pump(0.01);
    }
    CHECK(InterlockedCompareExchange(&probe.done, 0, 0) == 1);
    if (thread != NULL) {
        WaitForSingleObject(thread, 5000);
        CloseHandle(thread);
    }

    CHECK(probe.found_button);
    CHECK(probe.button_enabled);
    CHECK(probe.help_ok);
    CHECK(probe.invoke == S_OK);
    CHECK(!probe.disabled_enabled);
    CHECK(probe.disabled_refused);
    CHECK(probe.toggle_was_on);
    CHECK(probe.toggle == S_OK);
    CHECK(!probe.field_read_only);
    CHECK(probe.set_value == S_OK);
    CHECK(probe.set_focus == S_OK);
    CHECK(probe.range_value == 0.5 && probe.range_max == 1.0);
    CHECK(probe.set_range == S_OK);
    CHECK(!probe.has_invoke_on_text);
    CHECK(probe.nested_parent_ok);
    // Save, Wrap, Name, Details, Delete and Volume; Inside and Focused are in Details.
    CHECK(probe.root_children == 6);
    CHECK(probe.focused_ok);
    CHECK(probe.list_rows == 1000);
    CHECK(probe.list_built_row_ok);
    CHECK(probe.list_unbuilt_row_empty);
    CHECK(probe.item_position == 501 && probe.item_set_size == 1000);

    // What the scene is asked, in the order the reader asked it. UI Automation itself also
    // focuses an element before it invokes it or sets its value, where the element can take
    // focus (7 and 9 here, not 8 or 15): those focus requests are passed on as they come
    // (runs 44949827173, 44971132673: focus 7 before its press, focus 9 before its new
    // value), so they are counted apart from the order of the reader's own requests.
    int32_t expected_ids[] = {7, 8, 9, 15};
    int32_t expected_actions[] = {DXC_ACTION_PRESS, DXC_ACTION_PRESS, DXC_ACTION_SET_VALUE, DXC_ACTION_SET_VALUE};
    int seen = 0;
    int focus_on_9 = 0;
    int focus_elsewhere = 0;
    char argument[512];
    dxc_native_window_select(window.window);
    struct dxc_event event;
    while (dxc_native_poll_event(&event) != 0) {
        if (event.kind != DXC_EVENT_ACCESSIBILITY_ACTION) continue;
        if (event.code_point == DXC_ACTION_FOCUS) {
            if (event.key_code == 9) focus_on_9++;
            else if (event.key_code != 7) focus_elsewhere++;
            continue;
        }
        if (seen < 4) {
            CHECK(event.key_code == expected_ids[seen]);
            CHECK(event.code_point == expected_actions[seen]);
        }
        if (event.code_point == DXC_ACTION_SET_VALUE) {
            // Too small first: nothing is taken, and the answer is the room it needs. One
            // byte is too small for either value ("0.75" is exactly four).
            int32_t needed = dxc_native_take_accessibility_argument(argument, 1);
            CHECK(needed > 1);
            int32_t length = dxc_native_take_accessibility_argument(argument, (int32_t)sizeof argument - 1);
            CHECK(length == needed);
            if (length >= 0) argument[length] = 0;
            if (event.key_code == 9) {
                CHECK(strncmp(argument, "\xed\x95\x9c\xea\xb8\x80 and more", 13) == 0);
                CHECK(length > DXC_TEXT_BYTES);
            } else {
                CHECK(strcmp(argument, "0.75") == 0);
            }
        }
        seen++;
    }
    CHECK(seen == 4);
    // The reader's own SetFocus on the field, at least, and none for an element that cannot
    // take focus.
    CHECK(focus_on_9 >= 1);
    CHECK(focus_elsewhere == 0);
    CHECK(dxc_native_take_accessibility_argument(argument, (int32_t)sizeof argument) == -1);

    dxc_native_window_destroy(window.window);
    pump_all();
    dxc_native_window_release(window.window);
}

// FR-96: a window that cannot be seen says so (it reports state only; a desktop player keeps
// playing while hidden or minimised). Minimised or behind a locked session is hidden; WINDOW_HIDDEN comes
// when the first of the two begins and WINDOW_SHOWN when the last ends, with what still hides
// the window in key_code. The lock is the message WTSRegisterSessionNotification delivers, sent
// here directly since a runner cannot lock its own session.
static int visibility_events(struct dxc_native_window *window, int32_t *kinds, int32_t *reasons, int room) {
    int count = 0;
    struct dxc_event event;
    pump_all();
    dxc_native_window_select(window->window);
    while (dxc_native_poll_event(&event)) {
        if (event.kind != DXC_EVENT_WINDOW_HIDDEN && event.kind != DXC_EVENT_WINDOW_SHOWN) continue;
        if (count < room) {
            kinds[count] = event.kind;
            reasons[count] = event.key_code;
        }
        count++;
    }
    return count;
}

static void fr96_minimise_and_session_lock_hide_the_window(void) {
    if (!real_windows_ok) { printf("skip: fr96_minimise_and_session_lock_hide_the_window\n"); return; }
    struct dxc_native_window w;
    memset(&w, 0, sizeof w);
    if (!open_test_window(&w, "visibility")) return;
    HWND hwnd = (HWND)w.window;
    int32_t kinds[4];
    int32_t reasons[4];
    ShowWindow(hwnd, SW_SHOWNORMAL);
    (void)visibility_events(&w, kinds, reasons, 4);

    // Minimised, then restored.
    ShowWindow(hwnd, SW_MINIMIZE);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 1);
    CHECK(kinds[0] == DXC_EVENT_WINDOW_HIDDEN && reasons[0] == DXC_HIDDEN_MINIMISED);
    // Minimised again: already hidden, nothing new.
    ShowWindow(hwnd, SW_MINIMIZE);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 0);
    ShowWindow(hwnd, SW_RESTORE);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 1);
    CHECK(kinds[0] == DXC_EVENT_WINDOW_SHOWN && reasons[0] == 0);

    // Minimised, then maximised: shown too.
    ShowWindow(hwnd, SW_MINIMIZE);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 1);
    ShowWindow(hwnd, SW_MAXIMIZE);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 1);
    CHECK(kinds[0] == DXC_EVENT_WINDOW_SHOWN);
    ShowWindow(hwnd, SW_RESTORE);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 0);

    // The session locked and unlocked.
    SendMessageW(hwnd, WM_WTSSESSION_CHANGE, WTS_SESSION_LOCK, 0);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 1);
    CHECK(kinds[0] == DXC_EVENT_WINDOW_HIDDEN && reasons[0] == DXC_HIDDEN_SESSION_LOCKED);
    SendMessageW(hwnd, WM_WTSSESSION_CHANGE, WTS_SESSION_UNLOCK, 0);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 1);
    CHECK(kinds[0] == DXC_EVENT_WINDOW_SHOWN && reasons[0] == 0);

    // Locked while minimised: shown only once both are over.
    ShowWindow(hwnd, SW_MINIMIZE);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 1);
    SendMessageW(hwnd, WM_WTSSESSION_CHANGE, WTS_SESSION_LOCK, 0);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 0);
    SendMessageW(hwnd, WM_WTSSESSION_CHANGE, WTS_SESSION_UNLOCK, 0);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 0);
    ShowWindow(hwnd, SW_RESTORE);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 1);
    CHECK(kinds[0] == DXC_EVENT_WINDOW_SHOWN);

    // Any other session change says nothing about whether the window can be seen.
    SendMessageW(hwnd, WM_WTSSESSION_CHANGE, WTS_CONSOLE_CONNECT, 0);
    CHECK(visibility_events(&w, kinds, reasons, 4) == 0);

    dxc_native_window_destroy(w.window);
    pump_all();
    dxc_native_window_release(w.window);
}

// #283 (FR-47.1): dxc_native_set_cursor_id, which both Windows windows call with common's
// CursorShape.win32Idc, sets the system cursor of that number and keeps it for WM_SETCURSOR over
// the client area; 0 (CursorShape.None) hides the pointer and keeps it hidden. The numbers are
// every IDC_* the table names (Win32Idc in common).
static void fr47_1_cursor_id_sets_the_system_cursor(void) {
    if (!real_windows_ok) { printf("skip: fr47_1_cursor_id_sets_the_system_cursor\n"); return; }
    struct dxc_native_window w;
    memset(&w, 0, sizeof w);
    if (!open_test_window(&w, "cursor")) return;
    HWND hwnd = (HWND)w.window;
    LPARAM over_client = MAKELPARAM(HTCLIENT, WM_MOUSEMOVE);
    static const int32_t ids[] = {
        32512 /* ARROW */, 32513 /* IBEAM */, 32514 /* WAIT */, 32515 /* CROSS */,
        32642 /* SIZENWSE */, 32643 /* SIZENESW */, 32644 /* SIZEWE */, 32645 /* SIZENS */,
        32646 /* SIZEALL */, 32648 /* NO */, 32649 /* HAND */, 32650 /* APPSTARTING */,
        32651 /* HELP */,
    };
    for (size_t i = 0; i < sizeof ids / sizeof ids[0]; i++) {
        HCURSOR system = LoadCursorW(NULL, MAKEINTRESOURCEW(ids[i]));
        CHECK(system != NULL);
        SetCursor(NULL);
        dxc_native_set_cursor_id(ids[i]);
        CHECK(GetCursor() == system);
        // Put back by the window whenever the pointer is over the client area.
        SetCursor(NULL);
        SendMessageW(hwnd, WM_SETCURSOR, (WPARAM)hwnd, over_client);
        CHECK(GetCursor() == system);
    }
    HCURSOR hand = LoadCursorW(NULL, MAKEINTRESOURCEW(32649));
    dxc_native_set_cursor_id(0);
    CHECK(GetCursor() == NULL);
    SetCursor(hand);
    SendMessageW(hwnd, WM_SETCURSOR, (WPARAM)hwnd, over_client);
    CHECK(GetCursor() == NULL);
    // The next shape shows the pointer again.
    dxc_native_set_cursor_id(32649);
    CHECK(GetCursor() == hand);
    // The older six-shape call still lands on its cursors.
    dxc_native_set_cursor(2);
    CHECK(GetCursor() == LoadCursorW(NULL, MAKEINTRESOURCEW(32513)));
    dxc_native_set_cursor(99);
    CHECK(GetCursor() == LoadCursorW(NULL, MAKEINTRESOURCEW(32512)));
    dxc_native_window_destroy(w.window);
    pump_all();
    dxc_native_window_release(w.window);
}

// #401: what a DirectManipulation viewport's status changes and content updates become
// (win32_pan.h), fed as the viewport reports them. A pan record is (kind, x, y).
struct pan_record { int32_t kind; float x, y; };

struct pan_run {
    struct dxc_pan pan;
    int32_t status;
    struct pan_record records[32];
    int count;
};

static void pan_status(struct pan_run *run, int32_t current) {
    int32_t kinds[2];
    int32_t written = dxc_pan_status(&run->pan, run->status, current, kinds);
    for (int32_t index = 0; index < written; index++) {
        struct pan_record record = {kinds[index], 0.0f, 0.0f};
        run->records[run->count++] = record;
    }
    run->status = current;
}

static void pan_content(struct pan_run *run, float tx, float ty) {
    float x = 0.0f, y = 0.0f;
    int32_t kind = dxc_pan_content(&run->pan, tx, ty, &x, &y);
    if (kind != 0) {
        struct pan_record record = {kind, x, y};
        run->records[run->count++] = record;
    }
}

static void pan_begin(struct pan_run *run) {
    memset(run, 0, sizeof *run);
    run->status = DXC_DM_READY;
}

static int pan_is(const struct pan_run *run, const struct pan_record *expected, int count) {
    if (run->count != count) return 0;
    for (int index = 0; index < count; index++) {
        if (run->records[index].kind != expected[index].kind || run->records[index].x != expected[index].x ||
            run->records[index].y != expected[index].y) {
            return 0;
        }
    }
    return 1;
}

static void trackpad_pan_from_direct_manipulation(void) {
    const struct pan_record start = {DXC_PAN_START, 0.0f, 0.0f};
    const struct pan_record end = {DXC_PAN_END, 0.0f, 0.0f};
    const struct pan_record move = {DXC_PAN_MOVE, 0.0f, 40.0f};
    struct pan_run run;

    CHECK(DXC_DM_BUILDING == 0 && DXC_DM_ENABLED == 1 && DXC_DM_DISABLED == 2 && DXC_DM_RUNNING == 3);
    CHECK(DXC_DM_INERTIA == 4 && DXC_DM_READY == 5 && DXC_DM_SUSPENDED == 6);

    // READY -> RUNNING, the content follows the fingers up 40 pixels three times, RUNNING -> READY.
    // The content moving up asks for what is below: a positive y, the sign of SCROLL.
    pan_begin(&run);
    pan_status(&run, DXC_DM_RUNNING);
    pan_content(&run, 0.0f, -40.0f);
    pan_content(&run, 0.0f, -80.0f);
    pan_content(&run, 0.0f, -120.0f);
    pan_status(&run, DXC_DM_READY);
    {
        const struct pan_record expected[] = {start, move, move, move, end};
        CHECK(pan_is(&run, expected, 5));
    }
    // The reset to the start after READY (ZoomToRect) updates the content too: nothing.
    pan_content(&run, 0.0f, 0.0f);
    CHECK(run.count == 5);

    // RUNNING -> INERTIA lifts; the inertia's updates and INERTIA -> READY send nothing.
    pan_begin(&run);
    pan_status(&run, DXC_DM_RUNNING);
    pan_content(&run, 0.0f, -40.0f);
    pan_status(&run, DXC_DM_INERTIA);
    pan_content(&run, 0.0f, -60.0f);
    pan_content(&run, 0.0f, -70.0f);
    pan_status(&run, DXC_DM_READY);
    {
        const struct pan_record expected[] = {start, move, end};
        CHECK(pan_is(&run, expected, 3));
    }

    // RUNNING -> SUSPENDED, and RUNNING -> ENABLED or DISABLED, end the pan.
    const int32_t enders[] = {DXC_DM_SUSPENDED, DXC_DM_ENABLED, DXC_DM_DISABLED};
    for (int index = 0; index < 3; index++) {
        pan_begin(&run);
        pan_status(&run, DXC_DM_RUNNING);
        pan_status(&run, enders[index]);
        const struct pan_record expected[] = {start, end};
        CHECK(pan_is(&run, expected, 2));
    }

    // An update that does not move sends nothing; RUNNING heard twice starts once.
    pan_begin(&run);
    pan_status(&run, DXC_DM_RUNNING);
    pan_status(&run, DXC_DM_RUNNING);
    pan_content(&run, 0.0f, 0.0f);
    pan_content(&run, 0.0f, -40.0f);
    pan_content(&run, 0.0f, -40.0f);
    {
        const struct pan_record expected[] = {start, move};
        CHECK(pan_is(&run, expected, 2));
    }

    // INERTIA -> RUNNING: the fingers came back down, a new pan.
    pan_begin(&run);
    pan_status(&run, DXC_DM_RUNNING);
    pan_status(&run, DXC_DM_INERTIA);
    pan_status(&run, DXC_DM_RUNNING);
    {
        const struct pan_record expected[] = {start, end, start};
        CHECK(pan_is(&run, expected, 3));
    }

    // A horizontal pan: the content moving left asks for what is to the right.
    pan_begin(&run);
    pan_status(&run, DXC_DM_RUNNING);
    pan_content(&run, -25.0f, 0.0f);
    {
        const struct pan_record expected[] = {start, {DXC_PAN_MOVE, 25.0f, 0.0f}};
        CHECK(pan_is(&run, expected, 2));
    }

    // The four gestures of docs/trackpad-pan.md ("Parity"); common's WindowParityTest runs the
    // same four through appKitScroll and expects these records.
    // 1. Down, move 3 x 40, lift: above.
    // 2. Down, rest, lift with no move.
    pan_begin(&run);
    pan_status(&run, DXC_DM_RUNNING);
    pan_content(&run, 0.0f, 0.0f);
    pan_status(&run, DXC_DM_READY);
    {
        const struct pan_record expected[] = {start, end};
        CHECK(pan_is(&run, expected, 2));
    }
    // 3. Down, move, lift, momentum.
    pan_begin(&run);
    pan_status(&run, DXC_DM_RUNNING);
    pan_content(&run, 0.0f, -40.0f);
    pan_status(&run, DXC_DM_INERTIA);
    pan_content(&run, 0.0f, -65.0f);
    pan_status(&run, DXC_DM_READY);
    {
        const struct pan_record expected[] = {start, move, end};
        CHECK(pan_is(&run, expected, 3));
    }
    // 4. Two gestures in a row, the content reset between them.
    pan_begin(&run);
    pan_status(&run, DXC_DM_RUNNING);
    pan_content(&run, 0.0f, -40.0f);
    pan_status(&run, DXC_DM_READY);
    pan_content(&run, 0.0f, 0.0f);
    pan_status(&run, DXC_DM_RUNNING);
    pan_content(&run, 0.0f, -40.0f);
    pan_status(&run, DXC_DM_READY);
    {
        const struct pan_record expected[] = {start, move, end, start, move, end};
        CHECK(pan_is(&run, expected, 6));
    }
}

int main(int argc, char **argv) {
    ext_win_13_toasts_wake_the_registered_callback();
    resize_decisions();
    route_tests();
    resize_predraw_decisions();
    probe_judge_arithmetic();
    probe_judge_arrow_on_the_code();
    function_keys_reach_the_scene();
    pointer_buttons();
    first_window_placement();
    open_window_scheme();
    wheel_direction();
    trackpad_pan_from_direct_manipulation();
    utf8_conversion();
    caption_zones();
    fr19_9_app_caption_decisions();
    fr19_7_caption_height_is_the_configured_one();
    caption_pointer_crossings();
    frame_time();
    x11_names();
    fr53_window_table_finds_state_by_handle();
    fr53_shared_state_is_counted_by_windows();
    fr53_points_round_trip_at_every_scale();
    fr53_follow_pointer_keeps_anchor_under_pointer();
    fr53_second_pump_in_the_same_turn_does_not_wait();
    fr82_dpi_size_arithmetic();
    fr81_native_view_placement_arithmetic();
    fr81_native_view_focus_reports();
    nfr8_uia_parent_ids_make_the_tree();
    nfr8_uia_each_control_offers_its_patterns();
    nfr8_uia_states_read_as_uia_states();
    nfr8_uia_expand_and_collapse_become_actions();
    issue419_uia_the_combobox_gives_the_active_option_by_id();
    nfr8_uia_a_list_and_its_rows_give_the_count();
    nfr8_uia_runtime_ids_follow_the_scene_id();
    nfr8_uia_focus_and_hit_test();
    // No GPU on a runner: the window takes WARP on its own (dxc_adapter_choice).
    adapter_choice_is_hardware_else_warp();
    fr19_9_app_caption_strip_is_client_area();
    fr53_two_windows_have_independent_state();
    fr53_window_position_round_trips();
    fr82_dpi_change_keeps_the_size_in_points();
    fr82_maximised_window_stays_maximised_across_a_dpi_change();
    fr53_icon_keeps_its_colours_at_every_size();
    fr53_icon_that_is_not_square_is_centred();
    fr53_icon_of_one_pixel_fills_its_square();
    fr53_window_wears_its_icon_at_the_sizes_windows_asks_for();
    pointer_events_carry_the_message_time();
    wheel_messages_reach_the_scene_with_the_documented_sign();
    direct_manipulation_failure_is_logged_once_per_window();
    fr53_close_request_reaches_only_its_window();
    fr53_destroying_one_window_does_not_quit();
    fr53_activate_reports_focus();
    fr96_minimise_and_session_lock_hide_the_window();
    fr47_1_cursor_id_sets_the_system_cursor();
    fr81_native_views_in_a_real_window();
    dcomp_is_the_only_route();
    dcomp_switch_is_gone();
    dcomp_failure_fails_the_open();
    nfr8_uia_reader_requests_reach_the_scene();
    fr72_filter_lines_become_dialog_patterns();
    media_queue_is_empty_at_first();
    media_queue_keeps_order_and_values();
    media_queue_drops_the_oldest_when_full();
    media_queue_takes_presses_from_another_thread();
    media_controls_are_safe_without_a_window();
    fr72_a_dialog_that_cannot_start_answers_nothing();
    fr72_an_open_dialog_does_not_hold_the_loop_and_answers_once();
    fr72_dialogs_answer_what_the_reader_chose();
    edit_menu_entries();
    fr33_2_popup_menu_holds_the_entries();
    // Never true. It only makes the linker resolve the window and the toasts, so a symbol
    // the header declares and the objects lack fails the link.
    if (argc > 1000) {
        struct dxc_native_window window;
        dxc_native_window_open(argv[0], 1, 1, &window);
        dxc_native_frame_begin(window.swapchain, NULL);
        dxc_native_poll_event(NULL);
        dxc_native_clipboard_write(argv[0]);
        dxc_native_set_edit_menu(NULL, 0);
        (void)dxc_native_window_is_zoomed();
        void *pixels = NULL;
        int32_t row_bytes = 0, width = 0, height = 0;
        if (dxc_native_frame_mode() != 0 &&
            dxc_native_raster_begin(&pixels, &row_bytes, &width, &height) == 0) {
            dxc_native_raster_end();
        }
        dxc_native_debug_resize(window.window, NULL, 1, 1, 2, 2, 1, 0);
        dxc_native_debug_hit_test(window.window);
        dxc_native_report_metrics(argv[0]);
        dxc_native_context_menu(window.window, argv[0]);
        dxc_native_window_chrome(0, 0, 0, 0);
        (void)dxc_native_frame_time_nanos();
        dxc_native_wake();
        dxc_notify_start();
        dxc_media_controls_start();
        dxc_native_file_dialog_show(window.window, 1, DXC_FILE_DIALOG_OPEN_FILE, argv[0], argv[0], argv[0], argv[0], 0);
        dxc_native_file_dialog_cancel(1);
        dxc_native_file_dialog_next(NULL, NULL, NULL, NULL, NULL);
        dxc_native_file_dialog_take(1, NULL, 0);
    }
    if (failures == 0) printf("ok\n");
    return failures == 0 ? 0 : 1;
}
