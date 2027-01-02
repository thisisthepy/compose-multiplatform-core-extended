// The GraalVM window's chrome and accessibility, checked on a real window.
//
// Compiled together with appkit_window.m (included below, so the test reads the same event
// queue and records the renderer does) and run on a macOS runner by the module's workflow:
//
//   cc -fobjc-arc -o appkit_window_test appkit_window_test.m \
//      -framework AppKit -framework Metal -framework QuartzCore -framework CoreVideo \
//      -framework Carbon -framework ApplicationServices
//
// Three windows are opened, one per title bar (Normal, Simple, System), with the values
// `MacosTitleBar.of` gives for each, and each is checked for what that style promises: the
// three system buttons kept, the content under the bar, no title drawn, and the Normal bar
// taller than the Simple one with its buttons further in where the release does that. Then
// records are pushed as the Kotlin side writes them and the window is asked as a reader asks.
//
// The reader is asked twice. In process, through the view's accessibility children, which is
// what AppKit's accessibility server answers every client from. And through the system's AX
// API, as VoiceOver would, which needs this process to be trusted for accessibility; a runner
// that has not granted that answers with an error, which is printed with its number rather
// than taken as a failure of the window.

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

struct style {
    const char *name;
    int32_t system_chrome;
    int32_t full_size_content;
    int32_t transparent_title_bar;
    int32_t title_hidden;
    int32_t unified_toolbar;
};

// The values MacosTitleBar.Normal, .Simple and .System hold.
static const struct style styles[] = {
    {"Normal", 0, 1, 1, 1, 1},
    {"Simple", 0, 1, 1, 1, 0},
    {"System", 1, 0, 0, 0, 0},
};

struct measured {
    float bar_height;
    float close_min_x;
    float zoom_max_x;
};

static void spin(double seconds) {
    [[NSRunLoop currentRunLoop] runUntilDate:[NSDate dateWithTimeIntervalSinceNow:seconds]];
}

static NSWindow *open_styled(const struct style *style, struct dxc_native_window *out) {
    dxc_native_window_configure(1, 0, 0, style->system_chrome, 0);
    dxc_native_window_chrome(style->full_size_content, style->transparent_title_bar,
                             style->title_hidden, style->unified_toolbar);
    int32_t status = dxc_native_window_open(style->name, 480, 320, out);
    CHECK(status == 0, "%s: the window did not open (status %d)", style->name, status);
    if (status != 0) return nil;
    spin(0.2);
    return (__bridge NSWindow *)out->window;
}

static struct measured check_chrome(const struct style *style, NSWindow *window, void *view) {
    struct measured result = {0, -1, -1};
    CHECK([window standardWindowButton:NSWindowCloseButton] != nil, "%s: no close button", style->name);
    CHECK([window standardWindowButton:NSWindowMiniaturizeButton] != nil, "%s: no minimise button", style->name);
    CHECK([window standardWindowButton:NSWindowZoomButton] != nil, "%s: no zoom button", style->name);
    BOOL under = (window.styleMask & NSWindowStyleMaskFullSizeContentView) != 0;
    CHECK(under == (style->full_size_content != 0), "%s: content under the bar is %d", style->name, under);
    BOOL hidden = window.titleVisibility == NSWindowTitleHidden;
    CHECK(hidden == (style->title_hidden != 0), "%s: title hidden is %d", style->name, hidden);
    CHECK(window.titlebarAppearsTransparent == (style->transparent_title_bar != 0),
          "%s: transparent bar is %d", style->name, window.titlebarAppearsTransparent);
    CHECK((window.toolbar != nil) == (style->unified_toolbar != 0), "%s: toolbar is %p", style->name,
          (__bridge void *)window.toolbar);
    CHECK(strcmp(window.title.UTF8String, style->name) == 0, "%s: the title is carried, got %s",
          style->name, window.title.UTF8String);
    float out[7];
    dxc_native_window_title_bar(view, out);
    // FR-19.10: the plain bar, as a real titled window with no toolbar has it on this release.
    NSWindow *plain = [[NSWindow alloc] initWithContentRect:NSMakeRect(0, 0, 200, 100)
                                                  styleMask:NSWindowStyleMaskTitled
                                                    backing:NSBackingStoreBuffered
                                                      defer:YES];
    float plain_bar = (float)(plain.frame.size.height - plain.contentLayoutRect.size.height);
    CHECK(plain_bar > 0, "%s: a titled window has a bar, got %.2f", style->name, plain_bar);
    CHECK(out[6] == plain_bar, "%s: plain bar reported as %.2f, a plain window has %.2f", style->name,
          out[6], plain_bar);
    result.bar_height = out[0] - out[1];
    result.close_min_x = out[2];
    result.zoom_max_x = out[3];
    CHECK(out[4] == (style->unified_toolbar ? 1 : 0), "%s: toolbar reported as %.0f", style->name, out[4]);
    printf("%s: bar %.2f pt, close at %.2f, zoom ends at %.2f, macOS %.0f\n",
           style->name, result.bar_height, out[2], out[3], out[5]);
    return result;
}

static struct dxc_ax_element record(int32_t key, int32_t parent, const char *role, const char *label,
                                    int32_t actions, int32_t flags, float y) {
    struct dxc_ax_element element;
    memset(&element, 0, sizeof element);
    element.row_count = element.row_index = -1;
    element.key = key;
    element.parent = parent;
    element.states = DXC_STATE_ENABLED;
    element.actions = actions;
    element.flags = flags;
    element.x = 10;
    element.y = y;
    element.width = 120;
    element.height = 24;
    strncpy(element.role, role, sizeof element.role - 1);
    strncpy(element.label, label, sizeof element.label - 1);
    return element;
}

static void check_accessibility(NSWindow *window, void *view_pointer) {
    (void)window;
    NSView *view = (__bridge NSView *)view_pointer;
    struct dxc_ax_element elements[3];
    elements[0] = record(1, -1, "AXGroup", "Form", 0, 0, 0);
    elements[1] = record(2, 0, "AXTextField", "Name", DXC_ACTION_SET_VALUE | DXC_ACTION_FOCUS,
                         DXC_AX_HAS_VALUE | DXC_AX_VALUE_SETTABLE | DXC_AX_FOCUS_SETTABLE, 40);
    strncpy(elements[1].value, "Ada", sizeof elements[1].value - 1);
    elements[2] = record(3, 0, "AXButton", "Send", DXC_ACTION_PRESS, 0, 80);
    dxc_native_set_accessibility(elements, 3, view_pointer);
    NSArray *roots = view.accessibilityChildren;
    CHECK(dxc_native_accessibility_active() == 1, "a reader asked, so one is listening");
    CHECK(roots.count == 1, "one element directly in the view, got %lu", (unsigned long)roots.count);
    if (roots.count != 1) return;
    NSAccessibilityElement *form = roots[0];
    CHECK([form.accessibilityLabel isEqualToString:@"Form"], "the group is labelled Form");
    NSArray *inside = form.accessibilityChildren;
    CHECK(inside.count == 2, "the field and the button are in the form, got %lu", (unsigned long)inside.count);
    if (inside.count != 2) return;
    NSAccessibilityElement *field = inside[0];
    NSAccessibilityElement *button = inside[1];
    CHECK([field.accessibilityRole isEqualToString:NSAccessibilityTextFieldRole], "the field is a text field");
    CHECK([field.accessibilityLabel isEqualToString:@"Name"], "the field is labelled Name");
    CHECK([field.accessibilityValue isEqual:@"Ada"], "the field's value is its text");
    CHECK([button.accessibilityRole isEqualToString:NSAccessibilityButtonRole], "the button is a button");
    CHECK([button.accessibilityLabel isEqualToString:@"Send"], "the button is labelled Send");
    CHECK(button.accessibilityParent == form, "the button says it is in the form");
    CHECK(form.accessibilityParent == view, "the form says it is in the view");
    NSRect frame = button.accessibilityFrame;
    CHECK(frame.size.width == 120 && frame.size.height == 24, "the frame is in points: %.0fx%.0f",
          frame.size.width, frame.size.height);
    CHECK(![field isAccessibilitySelectorAllowed:@selector(accessibilityPerformPress)], "a field offers no press");
    CHECK([button isAccessibilitySelectorAllowed:@selector(accessibilityPerformPress)], "a button offers a press");

    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
    CHECK([button accessibilityPerformPress], "the press was taken");
    [field setAccessibilityValue:@"Grace"];
    [field setAccessibilityFocused:YES];
    int32_t seen = 0;
    while (dxc_native_poll_event(&event)) {
        if (event.kind != DXC_EVENT_ACCESSIBILITY_ACTION) continue;
        if (seen == 0) CHECK(event.key_code == 3 && event.code_point == DXC_ACTION_PRESS, "first the press on 3");
        if (seen == 1) {
            CHECK(event.key_code == 2 && event.code_point == DXC_ACTION_SET_VALUE, "then the new value of 2");
            char argument[64] = {0};
            int32_t length = dxc_native_take_accessibility_argument(argument, sizeof argument - 1);
            CHECK(length == 5 && strcmp(argument, "Grace") == 0, "the value is Grace, got %d '%s'", length, argument);
        }
        if (seen == 2) CHECK(event.key_code == 2 && event.code_point == DXC_ACTION_FOCUS, "then focus to 2");
        seen++;
    }
    CHECK(seen == 3, "three requests reached the queue, got %d", seen);

    // The same element object after a push that keeps its key.
    strncpy(elements[2].label, "Sent", sizeof elements[2].label - 1);
    dxc_native_set_accessibility(elements, 3, view_pointer);
    NSAccessibilityElement *again = ((NSAccessibilityElement *)view.accessibilityChildren[0]).accessibilityChildren[1];
    CHECK(again == button, "the button kept its object");
    CHECK([again.accessibilityLabel isEqualToString:@"Sent"], "and took its new label");

    // The system's AX API, as a client outside the process asks. A runner that has not trusted
    // this process answers with an error, printed with its number.
    int32_t trusted = -1, count = -1;
    int32_t error = dxc_native_ax_api_probe(&trusted, &count);
    printf("AX API from this process: trusted=%d, AXWindows error=%d, windows=%d\n", trusted, error, count);
}

