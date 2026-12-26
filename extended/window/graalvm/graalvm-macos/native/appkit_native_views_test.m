// The GraalVM window's native view slots (#364), checked on a real window: the Obj-C twin of
// native/macos/test/NativeViewSlotTest.kt, one check for each of its tests (the spec's list,
// docs/graalvm-macos-native-views.md, "Tests to write first", 5 to 21 and 23).
//
// Compiled together with appkit_window.m (included below) and run by the module's workflow:
//
//   cc -fobjc-arc -o appkit_native_views_test appkit_native_views_test.m \
//      -framework AppKit -framework Metal -framework QuartzCore -framework CoreVideo \
//      -framework Carbon -framework ApplicationServices
//
// Where the Kotlin/Native test reads a picture of the window, this reads what makes it: the
// container's frame and mask, and where hit testing sends a click. Each check opens no window
// of its own: one window, with a backdrop, is opened once and every slot is detached after.

#include "appkit_window.m"

static int failures;

#define CHECK(condition, ...)                                   \
    do {                                                        \
        if (!(condition)) {                                     \
            fprintf(stderr, "FAIL %s:%d: ", __FILE__, __LINE__); \
            fprintf(stderr, __VA_ARGS__);                       \
            fprintf(stderr, "\n");                              \
            failures++;                                         \
        }                                                       \
    } while (0)

// The slot's place in points from the top left of the content, as NativeViewSlotTest's.
#define SLOT_X 60
#define SLOT_Y 120
#define SLOT_W 240
#define SLOT_H 140

/** A caller's view: takes the keyboard, and counts what reaches it. */
@interface TestView : NSView
@property int scrolls;
@property int presses;
@end

@implementation TestView
- (BOOL)acceptsFirstResponder { return YES; }
- (BOOL)acceptsFirstMouse:(NSEvent *)event { (void)event; return YES; }
- (void)scrollWheel:(NSEvent *)event { (void)event; self.scrolls++; }
- (void)mouseDown:(NSEvent *)event { (void)event; self.presses++; }
@end

static NSWindow *window;
static DxcSlotRoot *root;
static DxcView *scene;
static CGFloat scale;

static void spin(double seconds) {
    [[NSRunLoop currentRunLoop] runUntilDate:[NSDate dateWithTimeIntervalSinceNow:seconds]];
}

static int32_t px(double points) { return (int32_t)(points * scale); }

static void drain(void) {
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
}

/** The kinds the queue holds, in order, as a count of [kind] and whether any were others. */
static int count_kind(int32_t kind) {
    int count = 0;
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {
        if (event.kind == kind) count++;
    }
    return count;
}

/** The point (points from the top left of the content) in window coordinates. */
static NSPoint in_window(double x, double y) {
    return [root convertPoint:NSMakePoint(x, root.bounds.size.height - y) toView:nil];
}

/** The view a click at (x, y), points from the top left of the content, goes to. */
static NSView *hit(double x, double y) {
    NSView *frame_view = root.superview;
    return [frame_view hitTest:[frame_view convertPoint:in_window(x, y) fromView:nil]];
}

static NSEvent *mouse(NSEventType type, double x, double y) {
    return [NSEvent mouseEventWithType:type location:in_window(x, y) modifierFlags:0 timestamp:0
                          windowNumber:window.windowNumber context:nil eventNumber:0 clickCount:1
                              pressure:type == NSEventTypeLeftMouseDown ? 1 : 0];
}

/** A click as the window delivers one: hit tested, first responder taken, then the press. */
static void click(double x, double y) {
    [window sendEvent:mouse(NSEventTypeLeftMouseDown, x, y)];
    [window sendEvent:mouse(NSEventTypeLeftMouseUp, x, y)];
}

static void key_changed(BOOL key) {
    NSNotification *note = [NSNotification notificationWithName:key ? NSWindowDidBecomeKeyNotification
                                                                     : NSWindowDidResignKeyNotification
                                                         object:window];
    if (key) [window.delegate windowDidBecomeKey:note];
    else [window.delegate windowDidResignKey:note];
}

/** Attaches a fresh view as slot 1 at SLOT_*, shown, with no clip and no hole. */
static TestView *with_slot(void) {
    TestView *view = [[TestView alloc] initWithFrame:NSZeroRect];
    int64_t handle = (int64_t)(intptr_t)(__bridge void *)view;
    CHECK(dxc_appkit_native_view_attach(1, handle) == 1, "the view is attached");
    dxc_appkit_native_view_place(1, px(SLOT_X), px(SLOT_Y), px(SLOT_W), px(SLOT_H), 0, 0, 0, 0, 0, NULL, 0);
    dxc_appkit_native_view_set_visible(1, 1);
    drain();
    return view;
}

