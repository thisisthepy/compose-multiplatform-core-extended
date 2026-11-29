package org.thisisthepy.compose.window.graalvm.windows

import org.thisisthepy.compose.window.ModifierKeys
import org.thisisthepy.compose.window.WindowEvent
import kotlin.test.Test
import kotlin.test.assertEquals

/** The native image's Win32 events in the shared numbering, as the Kotlin/Native reader hands them over. */
class Win32GraalKeysTest {
    @Test
    fun alt_alone_is_the_option_key_with_its_bit() {
        val raw = WindowEvent(WindowEvent.KEY_DOWN, 0f, 0f, 0, 4, 0xA4, 0, "")
        val event = win32Event(raw)
        assertEquals(ModifierKeys.OPTION, event.keyCode)
        assertEquals(ModifierKeys.OPTION_BIT, event.modifiers)
    }
}