// #419: a combobox links to the list box holding its active option, and the list box reports
// that option as its selected child.
static void check_combobox(void *view_pointer) {
    NSView *view = (__bridge NSView *)view_pointer;
    struct dxc_ax_element elements[4];
    elements[0] = record(11, -1, "AXComboBox", "Fruit", 0, DXC_AX_HAS_VALUE, 0);
    strncpy(elements[0].value, "Banana", sizeof elements[0].value - 1);
    elements[1] = record(12, -1, "AXList", "", 0, 0, 40);
    elements[2] = record(13, 1, "AXGroup", "Apple", 0, 0, 40);
    elements[3] = record(14, 1, "AXGroup", "Banana", 0, DXC_AX_SELECTED_CHILD, 70);
    for (int i = 0; i < 4; i++) elements[i].linked = -1;
    elements[0].linked = 1;
    dxc_native_set_accessibility(elements, 4, view_pointer);
    NSArray *roots = view.accessibilityChildren;
    CHECK(roots.count == 2, "the combobox and the list box are in the view, got %lu", (unsigned long)roots.count);
    if (roots.count != 2) return;
    NSAccessibilityElement *combobox = roots[0];
    NSAccessibilityElement *list = roots[1];
    NSArray *linked = combobox.accessibilityLinkedUIElements;
    CHECK(linked.count == 1 && linked[0] == list, "the combobox links to the list box");
    NSArray *selected = list.accessibilitySelectedChildren;
    CHECK(selected.count == 1, "one selected child, got %lu", (unsigned long)selected.count);
    if (selected.count == 1) {
        CHECK([((NSAccessibilityElement *)selected[0]).accessibilityLabel isEqualToString:@"Banana"],
              "the active option is the list box's selected child");
    }
    CHECK(list.accessibilityLinkedUIElements.count == 0, "the list box links to nothing");
}

// A list says how many rows it has, those not built included, and an item which one it is. An
// element that is neither offers no such attribute.
static void check_row_count(void *view_pointer) {
    NSView *view = (__bridge NSView *)view_pointer;
    struct dxc_ax_element elements[2];
    elements[0] = record(21, -1, "AXList", "Files", 0, 0, 40);
    elements[0].row_count = 1000;
    elements[1] = record(22, 0, "AXGroup", "f500", 0, 0, 40);
    elements[1].row_index = 500;
    for (int i = 0; i < 2; i++) elements[i].linked = -1;
    dxc_native_set_accessibility(elements, 2, view_pointer);
    NSAccessibilityElement *list = view.accessibilityChildren.firstObject;
    NSAccessibilityElement *item = list.accessibilityChildren.firstObject;
    CHECK(item != nil, "the item is in the list");
    if (item == nil) return;
    CHECK(list.accessibilityRowCount == 1000, "the list has %ld rows", (long)list.accessibilityRowCount);
    CHECK(item.accessibilityIndex == 500, "the item is row %ld", (long)item.accessibilityIndex);
    CHECK([list isAccessibilitySelectorAllowed:@selector(accessibilityRowCount)], "the list offers its row count");
    CHECK([item isAccessibilitySelectorAllowed:@selector(accessibilityIndex)], "the item offers its index");
    CHECK(![item isAccessibilitySelectorAllowed:@selector(accessibilityRowCount)], "the item has no row count");
    CHECK(![list isAccessibilitySelectorAllowed:@selector(accessibilityIndex)], "the list has no index");
}

// The window's appearance against the application's: the theme's scheme wins, zero follows.
static void check_appearance(NSWindow *window) {
    NSAppearance *before = NSApp.appearance;
    NSArray *names = @[ NSAppearanceNameAqua, NSAppearanceNameDarkAqua ];
    NSApp.appearance = [NSAppearance appearanceNamed:NSAppearanceNameDarkAqua];
    dxc_native_set_appearance((__bridge void *)window, 1);
    NSAppearanceName seen = [window.contentView.effectiveAppearance bestMatchFromAppearancesWithNames:names];
    CHECK([seen isEqualToString:NSAppearanceNameAqua], "1 under DarkAqua gives Aqua, got %s", seen.UTF8String);
    NSApp.appearance = [NSAppearance appearanceNamed:NSAppearanceNameAqua];
    dxc_native_set_appearance((__bridge void *)window, 2);
    seen = [window.contentView.effectiveAppearance bestMatchFromAppearancesWithNames:names];
    CHECK([seen isEqualToString:NSAppearanceNameDarkAqua], "2 under Aqua gives DarkAqua, got %s", seen.UTF8String);
    dxc_native_set_appearance((__bridge void *)window, 0);
    CHECK(window.appearance == nil, "0 follows the system");
    seen = [window.contentView.effectiveAppearance bestMatchFromAppearancesWithNames:names];
    CHECK([seen isEqualToString:NSAppearanceNameAqua], "and then takes the application's Aqua, got %s", seen.UTF8String);
    dxc_native_set_appearance((__bridge void *)window, 2);
    dxc_native_set_appearance((__bridge void *)window, 3);
    CHECK(window.appearance == nil, "3 follows the system too");
    NSApp.appearance = before;
}

// A change of backing scale with no change of size: the layer had a scale and a drawable
// from another screen (forced here, as one screen cannot give two scales), and the view is
// told what AppKit tells it when the window moves to a screen of another density.
static void check_backing_change(NSWindow *window, void *view_pointer) {
    NSView *view = (__bridge NSView *)view_pointer;
    CAMetalLayer *layer = (CAMetalLayer *)view.layer;
    CGFloat scale = window.backingScaleFactor > 0 ? window.backingScaleFactor : 1;
    CGFloat stale = scale == 1 ? 2 : 1;
    layer.contentsScale = stale;
    layer.drawableSize = CGSizeMake(view.bounds.size.width * stale, view.bounds.size.height * stale);
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
    [view viewDidChangeBackingProperties];
    CHECK(layer.contentsScale == scale, "the layer takes the window's scale %.1f, has %.1f",
          scale, layer.contentsScale);
    CHECK(layer.drawableSize.width == view.bounds.size.width * scale &&
              layer.drawableSize.height == view.bounds.size.height * scale,
          "the drawable is the view's size at the new scale, got %.0fx%.0f",
          layer.drawableSize.width, layer.drawableSize.height);
    int resized = 0;
    while (dxc_native_poll_event(&event)) {
        if (event.kind == DXC_EVENT_RESIZE && event.x == (float)(view.bounds.size.width * scale)) resized++;
    }
    CHECK(resized == 1, "one resize in pixels tells the scene to draw again, got %d", resized);
    [view viewDidChangeBackingProperties];
    while (dxc_native_poll_event(&event)) {
        if (event.kind == DXC_EVENT_RESIZE) resized++;
    }
    CHECK(resized == 1, "a second notice with nothing changed asks for nothing");
}