static void without_slot(void) {
    dxc_appkit_native_view_detach(1);
    dxc_appkit_native_view_detach(2);
    [window makeFirstResponder:scene];
    drain();
}

static BOOL near(double a, double b) { return fabs(a - b) < 0.01; }

// 5. Placed where set_frame says, in points of the backing scale, y flipped; above the scene.
static void check_placed_in_points(void) {
    TestView *view = with_slot();
    NSView *container = view.superview;
    CGFloat height = root.bounds.size.height;
    NSRect frame = container.frame;
    CHECK(near(frame.origin.x, SLOT_X) && near(frame.origin.y, height - SLOT_Y - SLOT_H) &&
              near(frame.size.width, SLOT_W) && near(frame.size.height, SLOT_H),
          "the container is at the slot in points, y from the top: %s", NSStringFromRect(frame).UTF8String);
    CHECK(container.superview == root, "the container hangs from the root");
    CHECK([root.subviews indexOfObject:container] > [root.subviews indexOfObject:scene], "above the scene");
    CHECK(dxc_appkit_native_view_parent_handle() == (int64_t)(intptr_t)(__bridge void *)root,
          "the parent handle is the root");
    CHECK(NSEqualRects(view.frame, container.bounds), "the view fills a container with no clip");
    CHECK(hit(SLOT_X + 10, SLOT_Y + 10) == view, "a click in the view goes to it");
    CHECK(hit(SLOT_X - 10, SLOT_Y + 10) == scene, "a click beside it goes to the scene");
    without_slot();
}

// 6. A move that keeps the size and a resize that keeps the place each land.
static void check_move_and_resize(void) {
    TestView *view = with_slot();
    NSView *container = view.superview;
    CGFloat height = root.bounds.size.height;
    dxc_appkit_native_view_set_frame(1, px(SLOT_X + 10), px(SLOT_Y + 5), px(SLOT_W), px(SLOT_H));
    CHECK(near(container.frame.origin.x, SLOT_X + 10) && near(container.frame.origin.y, height - SLOT_Y - 5 - SLOT_H) &&
              near(container.frame.size.width, SLOT_W),
          "moved: %s", NSStringFromRect(container.frame).UTF8String);
    dxc_appkit_native_view_set_frame(1, px(SLOT_X + 10), px(SLOT_Y + 5), px(SLOT_W - 20), px(SLOT_H + 10));
    CHECK(near(container.frame.origin.x, SLOT_X + 10) && near(container.frame.origin.y, height - SLOT_Y - 15 - SLOT_H) &&
              near(container.frame.size.width, SLOT_W - 20) && near(container.frame.size.height, SLOT_H + 10),
          "resized: %s", NSStringFromRect(container.frame).UTF8String);
    CHECK(NSEqualSizes(view.frame.size, container.bounds.size), "the view resized with it");
    without_slot();
}

// 7. A rounded hole at the top left and a clip: a mask, and clicks in the hole or past the clip
// reach the scene, one in the hole's rounded-off corner and one beside the hole the view.
static void check_hole_and_clip(void) {
    TestView *view = with_slot();
    NSView *container = view.superview;
    int32_t holes[5] = {px(SLOT_X), px(SLOT_Y), px(80), px(60), px(24)};
    dxc_appkit_native_view_set_visible_region(1, 1, 0, 0, px(SLOT_X + SLOT_W - 40), px(1000), holes, 1);
    CHECK([container.layer.mask isKindOfClass:[CAShapeLayer class]], "one hole is cut by a path");
    CHECK(near(container.frame.size.width, SLOT_W - 40), "the container is cut to the clip");
    CHECK(near(view.frame.size.width, SLOT_W), "the view keeps its whole frame");
    CHECK(hit(SLOT_X + 40, SLOT_Y + 30) == scene, "a click in the hole reaches the scene");
    CHECK(hit(SLOT_X + 2, SLOT_Y + 2) == view, "the hole's rounded-off corner is the view's");
    CHECK(hit(SLOT_X + 40, SLOT_Y + 2) == scene, "the hole's top edge past the corner is the scene's");
    CHECK(hit(SLOT_X + 40, SLOT_Y + SLOT_H - 10) == view, "below the hole the view: no hole mirrored");
    CHECK(hit(SLOT_X + 100, SLOT_Y + 30) == view, "right of the hole the view");
    CHECK(hit(SLOT_X + SLOT_W - 20, SLOT_Y + 30) == scene, "past the clip the scene");
    // The mask's path, in the container's (unflipped) layer: the hole is at its top. The path is
    // read in the mask's own space, so that space must not be flipped by the mask or any layer
    // above it, or the hole the path puts at the top would show at the bottom.
    CAShapeLayer *shape = (CAShapeLayer *)container.layer.mask;
    CHECK(!container.layer.geometryFlipped && !shape.geometryFlipped && !shape.contentsAreFlipped,
          "the mask's space is not flipped");
    CGFloat top = container.bounds.size.height;
    CHECK(!CGPathContainsPoint(shape.path, NULL, CGPointMake(40, top - 30), true), "the path is cut at the top");
    CHECK(CGPathContainsPoint(shape.path, NULL, CGPointMake(40, 10), true), "and shows at the bottom");
    without_slot();
}

