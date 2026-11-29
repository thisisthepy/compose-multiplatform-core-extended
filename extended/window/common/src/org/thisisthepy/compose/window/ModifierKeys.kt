package org.thisisthepy.compose.window

/**
 * The modifier keys in the shared key numbering (AppKit's virtual key codes, which every
 * window layer writes), and the modifier bit each one holds down (the NSEvent flag bits, which
 * every window layer writes too).
 */
object ModifierKeys {
    const val SHIFT = 0x38
    const val RIGHT_SHIFT = 0x3C
    const val CONTROL = 0x3B
    const val RIGHT_CONTROL = 0x3E
    const val OPTION = 0x3A
    const val RIGHT_OPTION = 0x3D
    const val COMMAND = 0x37
    const val RIGHT_COMMAND = 0x36

    const val SHIFT_BIT = 1 shl 17
    const val CONTROL_BIT = 1 shl 18
    const val OPTION_BIT = 1 shl 19
    const val COMMAND_BIT = 1 shl 20

    /** The modifier bit [keyCode] holds down, or 0 for a key that is not a modifier. */
    fun bitOf(keyCode: Int): Int = when (keyCode) {
        SHIFT, RIGHT_SHIFT -> SHIFT_BIT
        CONTROL, RIGHT_CONTROL -> CONTROL_BIT
        OPTION, RIGHT_OPTION -> OPTION_BIT
        COMMAND, RIGHT_COMMAND -> COMMAND_BIT
        else -> 0
    }
}

/**
 * Turns AppKit's `flagsChanged:` ([WindowEvent.FLAGS_CHANGED]) into the press or release of
 * the modifier key it was about. AppKit says only which key and the flags after it; with both
 * Shift keys held, letting go of one leaves the Shift flag set. So each key is remembered as
 * down or up here, and the flag clearing ends it whatever was remembered.
 *
 * One per keyboard, as both macOS windows (Kotlin/Native and the native image) use it, so a
 * key reads the same on either path.
 */
class AppKitModifierKeys {
    private val down = HashSet<Int>()

    /** The key event [raw] stands for, or null for a key that is not a modifier (Caps Lock, fn). */
    fun heard(raw: WindowEvent): WindowEvent? {
        if (raw.kind != WindowEvent.FLAGS_CHANGED) return raw
        val bit = ModifierKeys.bitOf(raw.keyCode)
        if (bit == 0) return null
        val pressed = raw.modifiers and bit != 0 && raw.keyCode !in down
        if (pressed) down += raw.keyCode else down -= raw.keyCode
        return raw.copy(kind = if (pressed) WindowEvent.KEY_DOWN else WindowEvent.KEY_UP, codePoint = 0, text = "")
    }

    /** Every key let go, as when the window stops being the key window and hears no more. */
    fun clear() = down.clear()
}

/**
 * Which modifier bits are held, as a scene keeps them between events.
 *
 * A modifier key's own press or release says it, and the event's state word is not read for
 * it: X11's word is the state before the key, so Alt's own press carries no Alt, and AppKit's
 * is the state after, so letting go of one of two held Option keys still carries Option. Any
 * other key and every pointer event carries the state the platform holds, which is believed,
 * so a modifier let go while another window had the keyboard does not stay held.
 */
class HeldModifiers {
    private val down = HashSet<Int>()

    /** The modifier bits held after [event]. */
    var bits: Int = 0
        private set

    fun heard(event: WindowEvent): Int {
        val bit = ModifierKeys.bitOf(event.keyCode)
        val key = event.kind == WindowEvent.KEY_DOWN || event.kind == WindowEvent.KEY_UP
        val pointer = event.kind == WindowEvent.POINTER_MOVE || event.kind == WindowEvent.POINTER_DOWN ||
            event.kind == WindowEvent.POINTER_UP || event.kind == WindowEvent.SCROLL
        when {
            key && bit != 0 -> {
                if (event.kind == WindowEvent.KEY_DOWN) down += event.keyCode else down -= event.keyCode
                bits = down.fold(0) { held, k -> held or ModifierKeys.bitOf(k) }
            }
            key || pointer -> {
                bits = event.modifiers and ALL
                down.removeAll { ModifierKeys.bitOf(it) and bits == 0 }
            }
        }
        return bits
    }

    /** Nothing held, as when the window loses the keyboard. */
    fun clear() {
        down.clear()
        bits = 0
    }

    private companion object {
        const val ALL = ModifierKeys.SHIFT_BIT or ModifierKeys.CONTROL_BIT or ModifierKeys.OPTION_BIT or ModifierKeys.COMMAND_BIT
    }
}