// A press reaches the queue dated by NSEvent.timestamp, and the double-click interval is the
// system's. A press read after a slow frame is still dated when it was made.
static int moves_begun;
static NSPoint moved_from;
static void count_move(NSWindow *window, NSEvent *down) {
    moves_begun++;
    moved_from = window.frame.origin;
    CHECK(down.type == NSEventTypeLeftMouseDown && down.windowNumber == window.windowNumber,
          "the system is given a press in the window it moves");
}

// Where the test says the pointer is. The real one may be in the menu bar, where the system lets
// no window go.
static NSPoint test_pointer;
static NSPoint pointer_of_test(void) { return test_pointer; }

static NSEvent *primary(NSEventType type, NSWindow *window, NSPoint at, NSEventModifierFlags flags) {
    return [NSEvent mouseEventWithType:type location:at modifierFlags:flags
                             timestamp:NSProcessInfo.processInfo.systemUptime
                          windowNumber:window.windowNumber context:nil
                           eventNumber:0 clickCount:1 pressure:type == NSEventTypeLeftMouseUp ? 0 : 1];
}

/** How many events of [kind] wait in the queue, which this empties. */
static int queued(int32_t kind) {
    struct dxc_event event;
    int count = 0;
    while (dxc_native_poll_event(&event)) if (event.kind == kind) count++;
    return count;
}

// The window moves by a press the scene gives it and by no other, and the scene is told once
// that the press ended, whether or not the system hands its release back.
static void check_title_bar_press(NSWindow *window, void *view_pointer) {
    DxcView *view = (__bridge DxcView *)view_pointer;
    CHECK(!view.mouseDownCanMoveWindow, "AppKit moves the window by any press on the content");
    CHECK(!view.superview.mouseDownCanMoveWindow, "AppKit moves the window by a press on the view that holds the content");
    dxc_move_window = count_move;
    moves_begun = 0;
    NSRect frame = window.frame;
    NSPoint at = [view convertPoint:NSMakePoint(NSMidX(view.bounds), 8) toView:nil];
    NSEvent *down = primary(NSEventTypeLeftMouseDown, window, at, 0);
    NSEvent *drag = primary(NSEventTypeLeftMouseDragged, window, at, 0);
    NSEvent *up = primary(NSEventTypeLeftMouseUp, window, at, 0);
    queued(0);

    CHECK(dxc_native_window_start_move(view_pointer) == 0, "a move began with no press held");
    [view mouseDown:down];
    [view mouseDragged:drag];
    [view mouseUp:up];
    CHECK(moves_begun == 0, "a drag nobody gave to the window moved it");
    CHECK(queued(DXC_EVENT_POINTER_UP) == 1, "a plain drag ends with one release");

    [view mouseDown:down];
    CHECK(dxc_native_window_start_move(view_pointer) == 1, "a held press was refused");
    [view mouseUp:up];
    CHECK(moves_begun == 0, "a click that never moved began a move");
    CHECK(queued(DXC_EVENT_POINTER_UP) == 1, "a click given to the window ends with one release");

    [view mouseDown:down];
    dxc_native_window_begin_drag(0);
    NSPoint pressed = [window convertPointToScreen:at];
    test_pointer = NSMakePoint(pressed.x + 12, pressed.y - 9);
    dxc_pointer_on_screen = pointer_of_test;
    [view mouseDragged:drag];
    CHECK(moves_begun == 1, "the drag began %d move(s)", moves_begun);
    NSPoint press = [window convertPointToScreen:at];
    CHECK(fabs(press.x - test_pointer.x) < 1 && fabs(press.y - test_pointer.y) < 1,
          "the pressed point is not under the pointer: %.0f, %.0f against %.0f, %.0f",
          press.x, press.y, test_pointer.x, test_pointer.y);
    CHECK(NSEqualPoints(moved_from, window.frame.origin), "the window was moved after the system took it");
    CHECK(queued(DXC_EVENT_POINTER_UP) == 1, "the scene does not hear that the press ended");
    [view mouseDragged:drag];
    [view mouseUp:up];
    CHECK(moves_begun == 1 && queued(DXC_EVENT_POINTER_UP) == 0, "the end of the move reached the scene twice");

    NSEvent *menu = primary(NSEventTypeLeftMouseDown, window, at, NSEventModifierFlagControl);
    [view mouseDown:menu];
    CHECK(dxc_native_window_start_move(view_pointer) == 0, "a control click moved the window");
    [view mouseUp:up];
    queued(0);
    [window setFrame:frame display:NO];
    dxc_move_window = dxc_system_moves_window;
    dxc_pointer_on_screen = dxc_system_pointer;
}

static void check_event_time(NSWindow *window, void *view_pointer) {
    NSView *view = (__bridge NSView *)view_pointer;
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
    NSPoint middle = NSMakePoint(NSMidX(view.bounds), NSMidY(view.bounds));
    NSPoint at = [view convertPoint:middle toView:nil];
    NSEvent *down = [NSEvent mouseEventWithType:NSEventTypeLeftMouseDown location:at modifierFlags:0
                                      timestamp:1234.5 windowNumber:window.windowNumber context:nil
                                    eventNumber:0 clickCount:1 pressure:1];
    NSEvent *up = [NSEvent mouseEventWithType:NSEventTypeLeftMouseUp location:at modifierFlags:0
                                    timestamp:1234.625 windowNumber:window.windowNumber context:nil
                                  eventNumber:0 clickCount:1 pressure:0];
    [view mouseDown:down];
    [view mouseUp:up];
    int64_t pressed = -1, released = -1;
    while (dxc_native_poll_event(&event)) {
        if (event.kind == DXC_EVENT_POINTER_DOWN) pressed = event.time_millis;
        if (event.kind == DXC_EVENT_POINTER_UP) released = event.time_millis;
    }
    CHECK(pressed == 1234500, "the press is dated by its timestamp, got %lld", (long long)pressed);
    CHECK(released == 1234625, "the release is dated by its timestamp, got %lld", (long long)released);
    int64_t interval = dxc_native_double_click_millis();
    CHECK(interval == (int64_t)(NSEvent.doubleClickInterval * 1000.0) && interval > 0,
          "the double-click interval is the system's, got %lld", (long long)interval);
}

// #401: a scrollWheel: is written down raw and decided on the Kotlin side (AppKitScrollGesture),
// so the record carries AppKit's own deltas, the phase in key_code, the momentum phase in
// code_point, and DXC_SCROLL_PRECISE in buttons for a precise (pixel) event only. The events
// are CoreGraphics' own; its phase numbers read back as NSEvent's (docs/trackpad-pan.md).
static NSEvent *scroll_event(int32_t vertical, CGScrollEventUnit unit, int64_t phase, int64_t momentum) {
    CGEventRef made = CGEventCreateScrollWheelEvent2(NULL, unit, 1, vertical, 0, 0);
    if (phase != 0) CGEventSetIntegerValueField(made, kCGScrollWheelEventScrollPhase, phase);
    if (momentum != 0) CGEventSetIntegerValueField(made, kCGScrollWheelEventMomentumPhase, momentum);
    NSEvent *event = [NSEvent eventWithCGEvent:made];
    CFRelease(made);
    return event;
}