// 8. Overlapping holes are both cut: an image mask, clear where either hole is.
static void check_overlapping_holes(void) {
    TestView *view = with_slot();
    NSView *container = view.superview;
    int32_t holes[10] = {
        px(SLOT_X + 20), px(SLOT_Y + 20), px(60), px(60), px(8),
        px(SLOT_X + 50), px(SLOT_Y + 50), px(60), px(60), px(8),
    };
    dxc_appkit_native_view_set_visible_region(1, 0, 0, 0, 0, 0, holes, 2);
    CALayer *mask = container.layer.mask;
    CHECK(mask != nil && ![mask isKindOfClass:[CAShapeLayer class]] && mask.contents != nil,
          "overlapping holes are cut by an image");
    CHECK(hit(SLOT_X + 65, SLOT_Y + 65) == scene, "where the two holes overlap");
    CHECK(hit(SLOT_X + 30, SLOT_Y + 30) == scene, "in the first only");
    CHECK(hit(SLOT_X + 100, SLOT_Y + 100) == scene, "in the second only");
    CHECK(hit(SLOT_X + 150, SLOT_Y + 30) == view, "outside both");
    CHECK(hit(SLOT_X + 30, SLOT_Y + SLOT_H - 30) == view, "the first hole mirrored top to bottom is the view's");
    // The image is shown upright: its first row at the top of the mask. A mask whose contents
    // were flipped would show the holes mirrored, whatever the image holds.
    CHECK(!container.layer.geometryFlipped && !mask.geometryFlipped && !mask.contentsAreFlipped,
          "the mask image is shown upright");
    if (mask.contents != nil) {
        CGImageRef image = (__bridge CGImageRef)mask.contents;
        size_t width = CGImageGetWidth(image), height = CGImageGetHeight(image);
        uint8_t *pixels = calloc(width * height, 1);
        CGContextRef context = CGBitmapContextCreate(pixels, width, height, 8, width, NULL, (CGBitmapInfo)kCGImageAlphaOnly);
        CGContextDrawImage(context, CGRectMake(0, 0, width, height), image);
        CGContextRelease(context);
        // Rows from the top of the memory are the top of the image.
        uint8_t overlap = pixels[(size_t)px(65) * width + (size_t)px(65)];
        uint8_t outside = pixels[(size_t)px(30) * width + (size_t)px(150)];
        CHECK(overlap == 0 && outside == 255, "the overlap is clear (%d), outside both opaque (%d)", overlap, outside);
        // Orientation: the overlap and the point outside both read the same mirrored top to
        // bottom, so they cannot tell an upside-down image. A point in the first hole only is
        // clear near the top and opaque at the same distance from the bottom.
        CHECK(height == (size_t)px(SLOT_H) && width == (size_t)px(SLOT_W), "the image is the bounds in pixels: %zux%zu",
              width, height);
        uint8_t first = pixels[(size_t)px(30) * width + (size_t)px(30)];
        uint8_t mirrored = pixels[(size_t)px(SLOT_H - 30) * width + (size_t)px(30)];
        CHECK(first == 0 && mirrored == 255, "the first hole is cut at the top (%d), not the bottom (%d)", first, mirrored);
        free(pixels);
    }
    without_slot();
}

