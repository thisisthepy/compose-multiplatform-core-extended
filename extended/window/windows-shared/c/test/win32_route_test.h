// Tests of win32_route.h, the route of the window's frames during a size change (#319). Pure
// C: included by win32_shared_test.c, which defines CHECK and counts failures, and compilable
// with any C compiler, Windows or not.
#ifndef DXC_WIN32_ROUTE_TEST_H
#define DXC_WIN32_ROUTE_TEST_H

#include "../win32_route.h"

// Restored 624x472 -> maximised 1024x720 -> restored: the handoff before the rectangle, every
// frame of the change into the redirection surface, back to the visual once it holds the size.
static void route_maximise_and_restore(void) {
    struct dxc_route route = {0};
    CHECK(dxc_route_sink_now(&route) == DXC_ROUTE_COMPOSITION);
    CHECK(dxc_route_settled(&route, 624, 472) == DXC_ROUTE_NOTHING);
    CHECK(dxc_route_size_change(&route, 624, 472, 1024, 720) == DXC_ROUTE_TO_REDIRECTION);
    CHECK(dxc_route_copy_wanted(624, 472));
    dxc_route_on_redirection(&route, 624, 472);
    CHECK(dxc_route_sink_now(&route) == DXC_ROUTE_REDIRECTION);
    // The redirection surface holds the old size: not settled at the new one yet.
    CHECK(dxc_route_settled(&route, 1024, 720) == DXC_ROUTE_NOTHING);
    // A second change in the same size change asks for no second handoff.
    CHECK(dxc_route_size_change(&route, 624, 472, 1024, 720) == DXC_ROUTE_NOTHING);
    dxc_route_painted(&route, 1024, 720);
    CHECK(dxc_route_settled(&route, 1024, 720) == DXC_ROUTE_TO_COMPOSITION);
    dxc_route_on_composition(&route);
    CHECK(dxc_route_sink_now(&route) == DXC_ROUTE_COMPOSITION);
    // Restore: the same both ways.
    CHECK(dxc_route_size_change(&route, 1024, 720, 624, 472) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 1024, 720);
    CHECK(dxc_route_settled(&route, 624, 472) == DXC_ROUTE_NOTHING);
    dxc_route_painted(&route, 624, 472);
    CHECK(dxc_route_settled(&route, 624, 472) == DXC_ROUTE_TO_COMPOSITION);
}

// Snap to the left half (496x712) and back: one handoff each way, whatever the two sides do.
static void route_snap_and_back(void) {
    struct dxc_route route = {0};
    CHECK(dxc_route_size_change(&route, 624, 472, 496, 712) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 624, 472);
    dxc_route_painted(&route, 496, 712);
    CHECK(dxc_route_settled(&route, 496, 712) == DXC_ROUTE_TO_COMPOSITION);
    dxc_route_on_composition(&route);
    CHECK(dxc_route_size_change(&route, 496, 712, 624, 472) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 496, 712);
    dxc_route_painted(&route, 624, 472);
    CHECK(dxc_route_settled(&route, 624, 472) == DXC_ROUTE_TO_COMPOSITION);
}

// A drag: one handoff at its first step, every step painted, no return until the drag ends.
static void route_drag(void) {
    struct dxc_route route = {0};
    dxc_route_drag(&route, 1);
    CHECK(dxc_route_size_change(&route, 624, 472, 640, 472) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 624, 472);
    dxc_route_painted(&route, 640, 472);
    CHECK(dxc_route_settled(&route, 640, 472) == DXC_ROUTE_NOTHING);
    CHECK(dxc_route_size_change(&route, 640, 472, 700, 472) == DXC_ROUTE_NOTHING);
    dxc_route_painted(&route, 700, 472);
    dxc_route_drag(&route, 0);
    CHECK(dxc_route_settled(&route, 700, 472) == DXC_ROUTE_TO_COMPOSITION);
}

// The size moved on after the last frame painted: no return until a frame of it is painted.
static void route_settles_only_at_the_painted_size(void) {
    struct dxc_route route = {0};
    dxc_route_on_redirection(&route, 624, 472);
    dxc_route_painted(&route, 1024, 720);
    CHECK(dxc_route_settled(&route, 1000, 720) == DXC_ROUTE_NOTHING);
    CHECK(dxc_route_settled(&route, 0, 0) == DXC_ROUTE_NOTHING);
    // Painting is only counted on the redirection surface.
    struct dxc_route rest = {0};
    dxc_route_painted(&rest, 800, 600);
    CHECK(rest.painted_width == 0 && rest.painted_height == 0);
    CHECK(dxc_route_size_change(&rest, 800, 600, 800, 600) == DXC_ROUTE_NOTHING);
}