static void check_scroll_phases(NSWindow *window, void *view_pointer) {
    (void)window;
    NSView *view = (__bridge NSView *)view_pointer;
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
    struct { int32_t vertical; CGScrollEventUnit unit; int64_t phase, momentum; int32_t key_code, code_point; int precise; } cases[] = {
        {0, kCGScrollEventUnitPixel, 1, 0, 1, 0, 1},    // Began
        {-40, kCGScrollEventUnitPixel, 2, 0, 4, 0, 1},  // Changed
        {0, kCGScrollEventUnitPixel, 4, 0, 8, 0, 1},    // Ended
        {-30, kCGScrollEventUnitPixel, 0, 1, 0, 1, 1},  // momentum Begin
        {-20, kCGScrollEventUnitPixel, 0, 2, 0, 4, 1},  // momentum Continue
        {0, kCGScrollEventUnitPixel, 0, 3, 0, 8, 1},    // momentum End
        {0, kCGScrollEventUnitPixel, 128, 0, 32, 0, 1}, // MayBegin
        {0, kCGScrollEventUnitPixel, 8, 0, 16, 0, 1},   // Cancelled
        {-3, kCGScrollEventUnitLine, 0, 0, 0, 0, 0},    // a wheel
    };
    int count = (int)(sizeof cases / sizeof cases[0]);
    for (int index = 0; index < count; index++) {
        NSEvent *scroll = scroll_event(cases[index].vertical, cases[index].unit, cases[index].phase, cases[index].momentum);
        [view scrollWheel:scroll];
        int read = 0;
        while (dxc_native_poll_event(&event)) {
            if (event.kind == DXC_EVENT_SCROLL) {
                CHECK(0, "case %d: a scroll is no longer decided in C", index);
                continue;
            }
            if (event.kind != DXC_EVENT_APPKIT_SCROLL) continue;
            read++;
            CHECK(event.y == (float)cases[index].vertical,
                  "case %d: the raw scrollingDeltaY %d, got %.2f", index, cases[index].vertical, event.y);
            CHECK(event.x == 0.0f, "case %d: no horizontal travel, got %.2f", index, event.x);
            CHECK(event.key_code == cases[index].key_code,
                  "case %d: the phase is %d, got %d", index, cases[index].key_code, event.key_code);
            CHECK(event.code_point == cases[index].code_point,
                  "case %d: the momentum phase is %d, got %d", index, cases[index].code_point, event.code_point);
            CHECK(((event.buttons & DXC_SCROLL_PRECISE) != 0) == cases[index].precise,
                  "case %d: precise is %d, buttons 0x%x", index, cases[index].precise, event.buttons);
            CHECK(event.time_millis == (int64_t)(scroll.timestamp * 1000.0),
                  "case %d: the record has the event's time, got %lld", index, (long long)event.time_millis);
        }
        CHECK(read == 1, "case %d: one raw scroll record, got %d", index, read);
    }
    CHECK(DXC_EVENT_APPKIT_SCROLL == 64, "the raw scroll is the C-only kind 64");
    CHECK(DXC_SCROLL_PRECISE == (1 << 24), "precise is bit 24, above every button bit");
}

// F1 to F12 and the menu key reach the queue as their own key numbers, and Shift with F10,
// which asks for a context menu, keeps Shift in its modifiers. The renderer's key table then
// reads these numbers; a key the view dropped or renumbered would never reach it.
static void check_function_keys(NSWindow *window, void *view_pointer) {
    NSView *view = (__bridge NSView *)view_pointer;
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
    // kVK_F1 to kVK_F12, then kVK_ContextualMenu, with the characters AppKit gives them.
    static const unsigned short codes[] = {0x7A, 0x78, 0x63, 0x76, 0x60, 0x61, 0x62, 0x64,
                                           0x65, 0x6D, 0x67, 0x6F, 0x6E};
    const int count = (int)(sizeof codes / sizeof codes[0]);
    for (int index = 0; index < count; index++) {
        unichar character = index < 12 ? (unichar)(NSF1FunctionKey + index) : (unichar)NSMenuFunctionKey;
        NSString *text = [NSString stringWithCharacters:&character length:1];
        NSEventModifierFlags flags = NSEventModifierFlagFunction |
            (codes[index] == 0x6D ? NSEventModifierFlagShift : 0);
        for (int up = 0; up < 2; up++) {
            NSEvent *key = [NSEvent keyEventWithType:up ? NSEventTypeKeyUp : NSEventTypeKeyDown
                                            location:NSZeroPoint
                                       modifierFlags:flags
                                           timestamp:0
                                        windowNumber:window.windowNumber
                                             context:nil
                                          characters:text
                         charactersIgnoringModifiers:text
                                           isARepeat:NO
                                             keyCode:codes[index]];
            if (up) [view keyUp:key]; else [view keyDown:key];
        }
        int downs = 0, ups = 0;
        while (dxc_native_poll_event(&event)) {
            if (event.kind != DXC_EVENT_KEY_DOWN && event.kind != DXC_EVENT_KEY_UP) continue;
            CHECK(event.key_code == codes[index], "key 0x%x arrived as 0x%x", codes[index], event.key_code);
            if (codes[index] == 0x6D) {
                CHECK((event.modifiers & NSEventModifierFlagShift) != 0, "Shift is held with F10");
            }
            if (event.kind == DXC_EVENT_KEY_DOWN) downs++; else ups++;
        }
        CHECK(downs == 1 && ups == 1, "key 0x%x: %d press(es) and %d release(s)", codes[index], downs, ups);
    }
}

// A modifier key pressed and let go alone (fork #337): AppKit sends flagsChanged:, which reaches
// the queue as its key code and the flags after it, for the Kotlin side to call a press or a
// release. Caps Lock goes through too; the Kotlin side drops it.
static void check_modifier_keys(NSWindow *window, void *view_pointer) {
    NSView *view = (__bridge NSView *)view_pointer;
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
    // kVK_Option down, then up.
    static const NSEventModifierFlags flags[] = {NSEventModifierFlagOption, 0};
    for (int index = 0; index < 2; index++) {
        NSEvent *changed = [NSEvent keyEventWithType:NSEventTypeFlagsChanged
                                            location:NSZeroPoint
                                       modifierFlags:flags[index]
                                           timestamp:0
                                        windowNumber:window.windowNumber
                                             context:nil
                                          characters:@""
                         charactersIgnoringModifiers:@""
                                           isARepeat:NO
                                             keyCode:0x3A];
        [view flagsChanged:changed];
    }
    int seen = 0;
    while (dxc_native_poll_event(&event)) {
        if (event.kind != DXC_EVENT_FLAGS_CHANGED) continue;
        CHECK(event.key_code == 0x3A, "flagsChanged arrived for key 0x%x", event.key_code);
        CHECK(((event.modifiers & NSEventModifierFlagOption) != 0) == (seen == 0),
              "flagsChanged %d carries the flags after it", seen);
        seen++;
    }
    CHECK(seen == 2, "%d flagsChanged events for Option down and up", seen);
}

// The editing shortcuts, as AppKit offers them: to the view's key equivalents before the menu
// bar. Command A, C, X, V, Z and Shift Command Z are claimed and reach the queue as a press
// and a release with Command held, and type nothing; Command Q is left to the menu bar.
static void check_editing_shortcuts(NSWindow *window, void *view_pointer) {
    NSView *view = (__bridge NSView *)view_pointer;
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
    // kVK_ANSI_A, C, X, V, Z, then Z with Shift.
    static const unsigned short codes[] = {0x00, 0x08, 0x07, 0x09, 0x06, 0x06};
    static const char *letters[] = {"a", "c", "x", "v", "z", "z"};
    for (int index = 0; index < 6; index++) {
        NSEventModifierFlags flags = NSEventModifierFlagCommand | (index == 5 ? NSEventModifierFlagShift : 0);
        NSString *text = [NSString stringWithUTF8String:letters[index]];
        NSEvent *key = [NSEvent keyEventWithType:NSEventTypeKeyDown location:NSZeroPoint modifierFlags:flags
                                       timestamp:0 windowNumber:window.windowNumber context:nil
                                      characters:text charactersIgnoringModifiers:text isARepeat:NO
                                         keyCode:codes[index]];
        CHECK([view performKeyEquivalent:key], "Command key 0x%x is claimed before the menu bar", codes[index]);
        int downs = 0, ups = 0, texts = 0;
        while (dxc_native_poll_event(&event)) {
            if (event.kind == DXC_EVENT_TEXT_COMMIT) texts++;
            if (event.kind != DXC_EVENT_KEY_DOWN && event.kind != DXC_EVENT_KEY_UP) continue;
            CHECK(event.key_code == codes[index], "Command key 0x%x arrived as 0x%x", codes[index], event.key_code);
            CHECK((event.modifiers & NSEventModifierFlagCommand) != 0, "Command is held on key 0x%x", codes[index]);
            if (index == 5) CHECK((event.modifiers & NSEventModifierFlagShift) != 0, "Shift is held for redo");
            if (event.kind == DXC_EVENT_KEY_DOWN) downs++; else ups++;
        }
        CHECK(downs == 1 && ups == 1, "Command key 0x%x: %d press(es) and %d release(s)", codes[index], downs, ups);
        CHECK(texts == 0, "Command key 0x%x typed text", codes[index]);
    }
    NSEvent *quit = [NSEvent keyEventWithType:NSEventTypeKeyDown location:NSZeroPoint
                                modifierFlags:NSEventModifierFlagCommand timestamp:0
                                 windowNumber:window.windowNumber context:nil characters:@"q"
                  charactersIgnoringModifiers:@"q" isARepeat:NO keyCode:0x0C];
    CHECK(![view performKeyEquivalent:quit], "Command Q is left to the menu bar");
    while (dxc_native_poll_event(&event)) {}
}

