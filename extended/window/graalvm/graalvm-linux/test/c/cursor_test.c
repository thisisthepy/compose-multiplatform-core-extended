/*
 * The pointer by CSS cursor keyword (#283, FR-47.1), played against x11_window.c itself.
 * X11Window.setCursorShape hands over CursorShape.x11Font: a glyph of the X cursor font, or -1
 * for CursorShape.None. Every glyph of the font is set here, which covers every keyword without
 * a second copy of common's table, and what the server shows over the window is read back
 * through XFixes: a glyph is a cursor with something drawn, -1 a cursor with nothing drawn.
 * Asking for the glyph the pointer already has sends nothing to the server, and the six shapes
 * of the older dxc_native_set_cursor land on their glyphs.
 *
 * Needs a display (CI runs it under Xvfb) and XFixes. Exit status 0 means every check passed.
 */
#include "../../c/x11_window.c"

#include <X11/extensions/Xfixes.h>

static int failures;

#define CHECK(condition, message) \
    do { if (!(condition)) { fprintf(stderr, "FAIL: %s\n", message); failures++; } } while (0)

static void settle(void) {
    for (int i = 0; i < 30; i++) dxc_native_pump(0.01);
    struct dxc_event record;
    while (dxc_native_poll_event(&record)) {}
}

/* The cursor the server shows now: its serial, and whether any of its pixels can be seen. */
static int shown(unsigned long *serial) {
    XSync(dxc_display, False);
    XFixesCursorImage *image = XFixesGetCursorImage(dxc_display);
    if (image == NULL) return -1;
    int visible = 0;
    for (int i = 0; i < image->width * image->height; i++) {
        if ((image->pixels[i] >> 24) & 0xff) { visible = 1; break; }
    }
    if (serial != NULL) *serial = image->cursor_serial;
    XFree(image);
    return visible;
}

int main(void) {
    /* A theme may draw a glyph as an animation (the watch), and the server reports an animated cursor to
       XFixes as one empty pixel. libXcursor loads the first frame alone with this. */
    setenv("XCURSOR_ANIM", "0", 1);
    struct dxc_native_window w;
    if (dxc_native_window_open("cursor", 320, 240, &w) != 0) {
        fprintf(stderr, "FAIL: no window\n");
        return 1;
    }
    settle();
    int event_base = 0, error_base = 0;
    if (!XFixesQueryExtension(dxc_display, &event_base, &error_base)) {
        fprintf(stderr, "FAIL: no XFixes\n");
        return 1;
    }
    int major = 4, minor = 0;
    XFixesQueryVersion(dxc_display, &major, &minor);
    /* The pointer over the window, so the cursor the window defines is the one shown. */
    XWarpPointer(dxc_display, None, dxc_window, 0, 0, 0, 0, 100, 100);
    settle();

    /* Every glyph of the cursor font: set, made once, and drawn. */
    char message[128];
    for (int32_t glyph = 0; glyph < XC_num_glyphs; glyph += 2) {
        dxc_native_set_cursor_font(glyph);
        snprintf(message, sizeof message, "glyph %d is the pointer's", glyph);
        CHECK(dxc_cursor_glyph == glyph, message);
        snprintf(message, sizeof message, "glyph %d made a cursor", glyph);
        CHECK(dxc_cursors[glyph] != None, message);
        snprintf(message, sizeof message, "glyph %d shows something", glyph);
        CHECK(shown(NULL) == 1, message);
    }

    /* Two different glyphs are two different cursors on the screen. */
    unsigned long arrow = 0, beam = 0;
    dxc_native_set_cursor_font(XC_left_ptr);
    shown(&arrow);
    dxc_native_set_cursor_font(XC_xterm);
    shown(&beam);
    CHECK(arrow != beam, "the I-beam is not the arrow on the screen");

    /* The glyph the pointer already has: nothing is sent. */
    XSync(dxc_display, False);
    unsigned long before = XNextRequest(dxc_display);
    dxc_native_set_cursor_font(XC_xterm);
    CHECK(XNextRequest(dxc_display) == before, "the same glyph again sent a request");

    /* -1 (CursorShape.None) hides the pointer, and the next glyph shows it again. */
    dxc_native_set_cursor_font(-1);
    CHECK(dxc_cursor_glyph == -1, "-1 is the pointer's");
    CHECK(dxc_blank_cursor != None, "-1 made the blank cursor");
    CHECK(shown(NULL) == 0, "-1 shows nothing");
    XSync(dxc_display, False);
    before = XNextRequest(dxc_display);
    dxc_native_set_cursor_font(-1);
    CHECK(XNextRequest(dxc_display) == before, "hidden again sent a request");
    dxc_native_set_cursor_font(XC_hand2);
    CHECK(shown(NULL) == 1, "the next glyph shows the pointer again");

    /* A number that is no glyph is the arrow. */
    dxc_native_set_cursor_font(XC_num_glyphs);
    CHECK(dxc_cursor_glyph == XC_left_ptr, "past the font is the arrow");
    dxc_native_set_cursor_font(-2);
    CHECK(dxc_cursor_glyph == XC_left_ptr, "below -1 is the arrow");

    /* The six shapes of the older call, each the glyph it always was. */
    const int32_t six[] = {
        XC_left_ptr, XC_hand2, XC_xterm, XC_crosshair, XC_sb_h_double_arrow, XC_sb_v_double_arrow,
    };
    for (int32_t shape = 5; shape >= 0; shape--) {
        dxc_native_set_cursor(shape);
        snprintf(message, sizeof message, "the old shape %d is glyph %d", shape, six[shape]);
        CHECK(dxc_cursor_glyph == six[shape], message);
    }
    dxc_native_set_cursor_font(-1);
    dxc_native_set_cursor(99);
    CHECK(dxc_cursor_glyph == XC_left_ptr, "an unknown old shape is the arrow");
    CHECK(shown(NULL) == 1, "and shows the pointer");

    if (failures > 0) {
        fprintf(stderr, "%d check(s) failed\n", failures);
        return 1;
    }
    fprintf(stderr, "cursor_test: every glyph, the hidden pointer and the six old shapes passed\n");
    return 0;
}
