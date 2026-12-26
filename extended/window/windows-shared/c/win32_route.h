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
// visual is taken off the window; the visual comes back once DWM has composed the new size.
//
// Every size change goes the same way, an edge drag's steps and a maximise, a restore or a snap:
// - WM_NCCALCSIZE, before the window takes the size: the picture at the size the window still
//   has is painted into the redirection surface and the visual is taken off (the first step of a
//   change only); the frame of the new size is drawn into the bitmap; DWM is waited for once
//   (DwmFlush), and past its next composition when that is too near for what follows
//   (dxc_route_step_wait_ms).
// - WM_SIZE copies the frame into the redirection surface. The size and the copy are a few
//   milliseconds apart, and the wait has put them between two compositions.
// - The visual comes back afterwards: outside a drag on a later turn of the message loop, once
//   DWM has composed the new size, and after a drag at WM_EXITSIZEMOVE.
//
// The visual never comes back in the same step as a size. That was tried (#459): the commit and
// the rectangle are two changes to DWM, and whichever way they were timed, some compositions took
// one without the other. The commit was issued up to 1 ms before the size and still missed it
// (run 51955920217: 6 of 988 handoffs showed the old picture in the new size), and once the
// commit was taken first (run 51839480431: the new picture in the old size).
//
// Both handoffs show the same picture at the same size on either side, so a composition that
// falls between the two changes of a handoff shows nothing wrong. Frames go back to the GPU on
// the next turn of the message loop after the visual is back.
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
};

struct dxc_route {
    int sink;
    // The size of the picture last painted into the redirection surface, 0 x 0 for none.
    int32_t painted_width;
    int32_t painted_height;
    // Between WM_ENTERSIZEMOVE and WM_EXITSIZEMOVE.
    int dragging;
};

/**
 * WM_NCCALCSIZE (or WM_WINDOWPOSCHANGING) with the client size the window has and the one it is
 * about to take. A different size while frames go to the visual asks for the handoff to the
 * redirection surface, before the window takes it; anything else asks for nothing.
 */
static int dxc_route_size_change(const struct dxc_route *route, int32_t now_width, int32_t now_height,
                                 int32_t new_width, int32_t new_height) {
    if (new_width == now_width && new_height == now_height) return DXC_ROUTE_NOTHING;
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
}

/** A frame of [width] x [height] was painted into the redirection surface (WM_SIZE). */
static void dxc_route_painted(struct dxc_route *route, int32_t width, int32_t height) {
    if (route->sink != DXC_ROUTE_REDIRECTION) return;
    route->painted_width = width;
    route->painted_height = height;
}

/** Where a frame drawn now goes. */
static int dxc_route_sink_now(const struct dxc_route *route) {
    return route->sink;
}

/**
 * A size DWM has composed (outside a drag, on a later turn of the message loop) or the end of a
 * drag (WM_EXITSIZEMOVE), with the window's client size now. Back to the visual only when no drag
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
}

static void dxc_route_drag(struct dxc_route *route, int dragging) {
    route->dragging = dragging != 0;
}

/**
 * The time a size change needs between the end of its DwmFlush and its copy in WM_SIZE, in ms.
 * In that time the window has its new size and still the old picture. Two probe runs put it at
 * 2.4 and 3.7 ms in the middle of their steps (compose-rust#1175).
 */
#define DXC_ROUTE_STEP_NEEDS_MS 5.0

/**
 * How long a size change waits, at [now], before the window takes its size, so that DWM does not
 * compose between the new size and the copy: past DWM's next composition when that is nearer
 * than the change [needs], and not at all otherwise. DwmFlush can return late, just before the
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