// 9. A clip with no hole inside it: no mask, the container's bounds alone.
static void check_clip_without_hole(void) {
    TestView *view = with_slot();
    NSView *container = view.superview;
    int32_t holes[5] = {px(SLOT_X + SLOT_W + 50), px(SLOT_Y), px(20), px(20), 0};
    dxc_appkit_native_view_set_visible_region(1, 1, px(SLOT_X + 20), 0, px(1000), px(1000), holes, 1);
    CHECK(container.layer.mask == nil, "no mask where no hole reaches inside the bounds");
    CHECK(container.layer.masksToBounds, "the container cuts to its bounds");
    CHECK(near(container.frame.origin.x, SLOT_X + 20) && near(container.frame.size.width, SLOT_W - 20),
          "the container is the frame within the clip: %s", NSStringFromRect(container.frame).UTF8String);
    CHECK(near(view.frame.origin.x, -20) && near(view.frame.size.width, SLOT_W), "the view offset inside it");
    without_slot();
}

// 10. The same frame and region again change nothing.
static void check_same_again_changes_nothing(void) {
    TestView *view = with_slot();
    NSView *container = view.superview;
    int32_t holes[5] = {px(SLOT_X + 10), px(SLOT_Y + 10), px(30), px(30), px(4)};
    dxc_appkit_native_view_place(1, px(SLOT_X), px(SLOT_Y), px(SLOT_W), px(SLOT_H), 0, 0, 0, 0, 0, holes, 1);
    CALayer *mask = container.layer.mask;
    int64_t masks = dxc_nv_masks_made, frames = dxc_nv_frames_set;
    dxc_appkit_native_view_place(1, px(SLOT_X), px(SLOT_Y), px(SLOT_W), px(SLOT_H), 0, 0, 0, 0, 0, holes, 1);
    CHECK(container.layer.mask == mask, "the same mask layer");
    CHECK(dxc_nv_masks_made == masks, "no mask made");
    CHECK(dxc_nv_frames_set == frames, "no frame set");
    // A move with the same cut keeps the mask too.
    dxc_appkit_native_view_place(1, px(SLOT_X + 5), px(SLOT_Y), px(SLOT_W), px(SLOT_H), 0, 0, 0, 0, 0,
                                 (int32_t[]){px(SLOT_X + 15), px(SLOT_Y + 10), px(30), px(30), px(4)}, 1);
    CHECK(container.layer.mask == mask && dxc_nv_masks_made == masks, "a move with the same cut keeps the mask");
    without_slot();
}

// 11. The frame and the region in one call place as the two calls do.
static void check_one_call_as_two(void) {
    int32_t holes[5] = {px(SLOT_X + 10), px(SLOT_Y + 10), px(30), px(30), px(4)};
    TestView *first = with_slot();
    dxc_appkit_native_view_set_frame(1, px(SLOT_X + 7), px(SLOT_Y + 3), px(SLOT_W - 9), px(SLOT_H));
    dxc_appkit_native_view_set_visible_region(1, 1, 0, 0, px(SLOT_X + 100), px(1000), holes, 1);
    NSRect twoContainer = first.superview.frame, twoView = first.frame;
    BOOL twoMask = first.superview.layer.mask != nil;
    without_slot();
    TestView *second = with_slot();
    dxc_appkit_native_view_place(1, px(SLOT_X + 7), px(SLOT_Y + 3), px(SLOT_W - 9), px(SLOT_H), 1, 0, 0,
                                 px(SLOT_X + 100), px(1000), holes, 1);
    CHECK(NSEqualRects(second.superview.frame, twoContainer) && NSEqualRects(second.frame, twoView) &&
              (second.superview.layer.mask != nil) == twoMask,
          "one call: %s / %s, two: %s / %s", NSStringFromRect(second.superview.frame).UTF8String,
          NSStringFromRect(second.frame).UTF8String, NSStringFromRect(twoContainer).UTF8String,
          NSStringFromRect(twoView).UTF8String);
    without_slot();
}

// 12. A hidden view is kept and shows again; detach leaves it alive and out of the tree.
static void check_hidden_and_detached(void) {
    __weak TestView *weak;
    @autoreleasepool {
        TestView *view = with_slot();
        weak = view;
        NSView *container = view.superview;
        dxc_appkit_native_view_set_visible(1, 0);
        CHECK(container.hidden && view.superview == container, "hidden and kept");
        CHECK(hit(SLOT_X + 10, SLOT_Y + 10) == scene, "a hidden view takes no click");
        dxc_appkit_native_view_set_visible(1, 1);
        CHECK(!container.hidden && hit(SLOT_X + 10, SLOT_Y + 10) == view, "shown again");
        dxc_appkit_native_view_detach(1);
        CHECK(view.superview == nil && container.superview == nil, "out of the tree");
        CHECK(dxc_appkit_native_view_attach(1, (int64_t)(intptr_t)(__bridge void *)view) == 1,
              "the caller can put it back");
        dxc_appkit_native_view_detach(1);
        CHECK(weak != nil, "alive while the caller holds it");
    }
    // What AppKit or Core Animation lets go only at the end of a turn (a display cycle, a
    // transaction's layers) is let go before the window is asked; a view the window kept is
    // still held after any number of turns.
    [CATransaction flush];
    spin(0.05);
    CHECK(weak == nil, "released by its caller, not kept by the window");
    drain();
}

