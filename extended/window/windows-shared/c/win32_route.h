#ifndef DXC_WIN32_ROUTE_H
#define DXC_WIN32_ROUTE_H

#include <stdint.h>

// Where the window's frames go, and when they change place (#319).
//
// At rest every frame goes to the DirectComposition visual. A size change (an edge drag, a
// maximise, a restore, a snap, a change of DPI) gets no resize token outside the size-move
// loop, so a commit and the window's rectangle reach DWM as two changes and land a
// composition apart. The window's GDI redirection surface is resized by DWM together with the
// window, and a frame copied into it before WM_SIZE returns lands with the new rectangle. So
// for the length of a size change the frames are painted into the redirection surface, and the
// visual is taken off the window; the visual comes back with the first frame of the new size
// (outside a drag before the window takes it, below; after a drag once it ends).
//
// A paint into the redirection surface does not bring the new rectangle onto the screen by
// itself: DWM composes the new rectangle at its first composition after the window took it,
// with the old picture (a shrink shows the old picture cut and the new area see-through; DWM's
// own, not user32's copy: neither WVR_VALIDRECTS nor SWP_NOCOPYBITS changed it, run
// 48244763761), unless the visual's commit of the new frame has been taken by then. DWM mostly
// holds the new rectangle until the window's commit is taken, not always; the rectangle follows
// the end of WM_NCCALCSIZE by about 1.5 ms. So outside a drag the visual comes back before the window
// takes the size: in WM_NCCALCSIZE the frame of the new size is drawn, written into the
// composition surface, DWM is waited for once (DwmFlush, as before every drag step), and the
// visual is put back with that frame in a commit that is not waited for. It cannot be taken
// before the rectangle changes, and it is already on its way when DWM first composes the new
// rectangle. Run 48230774346, states runs on both runners: back in WM_NCCALCSIZE after a
// DwmFlush, 0 of 96 size changes wrong on windows-2022 and 5 of 96 on windows-2025; with the
// DwmFlush and the visual back after WM_SIZE, 5 and 5 of 96; with neither, 5 and 19 of 192.
// Earlier, writing the frame into the composition surface after WM_SIZE (a composition or two)
// made the commit late for nearly half of all size changes (run 48211093663: 295 of 505).
//
// When the commit is issued, after that DwmFlush, depends on the Windows build: the two desktop
// compositors the CI runners have treat a commit taken next to the new rectangle differently.
// Run 48247728480, 8 states runs a way (96 size changes) on each runner, every way with DWM's
// takes of the commit watched:
// - issued right after the DwmFlush returns: 0 wrong on windows-2022 (Server 2022, build
//   20348), 5 on windows-2025 (Server 2025, build 26100), each wrong one a commit DWM took in
//   about the composition that first showed the new rectangle;
// - issued 8 ms before DWM's next composition: 0 on windows-2025, 9 on windows-2022, where the
//   commit was then taken in the very first composition after it was issued (7.6 ms), together
//   with the new rectangle; 4 ms before: 0 and 7.
// So the commit lead is chosen by build: from build 22000 (the Windows 11 generation of the
// compositor, Server 2025 included) the commit is issued 8 ms before DWM's next composition
// (its last composition plus its refresh period, DwmGetCompositionTimingInfo), waited for at
// most one refresh period; below it, or where the build cannot be read, right after the
// DwmFlush. On a real screen (the Windows 11 ARM VM, build 26100, 2026-12-11) the old picture
// in the new rectangle was seen for one recorded frame (about 27 ms) at a left-half snap by
// keyboard with the commit issued right after the DwmFlush.
//
// Both handoffs show the same picture at the same size on either side, so a composition that
// falls between the two changes of a handoff shows nothing wrong:
// - to the redirection surface, before the window takes a new size: the picture at the size
//   the window still has is painted into the redirection surface first, then the visual is
//   taken off and DWM has composed that, then the window takes the size;
// - back to the visual with the first frame of the new size, as soon as there is one: outside a
//   drag in WM_NCCALCSIZE, with the frame drawn and written ahead there (above); when none was
//   (restored from minimised, a size other than the one drawn ahead) in WM_SIZE, once that
//   frame is in the redirection surface; after a drag at WM_EXITSIZEMOVE, with a frame of the
//   size it ended at. Frames go back to the GPU on the next turn of the message loop.
//
// A drag on Windows 11 is the exception (compose-rust#364). Inside the size-move loop, and only
// there, Windows hands out a resize token with each new size, and a commit that carries it is
// composed together with the window's rectangle however late it comes. So where the window can
// make such a commit, a drag's frames stay on the visual: each step's frame is committed with
// the step's token, after the step before it was composed. Painting into the redirection surface
// leaves the new rectangle with the old picture between the size and the copy, a gap of 2 to
// 4 ms in most steps and 40 ms in one that stalled (compose-rust#1175), which no wait can close.
// The first step that gets no token ends this for the rest of its drag: the next step hands the
// frames to the redirection surface, as every drag does where there is no such commit.
//
// Pure arithmetic on a few numbers, so it compiles and is tested anywhere; what the answers lead
// to (a copy, a commit, a wait) is the window's.