// A masked field has focus (#416): secure input on, the input method held to ASCII-capable
// sources with nothing marked, and Edit > Cut and Copy disabled. All of it back on blur.
static BOOL validates(DxcView *view, NSMenuItem *item) {
    return [(id<NSMenuItemValidation>)view validateMenuItem:item];
}

static void check_secure_text_input(NSWindow *window, void *view_pointer) {
    DxcView *view = (__bridge DxcView *)view_pointer;
    [window makeFirstResponder:view];
    NSMenuItem *copy = [[NSMenuItem alloc] initWithTitle:@"Copy" action:@selector(copy:) keyEquivalent:@"c"];
    NSMenuItem *cut = [[NSMenuItem alloc] initWithTitle:@"Cut" action:@selector(cut:) keyEquivalent:@"x"];
    NSMenuItem *paste = [[NSMenuItem alloc] initWithTitle:@"Paste" action:@selector(paste:) keyEquivalent:@"v"];
    CHECK(validates(view, copy) && validates(view, cut), "Copy and Cut start enabled");
    CHECK(dxc_native_secure_text_input() == 0, "secure input starts off");

    [view setMarkedText:@"\u3131" selectedRange:NSMakeRange(1, 0) replacementRange:NSMakeRange(NSNotFound, 0)];
    dxc_native_set_secure_text_input(1);
    CHECK(dxc_native_secure_text_input() == 1, "a masked field turns secure input on");
    CHECK(IsSecureEventInputEnabled(), "the system reports secure event input on");
    CHECK(![view hasMarkedText], "what was being composed is let go");
    NSArray *allowed = view.inputContext.allowedInputSourceLocales;
    CHECK(allowed.count == 1 && [allowed[0] isEqual:NSAllRomanInputSourcesLocaleIdentifier],
          "only ASCII-capable input sources are allowed");
    CHECK(!validates(view, copy) && !validates(view, cut), "Copy and Cut are disabled");
    CHECK(validates(view, paste), "Paste stays");
    dxc_native_set_secure_text_input(1);
    dxc_native_set_secure_text_input(0);
    CHECK(dxc_native_secure_text_input() == 0, "blur turns secure input off");
    CHECK(!IsSecureEventInputEnabled(), "a second on was not counted twice: the system reports it off");
    CHECK(view.inputContext.allowedInputSourceLocales == nil, "every input source is allowed again");
    CHECK(validates(view, copy) && validates(view, cut), "Copy and Cut are enabled again");
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
}

// Nobody holds the mouse here, so a drag is read as in an application that was busy while the
// button came up. The drags still say the button is held, and a move says none is.
static void check_late_drag(NSWindow *window, void *view_pointer) {
    NSView *view = (__bridge NSView *)view_pointer;
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
    NSPoint at = [view convertPoint:NSMakePoint(NSMidX(view.bounds), NSMidY(view.bounds)) toView:nil];
    NSEventType types[] = {NSEventTypeLeftMouseDown, NSEventTypeLeftMouseDragged, NSEventTypeLeftMouseUp,
                           NSEventTypeMouseMoved};
    int kinds[] = {DXC_EVENT_POINTER_DOWN, DXC_EVENT_POINTER_MOVE, DXC_EVENT_POINTER_UP, DXC_EVENT_POINTER_MOVE};
    int held[] = {0, 1, 0, 0};
    NSEvent *sent[4];
    for (int index = 0; index < 4; index++) {
        sent[index] = [NSEvent mouseEventWithType:types[index] location:at modifierFlags:0 timestamp:0
                                     windowNumber:window.windowNumber context:nil eventNumber:0
                                       clickCount:1 pressure:0];
    }
    [view mouseDown:sent[0]];
    [view mouseDragged:sent[1]];
    [view mouseUp:sent[2]];
    [view mouseMoved:sent[3]];
    int heard = 0;
    while (dxc_native_poll_event(&event)) {
        if (event.kind != DXC_EVENT_POINTER_DOWN && event.kind != DXC_EVENT_POINTER_UP &&
            event.kind != DXC_EVENT_POINTER_MOVE) continue;
        if (heard < 4) {
            CHECK(event.kind == kinds[heard] && event.buttons == held[heard],
                  "event %d of a late drag: kind %d, held 0x%x", heard, event.kind, event.buttons);
        }
        heard++;
    }
    CHECK(heard == 4, "a late drag is four events: %d", heard);
    CHECK(dxc_held_at_event(NSEventTypeMouseMoved, 0, 1) == 0, "a move read after a later press holds no button");
    CHECK(dxc_held_at_event(NSEventTypeOtherMouseDragged, 3, 0) == 8, "a drag of the back button holds it");
}

static int menus_tracked;

// A right click puts up no menu of the window's own while no text menu is set, which is how
// AppKitWindowPlatform opens it: Compose's menu is the one put up, through
// dxc_native_context_menu. The press and the release both reach the queue as the secondary
// button. With a text menu set the window's menu does come up, which shows the count counts.
static void check_right_click_menus(NSWindow *window, void *view_pointer) {
    NSView *view = (__bridge NSView *)view_pointer;
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
    id observer = [NSNotificationCenter.defaultCenter
        addObserverForName:NSMenuDidBeginTrackingNotification object:nil queue:nil
                usingBlock:^(NSNotification *note) {
                    menus_tracked++;
                    NSMenu *menu = note.object;
                    dispatch_async(dispatch_get_main_queue(), ^{ [menu cancelTracking]; });
                }];
    NSPoint at = [view convertPoint:NSMakePoint(NSMidX(view.bounds), NSMidY(view.bounds)) toView:nil];
    NSEvent *down = [NSEvent mouseEventWithType:NSEventTypeRightMouseDown location:at modifierFlags:0
                                      timestamp:0 windowNumber:window.windowNumber context:nil
                                    eventNumber:0 clickCount:1 pressure:1];
    NSEvent *up = [NSEvent mouseEventWithType:NSEventTypeRightMouseUp location:at modifierFlags:0
                                    timestamp:0 windowNumber:window.windowNumber context:nil
                                  eventNumber:0 clickCount:1 pressure:0];

    dxc_native_set_text_menu(NULL);
    menus_tracked = 0;
    [view rightMouseDown:down];
    [view rightMouseUp:up];
    spin(0.1);
    CHECK(menus_tracked == 0, "a right click put up %d menu(s) of the window's own", menus_tracked);
    int pressed = 0, released = 0;
    while (dxc_native_poll_event(&event)) {
        if (event.kind == DXC_EVENT_POINTER_DOWN && (event.buttons & DXC_SECONDARY_BUTTON)) pressed++;
        if (event.kind == DXC_EVENT_POINTER_UP && (event.buttons & DXC_SECONDARY_BUTTON)) released++;
    }
    CHECK(pressed == 1 && released == 1, "the right click reached the queue: %d press(es), %d release(s)",
          pressed, released);

    dxc_native_set_text_menu("1\t1\t0\tCut\n2\t1\t0\tCopy");
    menus_tracked = 0;
    [view rightMouseDown:down];
    spin(0.1);
    CHECK(menus_tracked == 1, "with a text menu set, the window's menu came up %d time(s)", menus_tracked);
    dxc_native_set_text_menu(NULL);
    [NSNotificationCenter.defaultCenter removeObserver:observer];
    while (dxc_native_poll_event(&event)) {}
}

// A close button request is deferred so the listener can veto it, and dxc_native_window_close
// destroys the native window and marks it closed.
static void check_close_and_veto(void) {
    struct dxc_native_window opened;
    dxc_native_window_configure(1, 0, 0, 1, 0);
    dxc_native_window_chrome(0, 0, 0, 0);
    int32_t status = dxc_native_window_open("close-test", 320, 200, &opened);
    CHECK(status == 0, "close-test: window did not open (status %d)", status);
    if (status != 0) return;
    spin(0.1);

    NSWindow *window = (__bridge NSWindow *)opened.window;
    CHECK(dxc_native_window_closed() == 0, "close-test: newly opened window must not report closed");
    CHECK(dxc_native_window_take_close_requested() == 0, "close-test: no pending close request initially");
    CHECK(![window.delegate windowShouldClose:window], "close-test: windowShouldClose defers closing to listener");
    CHECK(dxc_native_window_take_close_requested() == 1, "close-test: close request recorded");
    CHECK(dxc_native_window_take_close_requested() == 0, "close-test: close request cleared after take");
    CHECK(dxc_native_window_closed() == 0, "close-test: vetoed close leaves window open");

    dxc_native_window_close(opened.window, opened.view, opened.device, opened.queue, opened.layer);
    spin(0.05);
    CHECK(dxc_native_window_closed() == 1, "close-test: dxc_native_window_close marks window closed");
}