// 13. The backdrop is held Inactive while a slot shows, back when none does.
static void check_backdrop(void) {
    NSVisualEffectView *effect = dxc_nv_backdrop;
    CHECK(effect != nil, "the window has a backdrop");
    if (effect == nil) return;
    CHECK(effect.state == NSVisualEffectStateFollowsWindowActiveState, "follows the window with no slot");
    with_slot();
    CHECK(effect.state == NSVisualEffectStateInactive, "held still while a slot shows");
    dxc_appkit_native_view_set_visible(1, 0);
    CHECK(effect.state == NSVisualEffectStateFollowsWindowActiveState, "follows again with none shown");
    dxc_appkit_native_view_set_visible(1, 1);
    without_slot();
    CHECK(effect.state == NSVisualEffectStateFollowsWindowActiveState, "follows again once detached");
}

// 14. A click in the view makes it first responder, and the answer is its slot; focus_scene
// takes it back. Each move is told to the Kotlin side as FOCUS_MAYBE_MOVED.
static void check_click_focus(void) {
    key_changed(YES);
    TestView *view = with_slot();
    click(SLOT_X + 10, SLOT_Y + 10);
    CHECK(window.firstResponder == view, "the click gave the view the keyboard");
    CHECK(view.presses == 1, "and reached it");
    CHECK(dxc_appkit_native_view_focus_answer() == 1, "the answer is slot 1, got %d", dxc_appkit_native_view_focus_answer());
    CHECK(count_kind(DXC_EVENT_FOCUS_MAYBE_MOVED) >= 1, "the Kotlin side is told to ask");
    CHECK(count_kind(DXC_EVENT_POINTER_DOWN) == 0, "the scene heard no press");
    dxc_appkit_native_view_focus_scene();
    CHECK(window.firstResponder == scene, "focus_scene gave it back");
    CHECK(dxc_appkit_native_view_focus_answer() == -1, "the answer is the scene");
    dxc_appkit_native_view_focus(1);
    CHECK(window.firstResponder == view && dxc_appkit_native_view_focus_answer() == 1, "focus gives it to the slot");
    without_slot();
}

// 15. The window resigning key: the answer is outside; regaining it, the slot is given its focus
// back (common asks focus(id), which lands in the view) and the answer is the slot again.
static void check_key_round_trip(void) {
    key_changed(YES);
    TestView *view = with_slot();
    dxc_appkit_native_view_focus(1);
    drain();
    key_changed(NO);
    CHECK(dxc_appkit_native_view_focus_answer() == -2, "not key: outside");
    CHECK(count_kind(DXC_EVENT_FOCUS_MAYBE_MOVED) == 1, "resigning key is told");
    [window makeFirstResponder:scene];  // something took it while the window was not key
    key_changed(YES);
    CHECK(dxc_appkit_native_view_focus_answer() == -1, "key again, the scene has it until restored");
    dxc_appkit_native_view_focus(1);
    CHECK(window.firstResponder == view && dxc_appkit_native_view_focus_answer() == 1, "restored to the slot");
    without_slot();
}

// 16. Hiding or detaching the focused view gives the keyboard back to the scene.
static void check_hide_or_detach_focused(void) {
    key_changed(YES);
    TestView *view = with_slot();
    dxc_appkit_native_view_focus(1);
    CHECK(window.firstResponder == view, "focused");
    dxc_appkit_native_view_set_visible(1, 0);
    CHECK(window.firstResponder == scene, "hiding gives the keyboard back");
    dxc_appkit_native_view_set_visible(1, 1);
    dxc_appkit_native_view_focus(1);
    dxc_appkit_native_view_detach(1);
    CHECK(window.firstResponder == scene, "detaching gives the keyboard back");
    without_slot();
}

