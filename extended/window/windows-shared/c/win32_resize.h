#ifndef DXC_WIN32_RESIZE_H
#define DXC_WIN32_RESIZE_H

#include <stdint.h>

// What the window knows about its own size, and about being dragged by an edge.
//
// Kept apart from the window because none of it needs one. Every decision here is
// arithmetic on five numbers, and a machine with no Windows on it can still compile this
// header and check that the arithmetic says what it should. What the answers lead to, a
// swapchain refitted and a frame drawn, is the only part that needs the platform.

/**
 * The size the window has been given, the size it is drawn at, and whether a drag is on.
 *
 * The two sizes are apart because they disagree for as long as it takes to refit the
 * swapchain, and because a refit can be refused: the size a frame is drawn at is the one
 * the swapchain was actually made, never the one that was asked for.
 */
struct dxc_resize {
    // The size the client area was last reported to be, in pixels, waiting for a frame
    // to fit the swapchain to it. Zero once it has been taken.
    int32_t wanted_width;
    int32_t wanted_height;
    // The size the swapchain was last made, which is the size a frame is drawn at.
    int32_t fitted_width;
    int32_t fitted_height;
    // Between the reader taking hold of the window's edge and letting go of it. Windows
    // runs a loop of its own for the whole of that, inside the handler for the press
    // that began it, so the renderer's frame loop gets no turn from the first press to
    // the last release.
    int dragging;
    // Sizes refused in a row (no texture to draw them into), since the last one that was
    // fitted or the last size the window was given.
    int32_t refusals;
};

// How many frames in a row ask again for a size that was refused, before the window waits
// for the next size it is given. Enough for a refusal that passes (memory short for a
// moment); few enough that one that does not pass is not a frame asked for and refused for
// ever.
#define DXC_RESIZE_RETRIES 3

/** Writes down a size the window has just been given. */
static void dxc_resize_note(struct dxc_resize *resize, int32_t width, int32_t height) {
    resize->wanted_width = width;
    resize->wanted_height = height;
    resize->refusals = 0;
}

/**
 * Takes the size the next frame has to be drawn at.
 *
 * Zero when there is nothing to do, which is the ordinary answer: a window that is not
 * being resized has been given no size, and a window that has just been shown reports the
 * size its swapchain was already made at. The note is cleared either way, because a size
 * that matches what is already fitted has been dealt with by being read.
 */
static int dxc_resize_take(struct dxc_resize *resize, int32_t *width, int32_t *height) {
    int32_t wanted_width = resize->wanted_width;
    int32_t wanted_height = resize->wanted_height;
    if (wanted_width <= 0 || wanted_height <= 0) {
        return 0;
    }
    resize->wanted_width = 0;
    resize->wanted_height = 0;
    if (wanted_width == resize->fitted_width && wanted_height == resize->fitted_height) {
        return 0;
    }
    *width = wanted_width;
    *height = wanted_height;
    return 1;
}

/**
 * Records the size frames are drawn at.
 *
 * Called where the texture for a new size was made and where the swapchain was first
 * created, and nowhere else. A refusal leaves this as it was, so the window carries on
 * drawing at the size it has rather than at the size it was denied.
 */
static void dxc_resize_fitted(struct dxc_resize *resize, int32_t width, int32_t height) {
    resize->fitted_width = width;
    resize->fitted_height = height;
    resize->refusals = 0;
}

/**
 * The size [width] by [height] was refused: the texture a frame of that size is drawn into
 * could not be made, which leaves the window drawn at the size it was.
 *
 * The size was taken, so nothing would ask for it again. So the size is
 * written down again for the next frame to ask for, and the answer says whether to ask for
 * that frame now: one for the first DXC_RESIZE_RETRIES refusals in a row, then zero, and the
 * window waits for the next size it is given. A size that arrived meanwhile is kept.
 */
static int dxc_resize_refused(struct dxc_resize *resize, int32_t width, int32_t height) {
    if (resize->refusals >= DXC_RESIZE_RETRIES) {
        return 0;
    }
    resize->refusals++;
    if (resize->wanted_width <= 0 || resize->wanted_height <= 0) {
        resize->wanted_width = width;
        resize->wanted_height = height;
    }
    return 1;
}

// How much wider or taller than it needs to be a draw texture may stay before it is made again.
#define DXC_TEXTURE_SLACK 512

/** The side of a draw texture for [needed] pixels: rounded up to 256, so a small change keeps it. */
static int32_t dxc_texture_side(int32_t needed) {
    return (needed + 255) / 256 * 256;
}

/**
 * Whether a draw texture of [have_width] by [have_height] is kept for a frame of [width] by
 * [height]: the frame fits, and the texture is not much larger than it.
 *
 * It is the window's size and not the monitor's. Frames of a size that is changing are drawn on
 * the CPU and never reach this texture, so it is made again once when a drag ends, however many
 * steps the drag had, and a small window on a 4K monitor does not hold 32 MB for it.
 */