// FR-33.2 (compose-rust): the entry menu this window builds from common's lines holds the entries
// as common's describePopupMenu says (the same text the Kotlin/Native window's test reads from
// its NSMenu, so the two paths agree), and choosing an item answers its path.
static void check_popup_menu(void) {
    NSString *lines =
        @"I\t0\t1\t0\t0\tOpen\tCtrl+O\n"
         "I\t0\t0\t0\t-1\tSave as\tCtrl+Shift+S\n"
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
    DxcPopupTarget *target = [[DxcPopupTarget alloc] init];
    NSMenu *menu = dxc_popup_menu_build(lines, icons, sizes, 2, 2.0, target);
    NSMutableString *described = [NSMutableString string];
    dxc_popup_menu_describe(menu, 0, described);
    NSString *expected =
        @"item \"Open\" shortcut=\"Ctrl+O\" enabled=true checked=false icon=true\n"
         "item \"Save as\" shortcut=\"Ctrl+Shift+S\" enabled=false checked=false icon=false\n"
         "separator\n"
         "item \"Wrap lines\" shortcut=\"\" enabled=true checked=true icon=false\n"
         "submenu \"Recent\" enabled=true icon=false\n"
         "  item \"a.txt\" shortcut=\"\" enabled=true checked=false icon=false\n"
         "  separator\n"
         "  item \"b.txt\" shortcut=\"\" enabled=true checked=false icon=true\n"
         "submenu \"Empty\" enabled=false icon=false\n";
    CHECK([described isEqualToString:expected], "the menu is\n%s", described.UTF8String);
    CHECK([menu itemAtIndex:0].keyEquivalent.length == 0, "a shortcut is text, never a registered key");
    CHECK([menu itemAtIndex:0].image.size.width == 1.0, "a 2 px icon at 2x is 1 point wide");
    CHECK(!menu.autoenablesItems, "enabled is the entry's, not AppKit's guess");
    [menu performActionForItemAtIndex:3];
    CHECK([target.chosen isEqualToString:@"3"], "choosing the fourth entry answers \"3\", not %s", target.chosen.UTF8String);
    [[menu itemAtIndex:4].submenu performActionForItemAtIndex:2];
    CHECK([target.chosen isEqualToString:@"4/2"], "choosing b.txt answers \"4/2\", not %s", target.chosen.UTF8String);
}

static void *vresize_test_view;
static int vresize_draw_calls;
static float vresize_min_bar_height;
static float vresize_max_bar_height;
static int vresize_presents_with_transaction_yes;
static int vresize_presents_with_transaction_no;

static void vresize_test_draw_callback(void *context) {
    (void)context;
    NSView *view = (__bridge NSView *)vresize_test_view;
    CAMetalLayer *layer = (CAMetalLayer *)view.layer;
    if (layer.presentsWithTransaction) {
        vresize_presents_with_transaction_yes++;
    } else {
        vresize_presents_with_transaction_no++;
    }
    float out[7];
    dxc_native_window_title_bar(vresize_test_view, out);
    float bar_height = out[0] - out[1];
    if (vresize_draw_calls == 0) {
        vresize_min_bar_height = bar_height;
        vresize_max_bar_height = bar_height;
    } else {
        if (bar_height < vresize_min_bar_height) vresize_min_bar_height = bar_height;
        if (bar_height > vresize_max_bar_height) vresize_max_bar_height = bar_height;
    }
    vresize_draw_calls++;
}

// Layer resize sync properties at rest: presentsWithTransaction stays off outside resize to
// avoid steady-state Core Animation main-thread present stalls, while masksToBounds and
// layerContentsRedrawPolicy keep resize rendering clipped and synchronous.
static void check_layer_resize_sync(void *view_pointer) {
    NSView *view = (__bridge NSView *)view_pointer;
    CAMetalLayer *layer = (CAMetalLayer *)view.layer;
    CHECK(layer.presentsWithTransaction == NO,
          "layer.presentsWithTransaction should be NO at rest outside resize");
    CHECK(layer.masksToBounds == YES, "layer.masksToBounds should be YES");
    CHECK(view.layerContentsRedrawPolicy == NSViewLayerContentsRedrawDuringViewResize,
          "view.layerContentsRedrawPolicy should be DuringViewResize, got %ld",
          (long)view.layerContentsRedrawPolicy);

    [view viewWillStartLiveResize];
    CHECK(layer.presentsWithTransaction == YES,
          "layer.presentsWithTransaction should be YES during live resize");
    [view viewDidEndLiveResize];
    CHECK(layer.presentsWithTransaction == NO,
          "layer.presentsWithTransaction should be NO after live resize ends");
}

// A one-step vertical resize on a full-size-content window must not report a title bar height
// inflated by the height delta during the synchronous setFrameSize draw callback, and must
// enable presentsWithTransaction only for the duration of setFrameSize.
static void check_one_step_vertical_resize_title_bar(NSWindow *window, void *view_pointer) {
    NSView *view = (__bridge NSView *)view_pointer;
    CAMetalLayer *layer = (CAMetalLayer *)view.layer;
    CHECK(layer.presentsWithTransaction == NO,
          "layer.presentsWithTransaction should be NO before setFrameSize");

    float before[7];
    dxc_native_window_title_bar(view_pointer, before);
    float initial_bar_height = before[0] - before[1];
    CHECK(initial_bar_height > 0, "initial title bar height should be positive, got %.2f",
          initial_bar_height);

    vresize_test_view = view_pointer;
    vresize_draw_calls = 0;
    vresize_min_bar_height = 0;
    vresize_max_bar_height = 0;
    vresize_presents_with_transaction_yes = 0;
    vresize_presents_with_transaction_no = 0;
    dxc_native_set_draw_callback(vresize_test_draw_callback, NULL);

    NSRect start = window.frame;
    NSRect target = NSMakeRect(start.origin.x, start.origin.y > 160 ? start.origin.y - 120 : 40,
                               start.size.width, start.size.height + 240);
    [window setFrame:target display:YES];

    dxc_native_set_draw_callback(NULL, NULL);
    vresize_test_view = NULL;

    CHECK(window.frame.size.height > start.size.height + 100,
          "window should have grown vertically: %.1f -> %.1f",
          start.size.height, window.frame.size.height);
    CHECK(vresize_draw_calls > 0, "draw callback should run during setFrameSize");
    CHECK(vresize_presents_with_transaction_yes == vresize_draw_calls &&
              vresize_presents_with_transaction_no == 0,
          "layer.presentsWithTransaction should be YES during setFrameSize draw callback: yes=%d no=%d",
          vresize_presents_with_transaction_yes, vresize_presents_with_transaction_no);
    CHECK(layer.presentsWithTransaction == NO,
          "layer.presentsWithTransaction should be NO again after setFrameSize completes");
    CHECK(fabsf(vresize_max_bar_height - initial_bar_height) < 1.0f &&
              fabsf(vresize_min_bar_height - initial_bar_height) < 1.0f,
          "title bar height jumped during setFrameSize: initial=%.2f, min=%.2f, max=%.2f",
          initial_bar_height, vresize_min_bar_height, vresize_max_bar_height);

    spin(0.1);
    float after[7];
    dxc_native_window_title_bar(view_pointer, after);
    float settled_bar_height = after[0] - after[1];
    CHECK(fabsf(settled_bar_height - initial_bar_height) < 1.0f,
          "settled title bar height should match initial: initial=%.2f, settled=%.2f",
          initial_bar_height, settled_bar_height);
}

