package org.thisisthepy.compose.window

// What a Win32 window calls a key and a modifier, turned into the numbering the shared reader
// understands (AppKit's key codes and NSEvent's modifier bits), as X11Keys does for X11. The
// Win32 window (windows-shared's C) writes a key's virtual-key code, a modifier with its side
// (VK_LSHIFT, VK_RMENU), and its held modifiers as 1 Shift, 2 Control, 4 Alt, 8 Win. Both
// readers of it, the Kotlin/Native one and the native image's, pass every event through
// [win32SharedEvent], so a Windows key means what the same key means on macOS and X11.

/** The shared key number for a Win32 virtual-key code, or [NO_KEY] where the key only types a character. */
fun win32KeyNumber(virtualKey: Int): Int {
    if (virtualKey in VK_A..VK_Z) return APPKIT_LETTERS[virtualKey - VK_A]
    if (virtualKey in VK_0..VK_9) return APPKIT_DIGITS[virtualKey - VK_0]
    if (virtualKey in VK_F1..VK_F12) return APPKIT_FUNCTION_KEYS[virtualKey - VK_F1]
    return when (virtualKey) {
        0x0D -> 0x24 // Enter
        0x09 -> 0x30 // Tab
        0x20 -> 0x31 // Space
        0x08 -> 0x33 // Backspace
        0x1B -> 0x35 // Escape
        0x2E -> 0x75 // Delete
        0x2D -> 0x72 // Insert
        0x25 -> 0x7B // Left
        0x27 -> 0x7C // Right
        0x28 -> 0x7D // Down
        0x26 -> 0x7E // Up
        0x24 -> 0x73 // Home
        0x23 -> 0x77 // End
        0x21 -> 0x74 // Page Up
        0x22 -> 0x79 // Page Down
        0x5D -> 0x6E // the context-menu key
        0x14 -> 0x39 // Caps Lock
        // The punctuation keys (VK_OEM_*), by where they sit on a US board, as AppKit's do.
        0xBA -> 0x29 // ;
        0xBB -> 0x18 // =
        0xBC -> 0x2B // ,
        0xBD -> 0x1B // -
        0xBE -> 0x2F // .
        0xBF -> 0x2C // /
        0xC0 -> 0x32 // `
        0xDB -> 0x21 // [
        0xDC -> 0x2A // \
        0xDD -> 0x1E // ]
        0xDE -> 0x27 // '
        // The modifiers. The window hands them over with their side; one without a side (a
        // synthesized key) is the left one.
        0x10, 0xA0 -> ModifierKeys.SHIFT
        0xA1 -> ModifierKeys.RIGHT_SHIFT
        0x11, 0xA2 -> ModifierKeys.CONTROL
        0xA3 -> ModifierKeys.RIGHT_CONTROL
        0x12, 0xA4 -> ModifierKeys.OPTION
        0xA5 -> ModifierKeys.RIGHT_OPTION
        0x5B -> ModifierKeys.COMMAND
        0x5C -> ModifierKeys.RIGHT_COMMAND
        else -> NO_KEY
    }
}

/** The shared modifier bits for the Win32 window's own (1 Shift, 2 Control, 4 Alt, 8 Win). */
fun win32Modifiers(bits: Int): Int =
    (if (bits and 1 != 0) ModifierKeys.SHIFT_BIT else 0) or
        (if (bits and 2 != 0) ModifierKeys.CONTROL_BIT else 0) or
        (if (bits and 4 != 0) ModifierKeys.OPTION_BIT else 0) or
        (if (bits and 8 != 0) ModifierKeys.COMMAND_BIT else 0)

/**
 * A Win32 window's event in the shared numbering: a key's code and every key, pointer and
 * scroll event's modifiers. Any other event is left as it is; its fields mean other things.
 */
fun win32SharedEvent(raw: WindowEvent): WindowEvent = when (raw.kind) {
    WindowEvent.KEY_DOWN, WindowEvent.KEY_UP ->
        raw.copy(keyCode = win32KeyNumber(raw.keyCode), modifiers = win32Modifiers(raw.modifiers))
    WindowEvent.POINTER_MOVE, WindowEvent.POINTER_DOWN, WindowEvent.POINTER_UP, WindowEvent.SCROLL,
    WindowEvent.POINTER_ENTER, WindowEvent.POINTER_EXIT,
    -> raw.copy(modifiers = win32Modifiers(raw.modifiers))
    else -> raw
}

private const val VK_A = 0x41
private const val VK_Z = 0x5A
private const val VK_0 = 0x30
private const val VK_9 = 0x39
private const val VK_F1 = 0x70
private const val VK_F12 = 0x7B