// Restored from minimised: the window has no picture to paint first (0 x 0), the handoff still
// takes the visual off, and the return waits for a frame of the restored size.
static void route_from_minimised(void) {
    struct dxc_route route = {0};
    CHECK(dxc_route_size_change(&route, 0, 0, 624, 472) == DXC_ROUTE_TO_REDIRECTION);
    CHECK(!dxc_route_copy_wanted(0, 0));
    dxc_route_on_redirection(&route, 0, 0);
    CHECK(route.painted_width == 0 && route.painted_height == 0);
    CHECK(dxc_route_settled(&route, 624, 472) == DXC_ROUTE_NOTHING);
    dxc_route_painted(&route, 624, 472);
    CHECK(dxc_route_settled(&route, 624, 472) == DXC_ROUTE_TO_COMPOSITION);
}

// The visual never comes back in the same step as a size: while the window takes a size the frames
// stay in the redirection surface, in a drag and outside one, and a second size that comes before
// the visual is back starts no second handoff.
static void route_visual_waits_for_the_size(void) {
    struct dxc_route route = {0};
    CHECK(dxc_route_size_change(&route, 1024, 720, 624, 472) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 1024, 720);
    // The frame of the new size is drawn, and the window has not taken the size yet.
    CHECK(dxc_route_sink_now(&route) == DXC_ROUTE_REDIRECTION);
    CHECK(dxc_route_settled(&route, 1024, 720) == DXC_ROUTE_TO_COMPOSITION);
    CHECK(dxc_route_settled(&route, 624, 472) == DXC_ROUTE_NOTHING);
    dxc_route_painted(&route, 624, 472);
    // Another size before the visual is back: the same change goes on.
    CHECK(dxc_route_size_change(&route, 624, 472, 496, 712) == DXC_ROUTE_NOTHING);
    dxc_route_painted(&route, 496, 712);
    CHECK(dxc_route_settled(&route, 624, 472) == DXC_ROUTE_NOTHING);
    CHECK(dxc_route_settled(&route, 496, 712) == DXC_ROUTE_TO_COMPOSITION);
    // A drag that begins before the visual is back holds it until the drag ends.
    dxc_route_drag(&route, 1);
    CHECK(dxc_route_settled(&route, 496, 712) == DXC_ROUTE_NOTHING);
    dxc_route_drag(&route, 0);
    CHECK(dxc_route_settled(&route, 496, 712) == DXC_ROUTE_TO_COMPOSITION);
    dxc_route_on_composition(&route);
    CHECK(dxc_route_sink_now(&route) == DXC_ROUTE_COMPOSITION);
}

/** A window does not take its size just before a composition its copy cannot make. */
static void route_step_wait(void) {
    // Composed at 100, period 16: next at 116. Right after it there is time enough.
    CHECK(dxc_route_step_wait_ms(101.0, 100.0, 16.0, 5.0) == 0.0);
    CHECK(dxc_route_step_wait_ms(111.0, 100.0, 16.0, 5.0) == 0.0);
    // A DwmFlush that returned late, 1 ms before the next one: past it.
    CHECK(dxc_route_step_wait_ms(115.0, 100.0, 16.0, 5.0) == 1.0);
    // The last composition known is old (100, now 147): next at 148.
    CHECK(dxc_route_step_wait_ms(147.0, 100.0, 16.0, 5.0) == 1.0);
    // DWM names the composition to come (116) as often as the one that was: the same answers.
    CHECK(dxc_route_step_wait_ms(115.0, 116.0, 16.0, 5.0) == 1.0);
    CHECK(dxc_route_step_wait_ms(101.0, 116.0, 16.0, 5.0) == 0.0);
    // And one further ahead than the next (132).
    CHECK(dxc_route_step_wait_ms(115.0, 132.0, 16.0, 5.0) == 1.0);
    // No timing: no wait.
    CHECK(dxc_route_step_wait_ms(115.0, 100.0, 0.0, 5.0) == 0.0);
    // At 6 ms a refresh only the second half waits, so steps still go through.
    CHECK(dxc_route_step_wait_ms(102.0, 100.0, 6.0, 5.0) == 0.0);
    CHECK(dxc_route_step_wait_ms(104.0, 100.0, 6.0, 5.0) == 2.0);
}

static void route_tests(void) {
    route_step_wait();
    route_maximise_and_restore();
    route_snap_and_back();
    route_drag();
    route_settles_only_at_the_painted_size();
    route_from_minimised();
    route_visual_waits_for_the_size();
}

#endif
