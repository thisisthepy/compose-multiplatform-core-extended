@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package org.thisisthepy.compose.window.macos

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.platform.LocalWindowInfo
import org.thisisthepy.compose.window.ModifierKeys
import org.thisisthepy.compose.window.WindowEvent
import platform.AppKit.NSApplication
import platform.AppKit.NSEvent
import platform.AppKit.NSEventTypeFlagsChanged
import platform.Foundation.NSMakePoint
import platform.Foundation.NSProcessInfo
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Option pressed and let go alone, which AppKit sends as `flagsChanged:` and neither `keyDown:`
 * nor `keyUp:`, reaches the scene as a key and its window info as held, with no pointer move
 * and no focused field (fork #337, compose-rust #1089).
 */
class ModifierKeyAloneTest {
    private lateinit var window: MacosWindow

    @AfterTest
    fun close() {
        if (::window.isInitialized) {
            window.host?.close()
            window.window.orderOut(null)
        }
    }

    private fun flagsChanged(keyCode: Int, flags: Long) = NSEvent.keyEventWithType(
        type = NSEventTypeFlagsChanged,
        location = NSMakePoint(0.0, 0.0),
        modifierFlags = flags.toULong(),
        timestamp = NSProcessInfo.processInfo.systemUptime,
        windowNumber = window.window.windowNumber,
        context = null,
        characters = "",
        charactersIgnoringModifiers = "",
        isARepeat = false,
        keyCode = keyCode.toUShort(),
    )!!

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun option_alone_is_a_key_and_held_in_the_window_info() {
        NSApplication.sharedApplication()
        window = MacosWindow(name = "modifiers", width = 200, height = 120)
        val seen = ArrayList<PointerKeyboardModifiers>()
        window.setContent {
            val held = LocalWindowInfo.current.keyboardModifiers
            SideEffect { seen += held }
            Box(Modifier.fillMaxSize())
        }
        val keys = ArrayList<WindowEvent>()
        val forward = window.onEvent
        window.onEvent = { event ->
            if (event.kind == WindowEvent.KEY_DOWN || event.kind == WindowEvent.KEY_UP) keys += event
            forward?.invoke(event)
        }
        repeat(5) { window.host?.turn(10) }

        window.view.flagsChanged(flagsChanged(ModifierKeys.OPTION, MacModifiers.OPTION))
        repeat(5) { window.host?.turn(10) }
        assertTrue(seen.last().isAltPressed, "Option held: ${seen.last()}")

        window.view.flagsChanged(flagsChanged(ModifierKeys.OPTION, 0L))
        repeat(5) { window.host?.turn(10) }
        assertEquals(PointerKeyboardModifiers(), seen.last(), "Option let go")
        assertEquals(listOf(WindowEvent.KEY_DOWN, WindowEvent.KEY_UP), keys.map { it.kind })
        assertEquals(listOf(ModifierKeys.OPTION, ModifierKeys.OPTION), keys.map { it.keyCode })
    }
}