enum dxc_route_sink {
    DXC_ROUTE_COMPOSITION = 0,
    DXC_ROUTE_REDIRECTION = 1,
};

enum dxc_route_step {
    DXC_ROUTE_NOTHING = 0,
    // Paint the picture at the window's present size into the redirection surface (when it
    // has one: not while minimised), take the visual off, wait until DWM has composed that.
    DXC_ROUTE_TO_REDIRECTION = 1,
    // Put the visual back, in the commit of a frame of the window's size.
    DXC_ROUTE_TO_COMPOSITION = 2,
    // Write the frame of the size the window is about to take into the composition surface
    // now, wait for a composition, and put the visual back with it, before the window takes it.
    DXC_ROUTE_WRITE_AHEAD = 3,
};

struct dxc_route {
    int sink;
    // The size of the picture last painted into the redirection surface, 0 x 0 for none.
    int32_t painted_width;
    int32_t painted_height;
    // The size of the frame written ahead into the composition surface, 0 x 0 for none or when
    // a frame was drawn after it.
    int32_t written_width;
    int32_t written_height;
    // The size the visual came back at in WM_NCCALCSIZE, until WM_SIZE of that size; 0 x 0 for none.
    int32_t ahead_width;
    int32_t ahead_height;
    // Between WM_ENTERSIZEMOVE and WM_EXITSIZEMOVE.
    int dragging;
    // This drag's steps are committed with their resize tokens, so frames stay on the visual.
    int bound;
};

/**
 * WM_NCCALCSIZE (or WM_WINDOWPOSCHANGING) with the client size the window has and the one it is
 * about to take. A different size while frames go to the visual asks for the handoff to the
 * redirection surface, before the window takes it; anything else asks for nothing, a step of a
 * bound drag included.
 */
static int dxc_route_size_change(const struct dxc_route *route, int32_t now_width, int32_t now_height,
                                 int32_t new_width, int32_t new_height) {
    if (new_width == now_width && new_height == now_height) return DXC_ROUTE_NOTHING;
    if (route->bound) return DXC_ROUTE_NOTHING;
    return route->sink == DXC_ROUTE_COMPOSITION ? DXC_ROUTE_TO_REDIRECTION : DXC_ROUTE_NOTHING;
}

/** Whether the handoff to the redirection surface paints the present picture first. */
static int dxc_route_copy_wanted(int32_t now_width, int32_t now_height) {
    return now_width > 0 && now_height > 0;
}

/** The handoff to the redirection surface is done, with the picture at [width] x [height]. */
static void dxc_route_on_redirection(struct dxc_route *route, int32_t width, int32_t height) {
    route->sink = DXC_ROUTE_REDIRECTION;
    route->painted_width = dxc_route_copy_wanted(width, height) ? width : 0;
    route->painted_height = dxc_route_copy_wanted(width, height) ? height : 0;
    route->written_width = 0;
    route->written_height = 0;
    route->ahead_width = 0;
    route->ahead_height = 0;
}

/** A frame of [width] x [height] was painted into the redirection surface (WM_SIZE). */
static void dxc_route_painted(struct dxc_route *route, int32_t width, int32_t height) {
    if (route->sink != DXC_ROUTE_REDIRECTION) return;
    route->painted_width = width;
    route->painted_height = height;
}

/** A frame was drawn: whatever was written ahead is no longer the latest picture. */
static void dxc_route_drew(struct dxc_route *route) {
    route->written_width = 0;
    route->written_height = 0;
}

/**
 * WM_NCCALCSIZE, once the frame of the size the window is about to take is drawn: while frames
 * go to the redirection surface outside a drag, asks for it to be written into the composition
 * surface now.
 */
static int dxc_route_ahead(const struct dxc_route *route) {
    if (route->sink != DXC_ROUTE_REDIRECTION || route->dragging) return DXC_ROUTE_NOTHING;
    return DXC_ROUTE_WRITE_AHEAD;
}

/** The frame of [width] x [height] is in the composition surface, not yet shown. */
static void dxc_route_written(struct dxc_route *route, int32_t width, int32_t height) {
    route->written_width = width;
    route->written_height = height;
}

/**
 * Whether the visual can come back at [width] x [height] with the frame written ahead, which is
 * then the latest frame and the one in the redirection surface, without writing it again.
 */
static int dxc_route_written_ahead(const struct dxc_route *route, int32_t width, int32_t height) {
    return route->sink == DXC_ROUTE_REDIRECTION && width > 0 && height > 0 && route->written_width == width &&
           route->written_height == height && route->painted_width == width && route->painted_height == height;
}

