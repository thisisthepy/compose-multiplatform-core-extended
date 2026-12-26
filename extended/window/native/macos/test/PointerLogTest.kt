package org.thisisthepy.compose.window.macos

import org.thisisthepy.compose.window.WindowEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class PointerLogTest {
    private fun given(kind: Int, buttons: Int) = WindowEvent(kind, 240.5f, 120f, buttons, 0, 0, 0, "")

    @Test
    fun the_log_is_off_unless_asked_for() = assertFalse(PointerLog.enabled)

    @Test
    fun a_drag_read_after_the_button_came_up_shows_no_button_held() {
        assertEquals(
            "t=1500 window=7 nsevent=leftDragged button=0 system=none scene=move at=240,120 held=none",
            pointerLogLine(1.5, 7, 6, 0, 0, given(WindowEvent.POINTER_MOVE, 0)),
        )
    }

    @Test
    fun a_press_and_a_release_name_the_button_that_changed() {
        assertEquals(
            "t=1500 window=7 nsevent=leftDown button=0 system=primary scene=down at=240,120 held=primary changed=primary",
            pointerLogLine(1.5, 7, 1, 0, 1, given(WindowEvent.POINTER_DOWN, WindowEvent.PRIMARY_HELD)),
        )
        val right = WindowEvent.pointerButtons(WindowEvent.PRIMARY_HELD, WindowEvent.SECONDARY_BUTTON)
        assertEquals(
            "t=1500 window=7 nsevent=rightUp button=1 system=primary scene=up at=240,120 held=primary changed=secondary",
            pointerLogLine(1.5, 7, 4, 1, 1, given(WindowEvent.POINTER_UP, right)),
        )
    }

    @Test
    fun a_move_a_native_view_kept_says_the_scene_had_none() {
        assertEquals(
            "t=1500 window=7 nsevent=moved button=0 system=none scene=none (over a native view)",
            pointerLogLine(1.5, 7, 5, 0, 0, null),
        )
    }
}
