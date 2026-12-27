package org.thisisthepy.compose.window.macos

import org.thisisthepy.compose.window.WindowEvent
import kotlin.test.Test
import kotlin.test.assertEquals

/** The buttons AppKit numbers in its other-mouse events reach the scene as the buttons they are. */
class EventButtonTest {
    @Test
    fun the_other_mouse_buttons_are_middle_back_and_forward() {
        assertEquals(WindowEvent.MIDDLE_BUTTON, eventButtonOfMacButton(2))
        assertEquals(WindowEvent.BACK_BUTTON, eventButtonOfMacButton(3))
        assertEquals(WindowEvent.FORWARD_BUTTON, eventButtonOfMacButton(4))
        assertEquals(0, eventButtonOfMacButton(5))
    }

    /** 5 is NSEventTypeMouseMoved; 6, 7 and 27 the drags; 1, 2 and 22 a press, a release and a wheel. */
    @Test
    fun a_move_and_a_drag_say_themselves_what_was_held() {
        val primary = WindowEvent.PRIMARY_HELD
        val secondary = WindowEvent.SECONDARY_HELD
        assertEquals(0, heldAtEvent(5, 0, primary), "a move read after a later press")
        assertEquals(0, heldAtEvent(5, 0, 0))
        assertEquals(primary, heldAtEvent(6, 0, 0), "a drag read after the button came up")
        assertEquals(primary or secondary, heldAtEvent(6, 0, secondary), "another button is held too")
        assertEquals(secondary, heldAtEvent(7, 1, 0))
        assertEquals(WindowEvent.MIDDLE_HELD, heldAtEvent(27, 2, 0))
        assertEquals(WindowEvent.FORWARD_HELD, heldAtEvent(27, 4, 0))
        assertEquals(0, heldAtEvent(27, 9, 0), "a button the scene has no name for")
        for (type in listOf(1L, 2L, 22L)) assertEquals(primary, heldAtEvent(type, 0, primary), "type $type")
    }

    @Test
    fun the_held_bits_of_the_systems_mask_are_the_window_events() {
        // NSEvent.pressedMouseButtons sets bit n for button n: left, right, middle, back, forward.
        assertEquals(1 shl 0, WindowEvent.PRIMARY_HELD)
        assertEquals(1 shl 1, WindowEvent.SECONDARY_HELD)
        assertEquals(1 shl 2, WindowEvent.MIDDLE_HELD)
        assertEquals(1 shl 3, WindowEvent.BACK_HELD)
        assertEquals(1 shl 4, WindowEvent.FORWARD_HELD)
    }
}