/**
 * The visual is back in WM_NCCALCSIZE with the frame of [width] x [height] written ahead, in a
 * commit not waited for, before the window takes that size.
 */
static void dxc_route_back_ahead(struct dxc_route *route, int32_t width, int32_t height) {
    route->sink = DXC_ROUTE_COMPOSITION;
    route->ahead_width = width;
    route->ahead_height = height;
}

/**
 * WM_SIZE of [width] x [height]: whether its frame is still to be put where frames go. Not when
 * the visual came back ahead with the frame of that size, which is then on its way already.
 */
static int dxc_route_copy_on_size(struct dxc_route *route, int32_t width, int32_t height) {
    int shown = route->ahead_width == width && route->ahead_height == height && width > 0 && height > 0;
    route->ahead_width = 0;
    route->ahead_height = 0;
    return !shown;
}

/** Where a frame drawn now goes. */
static int dxc_route_sink_now(const struct dxc_route *route) {
    return route->sink;
}

/**
 * A size with no frame brought back ahead (WM_SIZE outside a drag) or the end of a drag
 * (WM_EXITSIZEMOVE), with the window's client size now. Back to the visual only when no drag
 * is on and the redirection surface holds a frame of exactly that size.
 */
static int dxc_route_settled(const struct dxc_route *route, int32_t client_width, int32_t client_height) {
    if (route->sink != DXC_ROUTE_REDIRECTION || route->dragging) return DXC_ROUTE_NOTHING;
    if (client_width <= 0 || client_height <= 0) return DXC_ROUTE_NOTHING;
    if (route->painted_width != client_width || route->painted_height != client_height) return DXC_ROUTE_NOTHING;
    return DXC_ROUTE_TO_COMPOSITION;
}

/** The visual is back, in the commit of a frame of the settled size. */
static void dxc_route_on_composition(struct dxc_route *route) {
    route->sink = DXC_ROUTE_COMPOSITION;
    route->written_width = 0;
    route->written_height = 0;
}

static void dxc_route_drag(struct dxc_route *route, int dragging) {
    route->dragging = dragging != 0;
    route->bound = 0;
}

/**
 * A drag has begun on a window that [can] commit a frame with a resize token: its steps are
 * bound, unless frames are not on the visual (an earlier size has not settled).
 */
static void dxc_route_bind(struct dxc_route *route, int can) {
    route->bound = can && route->dragging && route->sink == DXC_ROUTE_COMPOSITION;
}

/** Whether a drag step's frame is committed with its size. */
static int dxc_route_is_bound(const struct dxc_route *route) {
    return route->bound;
}

/**
 * The window took a new size and Windows [gave] a resize token for it or did not. One when the
 * step's commit is to carry it. No token ends the binding for the rest of the drag.
 */
static int dxc_route_step_token(struct dxc_route *route, int gave) {
    if (!route->bound) return 0;
    if (!gave) route->bound = 0;
    return route->bound;
}

/**
 * How long before DWM's next composition the ahead commit is issued, by Windows build (the
 * header comment, run 48247728480): 8 ms from build 22000, 0 (right after the DwmFlush) below
 * it and where the build is unknown (0).
 */
static double dxc_route_commit_lead_ms(uint32_t build) {
    return build >= 22000 ? 8.0 : 0.0;
}

/**
 * How long to wait, at [now], before issuing a commit [lead] ms before DWM's next composition,
 * given its last composition at [composed] and its refresh [period] (all ms). Zero for no lead
 * or no timing; less than one period otherwise.
 */
static double dxc_route_commit_wait_ms(double now, double composed, double period, double lead) {
    if (lead <= 0.0 || period <= 0.0) return 0.0;
    double next = composed + period;
    while (next <= now) next += period;
    double from = next - lead;
    if (from < now) from += period;
    return from - now;
}

/**
 * The time a drag step needs between the end of its DwmFlush and its copy in WM_SIZE, in ms.
 * In that time the window has its new size and still the old picture. Two probe runs put it at
 * 2.4 and 3.7 ms in the middle of their steps (compose-rust#1175).
 */
#define DXC_ROUTE_STEP_NEEDS_MS 5.0

/**
 * How long a drag step waits, at [now], before the window takes its size, so that DWM does not
 * compose between the new size and the copy: past DWM's next composition when that is nearer
 * than the step [needs], and not at all otherwise. DwmFlush can return late, just before the
 * next composition. [composed] is any composition, one that was or one to come (DWM gives the
 * next one as often as the last), and [period] the refresh (all ms). A
 * display too fast to have [needs] in half a period is given half a period.
 */
static double dxc_route_step_wait_ms(double now, double composed, double period, double needs) {
    if (needs <= 0.0 || period <= 0.0) return 0.0;
    double next = composed + period;
    while (next <= now) next += period;
    while (next - period > now) next -= period;
    double left = next - now;
    return left < (needs < period / 2.0 ? needs : period / 2.0) ? left : 0.0;
}

#endif