// 17. The pointer moving into the view: POINTER_EXIT and no move; back: POINTER_ENTER, then the move.
static void check_pointer_exit_and_enter(void) {
    with_slot();
    [scene mouseMoved:mouse(NSEventTypeMouseMoved, SLOT_X - 20, SLOT_Y + 10)];
    CHECK(count_kind(DXC_EVENT_POINTER_MOVE) == 1, "a move over the scene is the scene's");
    [scene mouseMoved:mouse(NSEventTypeMouseMoved, SLOT_X + 20, SLOT_Y + 10)];
    [scene mouseMoved:mouse(NSEventTypeMouseMoved, SLOT_X + 30, SLOT_Y + 10)];
    struct dxc_event event;
    int exits = 0, moves = 0;
    while (dxc_native_poll_event(&event)) {
        if (event.kind == DXC_EVENT_POINTER_EXIT) exits++;
        if (event.kind == DXC_EVENT_POINTER_MOVE) moves++;
    }
    CHECK(exits == 1 && moves == 0, "into the view: one exit (%d), no move (%d)", exits, moves);
    [scene mouseMoved:mouse(NSEventTypeMouseMoved, SLOT_X - 20, SLOT_Y + 10)];
    int32_t kinds[4] = {0};
    int count = 0;
    while (dxc_native_poll_event(&event) && count < 4) kinds[count++] = event.kind;
    CHECK(count == 2 && kinds[0] == DXC_EVENT_POINTER_ENTER && kinds[1] == DXC_EVENT_POINTER_MOVE,
          "back: enter then the move, got %d events", count);
    without_slot();
}

// 18. A scroll over the view reaches the view and not the scene; an unhandled one stops at the
// container. The scene's tracking area asks for no cursor updates, so it resets no cursor.
//
// The window sends a scroll to the view hit testing finds under the pointer, and one that view
// leaves unhandled climbs its responder chain. Both are done here as the window does them,
// rather than through sendEvent: with a made-up event, whose place in the window would depend
// on the screens the runner has.
static void check_scroll_over_view(void) {
    TestView *view = with_slot();
    CGEventRef wheel = CGEventCreateScrollWheelEvent(NULL, kCGScrollEventUnitLine, 1, -3);
    NSEvent *event = [NSEvent eventWithCGEvent:wheel];
    CFRelease(wheel);
    CHECK(event.type == NSEventTypeScrollWheel, "a scroll event");
    NSView *target = hit(SLOT_X + 20, SLOT_Y + 20);
    CHECK(target == view, "a scroll over the view is hit tested to it");
    [target scrollWheel:event];
    CHECK(view.scrolls == 1, "the view heard it");
    CHECK(count_kind(DXC_EVENT_SCROLL) == 0, "the scene heard nothing");
    // A view that handles no scroll, in a slot of its own: the scroll climbs from it to its
    // container, which keeps it.
    NSView *plain = [[NSView alloc] initWithFrame:NSZeroRect];
    CHECK(dxc_appkit_native_view_attach(2, (int64_t)(intptr_t)(__bridge void *)plain) == 1, "a plain view is attached");
    dxc_appkit_native_view_place(2, px(SLOT_X), px(SLOT_Y + SLOT_H + 20), px(40), px(40), 0, 0, 0, 0, 0, NULL, 0);
    dxc_appkit_native_view_set_visible(2, 1);
    drain();
    NSView *plainTarget = hit(SLOT_X + 10, SLOT_Y + SLOT_H + 30);
    CHECK(plainTarget == plain, "a scroll over the plain view is hit tested to it");
    CHECK(plain.nextResponder == plain.superview && [plain.superview isKindOfClass:[DxcSlotContainer class]],
          "its responder chain climbs to its container first");
    [plainTarget scrollWheel:event];
    CHECK(view.scrolls == 1, "the other slot's view heard nothing of it");
    CHECK(count_kind(DXC_EVENT_SCROLL) == 0, "the scene heard nothing, an unhandled one stopped at the container");
    BOOL cursorUpdates = NO;
    for (NSTrackingArea *area in scene.trackingAreas) {
        if (area.options & NSTrackingCursorUpdate) cursorUpdates = YES;
    }
    CHECK(!cursorUpdates, "the scene asks for no cursor updates, so it resets no cursor a view set");
    without_slot();
}

