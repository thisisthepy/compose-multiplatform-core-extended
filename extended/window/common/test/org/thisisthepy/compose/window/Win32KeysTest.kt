package org.thisisthepy.compose.window

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A Win32 key means what the same key means on macOS and X11 (fork #337, compose-rust #1089):
 * the Win32 window's virtual keys and modifier bits in the shared numbering.
 */
class Win32KeysTest {
    private fun event(kind: Int, keyCode: Int, modifiers: Int) = WindowEvent(kind, 1f, 2f, 0, modifiers, keyCode, 0, "")

    @Test
    fun letters_digits_and_function_keys_are_where_x11_puts_them() {
        for (letter in 'A'..'Z') {
            assertEquals(x11KeyNumber(letter.code.toLong()), win32KeyNumber(letter.code), "$letter")
        }
        for (digit in '0'..'9') {
            assertEquals(x11KeyNumber(digit.code.toLong()), win32KeyNumber(digit.code), "$digit")
        }
        for (n in 0 until 12) {
            assertEquals(x11KeyNumber(0xFFBEL + n), win32KeyNumber(0x70 + n), "F${n + 1}")
        }
    }

    @Test
    fun named_keys_are_the_appkit_codes() {
        val named = mapOf(
            0x0D to 0x24, 0x09 to 0x30, 0x20 to 0x31, 0x08 to 0x33, 0x1B to 0x35, 0x2E to 0x75,
            0x2D to 0x72, 0x25 to 0x7B, 0x27 to 0x7C, 0x28 to 0x7D, 0x26 to 0x7E, 0x24 to 0x73,
            0x23 to 0x77, 0x21 to 0x74, 0x22 to 0x79, 0x5D to 0x6E, 0x14 to 0x39,
            0xBA to 0x29, 0xBB to 0x18, 0xBC to 0x2B, 0xBD to 0x1B, 0xBE to 0x2F, 0xBF to 0x2C,
            0xC0 to 0x32, 0xDB to 0x21, 0xDC to 0x2A, 0xDD to 0x1E, 0xDE to 0x27,
        )
        for ((vk, code) in named) assertEquals(code, win32KeyNumber(vk), "VK 0x${vk.toString(16)}")
        assertEquals(NO_KEY, win32KeyNumber(0xE5), "VK_PROCESSKEY has no key")
    }

    @Test
    fun each_modifier_keeps_its_side() {
        assertEquals(ModifierKeys.SHIFT, win32KeyNumber(0xA0))
        assertEquals(ModifierKeys.RIGHT_SHIFT, win32KeyNumber(0xA1))
        assertEquals(ModifierKeys.CONTROL, win32KeyNumber(0xA2))
        assertEquals(ModifierKeys.RIGHT_CONTROL, win32KeyNumber(0xA3))
        assertEquals(ModifierKeys.OPTION, win32KeyNumber(0xA4))
        assertEquals(ModifierKeys.RIGHT_OPTION, win32KeyNumber(0xA5))
        assertEquals(ModifierKeys.COMMAND, win32KeyNumber(0x5B))
        assertEquals(ModifierKeys.RIGHT_COMMAND, win32KeyNumber(0x5C))
        // A synthesized key with no side is the left one.
        assertEquals(ModifierKeys.OPTION, win32KeyNumber(0x12))
    }

    @Test
    fun the_windows_modifier_bits_become_nsevents() {
        assertEquals(ModifierKeys.SHIFT_BIT, win32Modifiers(1))
        assertEquals(ModifierKeys.CONTROL_BIT, win32Modifiers(2))
        assertEquals(ModifierKeys.OPTION_BIT, win32Modifiers(4))
        assertEquals(ModifierKeys.COMMAND_BIT, win32Modifiers(8))
        assertEquals(0, win32Modifiers(0))
    }

    @Test
    fun keys_and_pointer_events_are_translated_and_the_rest_left_alone() {
        assertEquals(
            event(WindowEvent.KEY_UP, ModifierKeys.OPTION, 0),
            win32SharedEvent(event(WindowEvent.KEY_UP, 0xA4, 0)),
        )
        assertEquals(
            event(WindowEvent.POINTER_DOWN, 65, ModifierKeys.SHIFT_BIT or ModifierKeys.CONTROL_BIT),
            win32SharedEvent(event(WindowEvent.POINTER_DOWN, 65, 3)),
        )
        // An accessibility action's keyCode is an element id, not a key.
        val action = event(WindowEvent.ACCESSIBILITY_ACTION, 0x41, 4)
        assertEquals(action, win32SharedEvent(action))
    }

    @Test
    fun alt_pressed_alone_on_windows_is_held_as_on_the_other_desktops() {
        val held = HeldModifiers()
        assertEquals(ModifierKeys.OPTION_BIT, held.heard(win32SharedEvent(event(WindowEvent.KEY_DOWN, 0xA4, 4))))
        assertEquals(0, held.heard(win32SharedEvent(event(WindowEvent.KEY_UP, 0xA4, 0))))
    }
}
