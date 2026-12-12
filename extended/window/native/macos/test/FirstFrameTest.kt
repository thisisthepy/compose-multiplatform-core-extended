package org.thisisthepy.compose.window.macos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import platform.AppKit.NSApplication

/**
 * A window draws its first frame as it opens, not on its display clock's first tick
 * (docs/frame-clock.md, "The first frame"; compose-rust t32c). No run loop turn happens between
 * opening and the assertion, so no display tick can have drawn it.
 */
class FirstFrameTest {
    @Test
    fun a_window_has_drawn_its_first_frame_when_set_content_returns() {
        NSApplication.sharedApplication()
        val window = MacosWindow(name = "first frame", width = 200, height = 120)
        var presented = 0
        window.onFrameDrawn = { _, _ -> presented++ }
        try {
            window.setContent { Box(Modifier.fillMaxSize().background(Color.Red)) }
            assertEquals(0L, window.clock.ticks, "a display tick came before the assertion")
            assertEquals(1, presented, "frames drawn by the time setContent returned")
        } finally {
            window.window.orderOut(null)
        }
    }
}