// The window's content view is a plain root the slots hang from, with the Metal view filling
// it (#364): a layer-hosting view takes no subviews. Everything that read the content view
// before must now find the Metal view: the title bar refreshed by the window delegate on a
// resize, the layer following the size, and a reader walking the window down to the records.
static void check_slot_root(NSWindow *window, void *view_pointer) {
    NSView *view = (__bridge NSView *)view_pointer;
    NSView *root = window.contentView;
    CHECK(root != view, "the content view is a root above the Metal view, not the Metal view");
    CHECK(![root.layer isKindOfClass:[CAMetalLayer class]], "the root is not the Metal layer's host");
    CHECK(view.superview == root, "the Metal view hangs from the root");
    CHECK(root.subviews.firstObject == view, "the Metal view is the bottom of the root's views");
    CHECK(NSEqualRects(view.frame, root.bounds), "the Metal view fills the root: %s in %s",
          NSStringFromRect(view.frame).UTF8String, NSStringFromRect(root.bounds).UTF8String);
    CHECK(window.firstResponder == view, "the keyboard goes to the Metal view");
    CHECK([view.layer isKindOfClass:[CAMetalLayer class]], "the Metal view keeps its layer");
    CHECK((view.autoresizingMask & (NSViewWidthSizable | NSViewHeightSizable)) ==
              (NSViewWidthSizable | NSViewHeightSizable), "the Metal view follows the root's size");

    // A resize: the Metal view follows, its drawable with it, and the delegate refreshes the
    // title bar it caches (read from the cache: a read through the C would refresh it itself).
    NSRect start = window.frame;
    NSRect bigger = NSMakeRect(start.origin.x, start.origin.y, start.size.width + 60, start.size.height + 40);
    [window setFrame:bigger display:YES];
    spin(0.1);
    CAMetalLayer *layer = (CAMetalLayer *)view.layer;
    CGFloat scale = window.backingScaleFactor > 0 ? window.backingScaleFactor : 1;
    CHECK(NSEqualRects(view.frame, root.bounds), "the Metal view still fills the root after a resize");
    CHECK(layer.drawableSize.width == view.bounds.size.width * scale &&
              layer.drawableSize.height == view.bounds.size.height * scale,
          "the drawable follows the resize, got %.0fx%.0f", layer.drawableSize.width, layer.drawableSize.height);
    DxcView *metal = (DxcView *)view;
    CHECK(metal->_hasCachedTitleBar && metal->_cachedTitleBar[0] == (float)window.frame.size.height,
          "the delegate refreshed the title bar on the resize: cached %.1f, window %.1f",
          metal->_cachedTitleBar[0], window.frame.size.height);
    [window setFrame:start display:YES];
    spin(0.1);

    // A reader walking the window from the top still reaches the records the view holds.
    static char snapshot[1 << 20];
    int32_t length = dxc_native_accessibility_snapshot(snapshot, sizeof snapshot - 1);
    CHECK(length > 0 && length < (int32_t)sizeof snapshot, "the snapshot is %d bytes", length);
    if (length > 0 && length < (int32_t)sizeof snapshot) {
        snapshot[length] = 0;
        CHECK(strstr(snapshot, "\tForm\t") != NULL, "a reader walking the window reaches the records");
    }
}

// Every AppKitCursor, by its ordinal, sets the NSCursor it names (#301), and Hidden hides the
// pointer once: a second hide is not counted, and the next cursor shows it again.
static void check_appkit_cursors(void) {
    NSCursor *named[] = {
        NSCursor.arrowCursor, NSCursor.pointingHandCursor, NSCursor.IBeamCursor,
        NSCursor.IBeamCursorForVerticalLayout, NSCursor.crosshairCursor, NSCursor.openHandCursor,
        NSCursor.closedHandCursor, NSCursor.operationNotAllowedCursor, NSCursor.contextualMenuCursor,
        NSCursor.dragCopyCursor, NSCursor.dragLinkCursor, NSCursor.resizeLeftRightCursor,
        NSCursor.resizeUpDownCursor, NSCursor.resizeLeftCursor, NSCursor.resizeRightCursor,
        NSCursor.resizeUpCursor, NSCursor.resizeDownCursor,
    };
    int32_t count = (int32_t)(sizeof named / sizeof named[0]);
    for (int32_t cursor = 0; cursor < count; cursor++) {
        dxc_native_set_cursor_appkit(cursor);
        CHECK(NSCursor.currentCursor == named[cursor], "AppKitCursor %d sets the cursor it names", cursor);
        CHECK(!dxc_cursor_hidden, "AppKitCursor %d shows the pointer", cursor);
    }
    int32_t hidden = count; // AppKitCursor.Hidden, the last entry
    dxc_native_set_cursor_appkit(hidden);
    CHECK(dxc_cursor_hidden, "Hidden hides the pointer");
    dxc_native_set_cursor_appkit(hidden);
    dxc_native_set_cursor_appkit(10);
    CHECK(!dxc_cursor_hidden, "the next cursor shows the pointer again");
    CHECK(NSCursor.currentCursor == NSCursor.dragLinkCursor, "and is the one asked for");
    // The six shapes of the old call still land on their cursors.
    dxc_native_set_cursor(1);
    CHECK(NSCursor.currentCursor == NSCursor.pointingHandCursor, "the old hand is the pointing hand");
    dxc_native_set_cursor(99);
    CHECK(NSCursor.currentCursor == NSCursor.arrowCursor, "an unknown old shape is the arrow");
}

// compose-rust#1170: full screen draws no toolbar band and has no title bar to lay content out
// under, and leaving it, or failing to enter it, brings both back. The delegate is told what
// AppKit tells it, because a runner's session may refuse a real full screen Space.
static void check_full_screen(const struct style *style, NSWindow *window, void *view_pointer, BOOL refused) {
    NSNotification *note = [NSNotification notificationWithName:NSWindowWillEnterFullScreenNotification
                                                         object:window];
    float before[7], during[7], after[7];
    dxc_native_window_title_bar(view_pointer, before);
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}

    [window.delegate windowWillEnterFullScreen:note];
    dxc_native_window_title_bar(view_pointer, during);
    int told = 0;
    while (dxc_native_poll_event(&event)) told += event.kind == DXC_EVENT_RESIZE;
    if (style->full_size_content) {
        CHECK(window.toolbar == nil || !window.toolbar.visible, "%s: full screen hides the toolbar", style->name);
        CHECK(during[0] == during[1] && during[0] > 0, "%s: no bar in full screen, got %.2f", style->name,
              during[0] - during[1]);
        CHECK(during[2] == -1 && during[3] == -1, "%s: no buttons in full screen", style->name);
        CHECK(during[6] == 0, "%s: no plain bar in full screen, got %.2f", style->name, during[6]);
        CHECK(told == 1, "%s: the scene is told on the way in, got %d", style->name, told);
    } else {
        CHECK(memcmp(before, during, sizeof before) == 0, "%s: the system's bar is left alone", style->name);
    }

    if (refused) {
        [window.delegate windowDidFailToEnterFullScreen:window];
    } else {
        [window.delegate windowDidExitFullScreen:note];
    }
    told = 0;
    while (dxc_native_poll_event(&event)) told += event.kind == DXC_EVENT_RESIZE;
    CHECK(told == (style->full_size_content ? 1 : 0), "%s: the scene is told on the way out, got %d", style->name, told);
    CHECK(window.toolbar == nil || window.toolbar.visible, "%s: the toolbar is back", style->name);
    spin(0.1);
    dxc_native_window_title_bar(view_pointer, after);
    CHECK(fabsf((after[0] - after[1]) - (before[0] - before[1])) < 1.0f, "%s: the bar is back: %.2f, was %.2f",
          style->name, after[0] - after[1], before[0] - before[1]);
    CHECK(after[2] == before[2] && after[3] == before[3], "%s: the buttons are back", style->name);
}

// Each button's centre is `want` points from the window's top, and the reported bar is `bar` high.
static void check_bar(NSWindow *window, void *view_pointer, double want, double bar, const char *when) {
    const NSWindowButton kinds[3] = {NSWindowCloseButton, NSWindowMiniaturizeButton, NSWindowZoomButton};
    for (int i = 0; i < 3; i++) {
        NSButton *button = [window standardWindowButton:kinds[i]];
        NSRect at = [button.superview convertRect:button.frame toView:nil];
        double centre = window.frame.size.height - NSMidY(at);
        CHECK(fabs(centre - want) < 0.5, "%s: button %d is centred at %.2f, not %.2f", when, i, centre, want);
    }
    float out[7];
    dxc_native_window_title_bar(view_pointer, out);
    CHECK(fabs(out[0] - out[1] - bar) < 0.5, "%s: the bar is %.2f, not %.2f", when, out[0] - out[1], bar);
}