// 19. A scale change (forced, as one screen has one) and a resize place the slot again from the
// stored region.
static void check_replaced_on_scale_and_resize(void) {
    TestView *view = with_slot();
    NSView *container = view.superview;
    // A stale placement, as from another scale, is put right by the backing notification.
    container.frame = NSMakeRect(1, 1, 10, 10);
    view.superview.layer.mask = nil;
    ((DxcSlotContainer *)container)->_placedScale = scale == 1 ? 2 : 1;
    [root viewDidChangeBackingProperties];
    CGFloat height = root.bounds.size.height;
    CHECK(near(container.frame.origin.x, SLOT_X) && near(container.frame.origin.y, height - SLOT_Y - SLOT_H) &&
              near(container.frame.size.width, SLOT_W),
          "placed again at the scale: %s", NSStringFromRect(container.frame).UTF8String);
    NSRect start = window.frame;
    [window setFrame:NSMakeRect(start.origin.x, start.origin.y - 50, start.size.width, start.size.height + 50) display:YES];
    height = root.bounds.size.height;
    CHECK(near(container.frame.origin.y, height - SLOT_Y - SLOT_H), "still SLOT_Y from the top after a resize: %s",
          NSStringFromRect(container.frame).UTF8String);
    [window setFrame:start display:YES];
    CHECK(near(root.bounds.size.height - NSMaxY(container.frame), SLOT_Y), "and back");
    without_slot();
}

/** Stands for the scene's view in the order AppKit resizes the root's views: it comes before the
 * slots and places slot 1 as it is resized, as a scene that lays out while it draws does. */
@interface LayingOutView : NSView
@property int placings;
@end

@implementation LayingOutView
- (void)setFrameSize:(NSSize)size {
    [super setFrameSize:size];
    if (self.superview == nil) return;
    self.placings++;
    dxc_appkit_native_view_place(1, px(SLOT_X), px(SLOT_Y), px(SLOT_W), px(SLOT_H), 0, 0, 0, 0, 0, NULL, 0);
}
@end

// A height changed in one step, by a scene that places the slot while the root is being resized.
static void check_one_step_height_with_a_scene_that_places(void) {
    LayingOutView *laying = [[LayingOutView alloc] initWithFrame:root.bounds];
    laying.autoresizingMask = NSViewWidthSizable | NSViewHeightSizable;
    [root addSubview:laying positioned:NSWindowBelow relativeTo:nil];
    TestView *view = with_slot();
    NSView *container = view.superview;
    NSRect start = window.frame;
    double steps[] = {-60, 20, 0};
    for (int index = 0; index < 3; index++) {
        NSRect frame = start;
        frame.origin.y -= steps[index];
        frame.size.height += steps[index];
        int before = laying.placings;
        CGFloat height = root.bounds.size.height;
        [window setFrame:frame display:YES];
        CHECK(!near(root.bounds.size.height, height), "step %d changed the height", index);
        CHECK(laying.placings > before, "step %d placed the slot during the resize", index);
        CHECK(near(root.bounds.size.height - NSMaxY(container.frame), SLOT_Y),
              "step %d: SLOT_Y from the top, found %g", index, root.bounds.size.height - NSMaxY(container.frame));
    }
    without_slot();
    [laying removeFromSuperview];
}

// 21. Calls from another thread run on main; from a draw callback already on main, inline.
static int32_t callback_answer = -99;
static void focus_answer_in_callback(void *context) {
    (void)context;
    callback_answer = dxc_appkit_native_view_attach(2, 0);
    dxc_appkit_native_view_place(1, px(SLOT_X), px(SLOT_Y), px(SLOT_W), px(SLOT_H + 1), 0, 0, 0, 0, 0, NULL, 0);
}

static void check_threads(void) {
    TestView *view = with_slot();
    __block BOOL done = NO;
    __block BOOL mainThread = NO;
    [NSThread detachNewThreadWithBlock:^{
        dxc_appkit_native_view_place(1, px(SLOT_X + 3), px(SLOT_Y), px(SLOT_W), px(SLOT_H), 0, 0, 0, 0, 0, NULL, 0);
        dxc_appkit_native_view_set_visible(1, 1);
        (void)dxc_appkit_native_view_focus_answer();
        dispatch_sync(dispatch_get_main_queue(), ^{ mainThread = YES; });
        done = YES;
    }];
    for (int turns = 0; turns < 100 && !done; turns++) spin(0.02);
    CHECK(done && mainThread, "the background calls returned");
    CHECK(near(view.superview.frame.origin.x, SLOT_X + 3), "and placed the view on main");
    dxc_native_set_draw_callback(focus_answer_in_callback, NULL);
    NSRect start = window.frame;
    [window setFrame:NSMakeRect(start.origin.x, start.origin.y, start.size.width + 10, start.size.height) display:YES];
    dxc_native_set_draw_callback(NULL, NULL);
    [window setFrame:start display:YES];
    CHECK(callback_answer == 0, "the draw callback's calls ran inline, no deadlock");
    without_slot();
}

