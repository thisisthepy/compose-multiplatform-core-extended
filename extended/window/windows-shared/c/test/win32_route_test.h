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

// Outside a drag the frame of the new size is written into the composition surface in
// WM_NCCALCSIZE, so the visual comes back right after WM_SIZE with nothing left to write; DWM
// shows user32's copy of the old picture in the new rectangle when that commit misses its first
// composition of it (run 48211093663). Only while it is still the latest frame.
static void route_writes_ahead(void) {
    struct dxc_route route = {0};
    // At rest frames go to the visual: nothing to write ahead.
    CHECK(dxc_route_ahead(&route) == DXC_ROUTE_NOTHING);
    CHECK(dxc_route_size_change(&route, 1024, 720, 624, 472) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 1024, 720);
    // The frame of the new size, drawn in WM_NCCALCSIZE, goes into the composition surface
    // there, and WM_SIZE copies the same frame into the redirection surface.
    dxc_route_drew(&route);
    CHECK(dxc_route_ahead(&route) == DXC_ROUTE_WRITE_AHEAD);
    dxc_route_written(&route, 624, 472);
    dxc_route_painted(&route, 624, 472);
    CHECK(dxc_route_settled(&route, 624, 472) == DXC_ROUTE_TO_COMPOSITION);
    CHECK(dxc_route_written_ahead(&route, 624, 472));
    dxc_route_on_composition(&route);
    CHECK(!dxc_route_written_ahead(&route, 624, 472));
    // A frame drawn after the one written ahead is the latest: that one is written.
    CHECK(dxc_route_size_change(&route, 624, 472, 496, 712) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 624, 472);
    CHECK(!dxc_route_written_ahead(&route, 624, 472));
    dxc_route_drew(&route);
    dxc_route_written(&route, 496, 712);
    dxc_route_drew(&route);
    dxc_route_painted(&route, 496, 712);
    CHECK(dxc_route_settled(&route, 496, 712) == DXC_ROUTE_TO_COMPOSITION);
    CHECK(!dxc_route_written_ahead(&route, 496, 712));
    dxc_route_on_composition(&route);
    // The window took another size than the one written ahead.
    CHECK(dxc_route_size_change(&route, 496, 712, 500, 712) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 496, 712);
    dxc_route_drew(&route);
    dxc_route_written(&route, 520, 712);
    dxc_route_painted(&route, 500, 712);
    CHECK(dxc_route_settled(&route, 500, 712) == DXC_ROUTE_TO_COMPOSITION);
    CHECK(!dxc_route_written_ahead(&route, 500, 712));
    dxc_route_on_composition(&route);
    // A drag writes nothing ahead: its steps stay in the redirection surface until it ends.
    dxc_route_drag(&route, 1);
    CHECK(dxc_route_size_change(&route, 500, 712, 520, 712) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 500, 712);
    dxc_route_drew(&route);
    CHECK(dxc_route_ahead(&route) == DXC_ROUTE_NOTHING);
}

// Outside a drag the visual comes back in WM_NCCALCSIZE with the frame written ahead, before the
// window takes the size; WM_SIZE then has nothing to copy for that size. Where nothing was written
// ahead, the visual comes back in WM_SIZE once that frame is painted (run 48230774346).
static void route_back_ahead(void) {
    struct dxc_route route = {0};
    CHECK(dxc_route_size_change(&route, 1024, 720, 624, 472) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 1024, 720);
    dxc_route_drew(&route);
    CHECK(dxc_route_ahead(&route) == DXC_ROUTE_WRITE_AHEAD);
    dxc_route_written(&route, 624, 472);
    dxc_route_back_ahead(&route, 624, 472);
    CHECK(dxc_route_sink_now(&route) == DXC_ROUTE_COMPOSITION);
    // WM_SIZE of that size: the visual already shows its frame, once.
    CHECK(!dxc_route_copy_on_size(&route, 624, 472));
    CHECK(dxc_route_copy_on_size(&route, 624, 472));
    // The window took another size than the one brought back ahead: that size is drawn as at rest.
    CHECK(dxc_route_size_change(&route, 624, 472, 496, 712) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 624, 472);
    dxc_route_drew(&route);
    dxc_route_written(&route, 496, 712);
    dxc_route_back_ahead(&route, 496, 712);
    CHECK(dxc_route_copy_on_size(&route, 500, 712));
    // A handoff to the redirection surface forgets a frame brought back ahead and not yet sized.
    dxc_route_back_ahead(&route, 520, 712);
    CHECK(dxc_route_size_change(&route, 500, 712, 520, 712) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 500, 712);
    dxc_route_on_composition(&route);
    CHECK(dxc_route_copy_on_size(&route, 520, 712));
    // Restored from minimised: nothing drawn ahead; the visual comes back in WM_SIZE once the
    // frame of the restored size is painted.
    struct dxc_route restored = {0};
    CHECK(dxc_route_size_change(&restored, 0, 0, 624, 472) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&restored, 0, 0);
    CHECK(dxc_route_copy_on_size(&restored, 624, 472));
    dxc_route_painted(&restored, 624, 472);
    CHECK(dxc_route_settled(&restored, 624, 472) == DXC_ROUTE_TO_COMPOSITION);
    // A drag brings nothing back ahead.
    struct dxc_route drag = {0};
    dxc_route_drag(&drag, 1);
    CHECK(dxc_route_size_change(&drag, 624, 472, 640, 472) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&drag, 624, 472);
    dxc_route_drew(&drag);
    CHECK(dxc_route_ahead(&drag) == DXC_ROUTE_NOTHING);
}