// The window buttons follow the height the application gives its own bar (compose-rust#1302).
static void check_bar_height(NSWindow *window, void *view_pointer) {
    float before[7], after[7];
    dxc_native_window_title_bar(view_pointer, before);
    double system = before[0] - before[1];
    NSButton *close = [window standardWindowButton:NSWindowCloseButton];
    double own = window.frame.size.height - NSMidY([close.superview convertRect:close.frame toView:nil]);
    NSRect frame = window.frame;
    NSString *title = window.title;

    dxc_native_window_set_bar_height(view_pointer, 36);
    check_bar(window, view_pointer, 18, 36, "asked for 36");
    dxc_native_window_title_bar(view_pointer, after);
    CHECK(after[2] == before[2] && after[3] == before[3] && after[6] == before[6],
          "the buttons' room along the bar and the plain bar are unchanged");
    [window setFrame:NSInsetRect(frame, -60, -70) display:YES];
    spin(0.1);
    check_bar(window, view_pointer, 18, 36, "after a resize");
    window.title = @"another title";
    spin(0.1);
    check_bar(window, view_pointer, 18, 36, "after a new title");
    NSNotification *note = [NSNotification notificationWithName:NSWindowWillEnterFullScreenNotification object:window];
    [window.delegate windowWillEnterFullScreen:note];
    dxc_native_window_title_bar(view_pointer, after);
    CHECK(after[0] == after[1], "full screen has no bar, got %.2f", after[0] - after[1]);
    [window.delegate windowDidExitFullScreen:note];
    spin(0.1);
    check_bar(window, view_pointer, 18, 36, "after full screen");

    dxc_native_window_set_bar_height(view_pointer, 10);
    check_bar(window, view_pointer, 14, 28, "a bar lower than the buttons need");
    dxc_native_window_set_bar_height(view_pointer, 400);
    check_bar(window, view_pointer, system / 2, system, "a bar taller than the system's");
    dxc_native_window_set_bar_height(view_pointer, 36);
    dxc_native_window_set_bar_height(view_pointer, 0);
    check_bar(window, view_pointer, own, system, "given back");
    window.title = title;
    [window setFrame:frame display:YES];
    spin(0.1);
    struct dxc_event event;
    while (dxc_native_poll_event(&event)) {}
}

/** Sends this process the event the Dock and a logout send. */
static void send_quit_event(void) {
    NSAppleEventDescriptor *event = [NSAppleEventDescriptor
        appleEventWithEventClass:kCoreEventClass
                         eventID:kAEQuitApplication
                targetDescriptor:[NSAppleEventDescriptor descriptorWithProcessIdentifier:getpid()]
                        returnID:kAutoGenerateReturnID
                   transactionID:kAnyTransactionID];
    [event sendEventWithOptions:NSAppleEventSendNoReply timeout:5 error:NULL];
}

static bool dxc_test_quitting;

// AppKit's own quit calls exit(0) from inside the pump, which would read as a pass.
static void fail_an_exit_inside_the_quit(void) {
    if (!dxc_test_quitting) return;
    fprintf(stderr, "FAIL: the quit ended the process instead of the loop\n");
    _exit(1);
}

// A quit from the system and one from the application menu both end the renderer's loop, which
// asks dxc_native_window_closed, and neither ends the process inside the pump.
static void check_quit(void) {
    atexit(fail_an_exit_inside_the_quit);
    dxc_test_quitting = true;
    dxc_native_install_menu("Example");
    NSMenu *menu = [NSApp.mainMenu itemAtIndex:0].submenu;
    NSMenuItem *quit = [menu itemAtIndex:menu.numberOfItems - 1];
    CHECK([quit.title isEqualToString:@"Quit Example"], "the last item is %s", quit.title.UTF8String);
    CHECK([quit.keyEquivalent isEqualToString:@"q"] &&
              quit.keyEquivalentModifierMask == NSEventModifierFlagCommand,
          "Quit is Command-Q");
    dxc_native_install_menu("");
    menu = [NSApp.mainMenu itemAtIndex:0].submenu;
    quit = [menu itemAtIndex:menu.numberOfItems - 1];
    NSString *own = NSRunningApplication.currentApplication.localizedName ?: NSProcessInfo.processInfo.processName;
    CHECK([quit.title isEqualToString:[@"Quit " stringByAppendingString:own]],
          "without a name the menu has the application's: %s", quit.title.UTF8String);
    for (int from_menu = 0; from_menu < 2; from_menu++) {
        struct dxc_native_window opened;
        NSWindow *window = open_styled(&styles[0], &opened);
        if (window == nil) break;
        CHECK(!dxc_native_window_closed(), "the loop runs before the quit");
        if (from_menu) [menu performActionForItemAtIndex:menu.numberOfItems - 1];
        else send_quit_event();
        for (int turn = 0; turn < 40 && !dxc_native_window_closed(); turn++) dxc_native_pump(0.05);
        CHECK(dxc_native_window_closed(), "%s ends the loop", from_menu ? "the menu's Quit" : "the quit event");
        dxc_native_window_close(opened.window, opened.view, opened.device, opened.queue, opened.layer);
    }
    dxc_test_quitting = false;
}

int main(void) {
    @autoreleasepool {
        [NSApplication sharedApplication];
        struct measured bars[3];
        NSWindow *windows[3];
        struct dxc_native_window opened[3];
        for (int index = 0; index < 3; index++) {
            windows[index] = open_styled(&styles[index], &opened[index]);
            if (windows[index] == nil) return 1;
            bars[index] = check_chrome(&styles[index], windows[index], opened[index].view);
        }
        CHECK(bars[0].bar_height > bars[1].bar_height,
              "the Normal bar is taller than the Simple one: %.2f against %.2f",
              bars[0].bar_height, bars[1].bar_height);
        NSInteger major = NSProcessInfo.processInfo.operatingSystemVersion.majorVersion;
        if (major >= 26) {
            CHECK(bars[0].close_min_x > bars[1].close_min_x,
                  "macOS %ld sets the Normal buttons further in: %.2f against %.2f",
                  (long)major, bars[0].close_min_x, bars[1].close_min_x);
        }
        // What a reader is told, walked in process: the three buttons of every window, and the
        // Kotlin side's checks (macosChromeFindings) read this same text.
        static char snapshot[1 << 20];
        int32_t length = dxc_native_accessibility_snapshot(snapshot, sizeof snapshot - 1);
        CHECK(length > 0 && length < (int32_t)sizeof snapshot, "the snapshot is %d bytes", length);
        if (length > 0 && length < (int32_t)sizeof snapshot) {
            snapshot[length] = 0;
            printf("%s", snapshot);
            CHECK(strstr(snapshot, "#macos\t") == snapshot, "the snapshot starts with the release");
            CHECK(strstr(snapshot, "AXCloseButton") != NULL, "a close button is in the snapshot");
            CHECK(strstr(snapshot, "AXMinimizeButton") != NULL, "a minimise button is in the snapshot");
        }
        check_accessibility(windows[0], opened[0].view);
        check_combobox(opened[1].view);
        check_row_count(opened[1].view);  // another window: the first keeps its form for the checks below
        check_slot_root(windows[0], opened[0].view);
        check_appearance(windows[0]);
        check_backing_change(windows[0], opened[0].view);
        check_event_time(windows[0], opened[0].view);
        check_title_bar_press(windows[0], opened[0].view);
        check_scroll_phases(windows[0], opened[0].view);
        check_function_keys(windows[0], opened[0].view);
        check_editing_shortcuts(windows[0], opened[0].view);
        check_modifier_keys(windows[0], opened[0].view);
        check_late_drag(windows[0], opened[0].view);
        check_right_click_menus(windows[0], opened[0].view);
        check_secure_text_input(windows[0], opened[0].view);
        check_popup_menu();
        check_bar_height(windows[0], opened[0].view);
        check_layer_resize_sync(opened[0].view);
        check_one_step_vertical_resize_title_bar(windows[0], opened[0].view);
        for (int index = 0; index < 3; index++) {
            check_full_screen(&styles[index], windows[index], opened[index].view, NO);
            check_full_screen(&styles[index], windows[index], opened[index].view, YES);
        }
        for (int index = 0; index < 3; index++) {
            dxc_native_window_close(opened[index].window, opened[index].view,
                                    opened[index].device, opened[index].queue, opened[index].layer);
        }
        check_appkit_cursors();
        check_close_and_veto();
        check_quit();
    }
    if (failures > 0) {
        fprintf(stderr, "%d check(s) failed\n", failures);
        return 1;
    }
    printf("appkit window chrome and accessibility: ok\n");
    return 0;
}