// 23. Four views placed a frame cost what changed: logged, not gated.
static void check_cost_of_four(void) {
    TestView *views[4];
    for (int32_t id = 1; id <= 4; id++) {
        views[id - 1] = [[TestView alloc] initWithFrame:NSZeroRect];
        dxc_appkit_native_view_attach(id + 10, (int64_t)(intptr_t)(__bridge void *)views[id - 1]);
        dxc_appkit_native_view_set_visible(id + 10, 1);
    }
    uint64_t begun = mach_absolute_time();
    int frames = 200;
    for (int frame = 0; frame < frames; frame++) {
        for (int32_t id = 1; id <= 4; id++) {
            int32_t hole[5] = {px(20 + id * 60), px(40 + frame % 7), px(20), px(20), px(4)};
            dxc_appkit_native_view_place(id + 10, px(10 + id * 60), px(30 + frame % 7), px(50), px(50), 0, 0, 0, 0, 0, hole, 1);
        }
        [CATransaction flush];
    }
    mach_timebase_info_data_t base;
    mach_timebase_info(&base);
    double micros = (double)(mach_absolute_time() - begun) * base.numer / base.denom / 1000.0 / frames;
    printf("native views: four placed a frame, %.1f us a frame, %lld masks made\n", micros, (long long)dxc_nv_masks_made);
    for (int32_t id = 1; id <= 4; id++) dxc_appkit_native_view_detach(id + 10);
    drain();
}

// The close detaches whatever is still attached, in attach order, and keeps the views alive.
static void check_close(struct dxc_native_window *opened) {
    TestView *view = with_slot();
    dxc_native_window_close(opened->window, opened->view, opened->device, opened->queue, opened->layer);
    CHECK(view.superview == nil, "the close took the view out of the window");
    CHECK(dxc_appkit_native_view_parent_handle() == 0, "no parent once closed");
    CHECK(dxc_appkit_native_view_attach(3, (int64_t)(intptr_t)(__bridge void *)view) == 0, "no attach once closed");
}

int main(void) {
    @autoreleasepool {
        [NSApplication sharedApplication];
        dxc_native_window_configure(1, 0, 0, 0, 1);
        dxc_native_window_chrome(1, 1, 1, 0);
        struct dxc_native_window opened;
        int32_t status = dxc_native_window_open("native-views", 480, 400, &opened);
        CHECK(status == 0, "the window did not open (status %d)", status);
        if (status != 0) return 1;
        spin(0.2);
        window = (__bridge NSWindow *)opened.window;
        root = (DxcSlotRoot *)window.contentView;
        scene = (__bridge DxcView *)opened.view;
        scale = window.backingScaleFactor > 0 ? window.backingScaleFactor : 1;
        CHECK([root isKindOfClass:[DxcSlotRoot class]], "the content view is the slot root");
        CHECK(dxc_appkit_native_view_attach(9, (int64_t)(intptr_t)(__bridge void *)scene) == 0, "the scene is no slot");
        CHECK(dxc_appkit_native_view_attach(9, (int64_t)(intptr_t)(__bridge void *)root) == 0, "nor the root");
        CHECK(dxc_appkit_native_view_attach(9, 0) == 0, "nor nothing");
        TestView *once = with_slot();
        CHECK(dxc_appkit_native_view_attach(2, (int64_t)(intptr_t)(__bridge void *)once) == 0, "nor a view in a slot");
        CHECK(dxc_appkit_native_view_attach(1, (int64_t)(intptr_t)(__bridge void *)[[TestView alloc] init]) == 0,
              "nor an id taken");
        without_slot();

        check_placed_in_points();
        check_move_and_resize();
        check_hole_and_clip();
        check_overlapping_holes();
        check_clip_without_hole();
        check_same_again_changes_nothing();
        check_one_call_as_two();
        check_hidden_and_detached();
        check_backdrop();
        check_click_focus();
        check_key_round_trip();
        check_hide_or_detach_focused();
        check_pointer_exit_and_enter();
        check_scroll_over_view();
        check_replaced_on_scale_and_resize();
        check_one_step_height_with_a_scene_that_places();
        check_threads();
        check_cost_of_four();
        check_close(&opened);
    }
    if (failures > 0) {
        fprintf(stderr, "%d check(s) failed\n", failures);
        return 1;
    }
    printf("appkit native views: ok\n");
    return 0;
}
