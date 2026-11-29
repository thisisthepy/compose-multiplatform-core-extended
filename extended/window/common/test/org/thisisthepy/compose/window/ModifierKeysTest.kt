package org.thisisthepy.compose.window

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A modifier key pressed alone reaches the scene as a key (fork #337, compose-rust #1089): an
 * unfocused code editor hears Option go down and up with no pointer move.
 */
class ModifierKeysTest {
    private fun raw(kind: Int, keyCode: Int, modifiers: Int) = WindowEvent(kind, 0f, 0f, 0, modifiers, keyCode, 0, "")

    private val option = ModifierKeys.OPTION_BIT
    private val shift = ModifierKeys.SHIFT_BIT

    @Test
    fun flags_changed_is_the_press_then_the_release_of_its_key() {
        val keys = AppKitModifierKeys()
        val down = keys.heard(raw(WindowEvent.FLAGS_CHANGED, ModifierKeys.OPTION, option))!!
        assertEquals(WindowEvent.KEY_DOWN, down.kind)
        assertEquals(ModifierKeys.OPTION, down.keyCode)
        assertEquals(option, down.modifiers)
        assertEquals(WindowEvent.KEY_UP, keys.heard(raw(WindowEvent.FLAGS_CHANGED, ModifierKeys.OPTION, 0))!!.kind)
    }

    @Test
    fun letting_go_of_one_of_two_held_shifts_is_its_release_though_the_flag_stays() {
        val keys = AppKitModifierKeys()
        assertEquals(WindowEvent.KEY_DOWN, keys.heard(raw(WindowEvent.FLAGS_CHANGED, ModifierKeys.SHIFT, shift))!!.kind)
        assertEquals(WindowEvent.KEY_DOWN, keys.heard(raw(WindowEvent.FLAGS_CHANGED, ModifierKeys.RIGHT_SHIFT, shift))!!.kind)
        assertEquals(WindowEvent.KEY_UP, keys.heard(raw(WindowEvent.FLAGS_CHANGED, ModifierKeys.SHIFT, shift))!!.kind)
        assertEquals(WindowEvent.KEY_UP, keys.heard(raw(WindowEvent.FLAGS_CHANGED, ModifierKeys.RIGHT_SHIFT, 0))!!.kind)
    }

    @Test
    fun a_key_remembered_down_after_the_window_lost_the_keyboard_is_forgotten() {
        val keys = AppKitModifierKeys()
        keys.heard(raw(WindowEvent.FLAGS_CHANGED, ModifierKeys.COMMAND, ModifierKeys.COMMAND_BIT))
        keys.clear()
        // Released elsewhere; pressed again here, it is a press, not a release.
        assertEquals(WindowEvent.KEY_DOWN, keys.heard(raw(WindowEvent.FLAGS_CHANGED, ModifierKeys.COMMAND, ModifierKeys.COMMAND_BIT))!!.kind)
    }

    @Test
    fun caps_lock_and_fn_are_no_key_and_other_events_pass_through() {
        val keys = AppKitModifierKeys()
        assertNull(keys.heard(raw(WindowEvent.FLAGS_CHANGED, 0x39, 1 shl 16)))
        assertNull(keys.heard(raw(WindowEvent.FLAGS_CHANGED, 0x3F, 1 shl 23)))
        val move = raw(WindowEvent.POINTER_MOVE, 0, option)
        assertEquals(move, keys.heard(move))
    }

    @Test
    fun a_modifier_keys_own_press_and_release_say_what_is_held_whatever_its_state_word() {
        val held = HeldModifiers()
        // X11: the state before the key, so Alt's press carries no Alt and its release does.
        assertEquals(option, held.heard(raw(WindowEvent.KEY_DOWN, ModifierKeys.OPTION, 0)))
        assertEquals(0, held.heard(raw(WindowEvent.KEY_UP, ModifierKeys.OPTION, option)))
        // AppKit: the state after, so letting go of one of two Options still carries Option.
        held.heard(raw(WindowEvent.KEY_DOWN, ModifierKeys.OPTION, option))
        held.heard(raw(WindowEvent.KEY_DOWN, ModifierKeys.RIGHT_OPTION, option))
        assertEquals(option, held.heard(raw(WindowEvent.KEY_UP, ModifierKeys.RIGHT_OPTION, option)))
        assertEquals(option or shift, held.heard(raw(WindowEvent.KEY_DOWN, ModifierKeys.SHIFT, option)))
        assertEquals(shift, held.heard(raw(WindowEvent.KEY_UP, ModifierKeys.OPTION, option or shift)))
    }

    @Test
    fun any_other_key_or_pointer_event_carries_the_state_the_platform_holds() {
        val held = HeldModifiers()
        held.heard(raw(WindowEvent.KEY_DOWN, ModifierKeys.COMMAND, 0))
        // Command was let go while another window had the keyboard; the next move says so.
        assertEquals(0, held.heard(raw(WindowEvent.POINTER_MOVE, 0, 0)))
        assertEquals(shift, held.heard(raw(WindowEvent.KEY_DOWN, 0x00, shift or (1 shl 8))))
        assertEquals(shift, held.heard(raw(WindowEvent.RESIZE, 0, 0)), "an event with no state changes nothing")
        held.clear()
        assertEquals(0, held.bits)
    }
}