/**
 * The ahead commit's lead by Windows build (run 48247728480): 8 ms before DWM's next
 * composition from build 22000 (windows-2025 5 wrong -> 0), right after the DwmFlush below it
 * and where the build is unknown (windows-2022 0 wrong that way, 9 with the 8 ms lead).
 */
static void route_commit_lead_by_build(void) {
    CHECK(dxc_route_commit_lead_ms(26100) == 8.0);
    CHECK(dxc_route_commit_lead_ms(22000) == 8.0);
    CHECK(dxc_route_commit_lead_ms(21999) == 0.0);
    CHECK(dxc_route_commit_lead_ms(20348) == 0.0);
    CHECK(dxc_route_commit_lead_ms(0) == 0.0);
}

/** The wait before the commit: until [lead] ms before the next composition, at most a period. */
static void route_commit_wait(void) {
    // Composed at 100, period 16: next at 116; 8 ms lead from 105 waits to 108.
    CHECK(dxc_route_commit_wait_ms(105.0, 100.0, 16.0, 8.0) == 3.0);
    // Already inside the last 8 ms (at 110): the next slot, 124, waits 14.
    CHECK(dxc_route_commit_wait_ms(110.0, 100.0, 16.0, 8.0) == 14.0);
    // The last composition known is old (100, now 140): next at 148, from 140 exactly no wait.
    CHECK(dxc_route_commit_wait_ms(140.0, 100.0, 16.0, 8.0) == 0.0);
    // No lead, or no timing: no wait.
    CHECK(dxc_route_commit_wait_ms(105.0, 100.0, 16.0, 0.0) == 0.0);
    CHECK(dxc_route_commit_wait_ms(105.0, 100.0, 0.0, 8.0) == 0.0);
    // Never longer than one period.
    for (double now = 100.0; now < 140.0; now += 0.5) {
        double wait = dxc_route_commit_wait_ms(now, 100.0, 16.0, 8.0);
        CHECK(wait >= 0.0 && wait < 16.0);
    }
}

/** A drag step does not take its size just before a composition its copy cannot make. */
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

// A drag on a window whose commits can carry a resize token: every step stays on the visual.
static void route_bound_drag(void) {
    struct dxc_route route = {0};
    dxc_route_drag(&route, 1);
    dxc_route_bind(&route, 1);
    CHECK(dxc_route_is_bound(&route));
    CHECK(dxc_route_size_change(&route, 624, 472, 640, 472) == DXC_ROUTE_NOTHING);
    CHECK(dxc_route_step_token(&route, 1));
    CHECK(dxc_route_sink_now(&route) == DXC_ROUTE_COMPOSITION);
    CHECK(dxc_route_size_change(&route, 640, 472, 600, 472) == DXC_ROUTE_NOTHING);
    CHECK(dxc_route_step_token(&route, 1));
    // The end of the drag has nothing to settle, and a maximise after it goes the usual way.
    dxc_route_drag(&route, 0);
    CHECK(!dxc_route_is_bound(&route));
    CHECK(dxc_route_settled(&route, 600, 472) == DXC_ROUTE_NOTHING);
    CHECK(dxc_route_size_change(&route, 600, 472, 1024, 720) == DXC_ROUTE_TO_REDIRECTION);
}

// A step without a token: the rest of that drag goes through the redirection surface, and the
// next drag is bound again.
static void route_drag_loses_its_token(void) {
    struct dxc_route route = {0};
    dxc_route_drag(&route, 1);
    dxc_route_bind(&route, 1);
    CHECK(!dxc_route_step_token(&route, 0));
    CHECK(!dxc_route_is_bound(&route));
    CHECK(dxc_route_size_change(&route, 640, 472, 660, 472) == DXC_ROUTE_TO_REDIRECTION);
    dxc_route_on_redirection(&route, 640, 472);
    // A token that comes later in the same drag changes nothing.
    CHECK(!dxc_route_step_token(&route, 1));
    dxc_route_painted(&route, 660, 472);
    dxc_route_drag(&route, 0);
    CHECK(dxc_route_settled(&route, 660, 472) == DXC_ROUTE_TO_COMPOSITION);
    dxc_route_on_composition(&route);
    dxc_route_drag(&route, 1);
    dxc_route_bind(&route, 1);
    CHECK(dxc_route_is_bound(&route));
}

// Not bound: a window without such a commit, outside a drag, and a drag that begins while
// frames are still in the redirection surface.
static void route_binds_only_a_drag_on_the_visual(void) {
    struct dxc_route older = {0};
    dxc_route_drag(&older, 1);
    dxc_route_bind(&older, 0);
    CHECK(!dxc_route_is_bound(&older));
    CHECK(dxc_route_size_change(&older, 624, 472, 640, 472) == DXC_ROUTE_TO_REDIRECTION);
    struct dxc_route rest = {0};
    dxc_route_bind(&rest, 1);
    CHECK(!dxc_route_is_bound(&rest));
    CHECK(!dxc_route_step_token(&rest, 1));
    struct dxc_route unsettled = {0};
    dxc_route_on_redirection(&unsettled, 624, 472);
    dxc_route_drag(&unsettled, 1);
    dxc_route_bind(&unsettled, 1);
    CHECK(!dxc_route_is_bound(&unsettled));
}

static void route_tests(void) {
    route_bound_drag();
    route_drag_loses_its_token();
    route_binds_only_a_drag_on_the_visual();
    route_commit_lead_by_build();
    route_commit_wait();
    route_step_wait();
    route_maximise_and_restore();
    route_snap_and_back();
    route_drag();
    route_settles_only_at_the_painted_size();
    route_from_minimised();
    route_writes_ahead();
    route_back_ahead();
}

#endif