static int dxc_texture_keeps(int32_t have_width, int32_t have_height, int32_t width, int32_t height) {
    return have_width >= width && have_height >= height &&
           have_width - dxc_texture_side(width) <= DXC_TEXTURE_SLACK &&
           have_height - dxc_texture_side(height) <= DXC_TEXTURE_SLACK;
}

/** The reader has taken hold of the window's edge. */
static void dxc_resize_begin_drag(struct dxc_resize *resize) {
    resize->dragging = 1;
}

/** The reader has let go of it. */
static void dxc_resize_end_drag(struct dxc_resize *resize) {
    resize->dragging = 0;
}

/**
 * Whether a size arriving now has to be drawn where it arrives.
 *
 * True inside a drag and false outside one. Outside, writing the size down is enough: the
 * frame loop is running and the next frame takes it. Inside, there is no next frame until
 * the reader lets go, so a size left for the frame loop is a size nothing draws, and what
 * the screen shows for the length of the drag is the last frame stretched to fit.
 */
static int dxc_resize_draw_here(const struct dxc_resize *resize) {
    return resize->dragging;
}

/**
 * Whether a size the window is about to be given has to be drawn before it is given.
 *
 * Asked from WM_NCCALCSIZE, which knows the new client size before the window has it. A
 * size given outside a drag (maximise, restore, a snap, any SetWindowPos) is applied to
 * the window first and reaches WM_SIZE only afterwards, and whatever WM_SIZE then draws
 * takes as long as a frame takes. For that long DWM can compose the new rectangle with
 * the picture drawn for the old one, cut by the new rectangle. Drawing the frame here,
 * before the rectangle changes, leaves WM_SIZE only the commit, which is short enough to
 * land before DWM composes again.
 *
 * Resize frames are drawn on the CPU (the renderer draws them into the bitmap the window
 * writes into its composition surface). Only outside a drag (the drag draws in WM_SIZE, and
 * a draw here would wait one composition per step), never while a frame is already being
 * drawn, never for an empty client area (minimised), and only for a size that differs
 * from the one the window has now and from the one last shown.
 */
static int dxc_resize_predraw_wanted(const struct dxc_resize *resize, int drawing,
                                     int32_t width, int32_t height, int32_t current_width,
                                     int32_t current_height, int32_t shown_width,
                                     int32_t shown_height) {
    if (drawing || resize->dragging || width <= 0 || height <= 0) {
        return 0;
    }
    if (width == current_width && height == current_height) {
        return 0;
    }
    return width != shown_width || height != shown_height;
}

/**
 * Whether a step of a drag has to be drawn before the window takes the step's size.
 *
 * Asked from WM_NCCALCSIZE too, inside a drag. A step drawn in WM_SIZE is drawn after the
 * window has the new rectangle, and the draw takes several milliseconds (4 to 6 on a CI
 * runner). A composition that falls in that time shows the new rectangle with the picture
 * of the step before: where the window got smaller, the old picture cut by the new
 * rectangle, its right or bottom edge missing (issue 245; 26 of the 29 faulty frames of one
 * run were composed between WM_SIZE and the copy). Drawn here instead, into the bitmap,
 * while the window still has the old rectangle and the old picture, the step leaves WM_SIZE
 * only the copy, a fraction of a millisecond.
 *
 * Only inside a drag, never while a frame is being drawn, never for
 * an empty client area, only for a size that differs from the one the window has, and not
 * where [enabled] is 0 (the window always passes 1; the tests pass 0).
 */
static int dxc_resize_drag_predraw_wanted(const struct dxc_resize *resize, int drawing,
                                          int enabled, int32_t width, int32_t height,
                                          int32_t current_width, int32_t current_height) {
    if (!enabled || drawing || !resize->dragging || width <= 0 || height <= 0) {
        return 0;
    }
    return width != current_width || height != current_height;
}

// The first build of the Windows 11 generation of the desktop compositor. Server 2022
// (20348) and every Windows 10 are below it; Windows 11 and Server 2025 (26100) are not.
#define DXC_WINDOWS_11_BUILD 22000

/**
 * A frame drawn ahead of a size change and waiting for the size to arrive, or nothing
 * (both zero).
 */
struct dxc_predrawn {
    int32_t width;
    int32_t height;
};

/** Writes down that a frame of [width] by [height] is drawn and waiting to be shown. */
static void dxc_predrawn_set(struct dxc_predrawn *predrawn, int32_t width, int32_t height) {
    predrawn->width = width;
    predrawn->height = height;
}

/**
 * Takes the waiting frame for a size that has just arrived: one when it was drawn at
 * exactly that size, so it is shown as it is, and zero otherwise, so a frame is drawn for
 * the size as usual. The waiting frame is gone either way: a frame drawn for a size the
 * window did not get is a frame nobody may show.
 */
static int dxc_predrawn_take(struct dxc_predrawn *predrawn, int32_t width, int32_t height) {
    int match = predrawn->width > 0 && predrawn->height > 0 && predrawn->width == width &&
                predrawn->height == height;
    predrawn->width = 0;
    predrawn->height = 0;
    return match;
}

#endif
