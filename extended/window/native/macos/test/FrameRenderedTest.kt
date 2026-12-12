@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package org.thisisthepy.compose.window.macos

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource
import platform.AppKit.NSApplication
import platform.Foundation.NSDate
import platform.Foundation.NSDefaultRunLoopMode
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runMode
import platform.posix.usleep

/**
 * MacosWindow.onFrameRendered is the scene's frame on the Metal path every frame takes: from the
 * canvas handed to the scene until its drawing is submitted. The wait for the drawable comes
 * before the canvas is handed out, so a frame may not report more than the time between begin's
 * return and close's return (compose-rust fork ask t32b).
 */
class FrameRenderedTest {
    @Test
    fun a_metal_frame_reports_the_scene_and_not_the_drawable_wait() {
        NSApplication.sharedApplication()
        val window = MacosWindow(name = "frame rendered", width = 320, height = 200)
        val reported = mutableListOf<Long>()
        try {
            window.setContent {}
            window.window.orderFront(null)
            repeat(10) {
                NSRunLoop.currentRunLoop.runMode(NSDefaultRunLoopMode, beforeDate = NSDate.dateWithTimeIntervalSinceNow(0.02))
            }
            window.onFrameRendered = { nanos -> reported += nanos }
            val surface = MetalWindowSurface(window)
            val scale = window.window.backingScaleFactor
            val target = assertNotNull(surface.begin((320 * scale).toInt(), (200 * scale).toInt()), "no drawable")
            val handed = TimeSource.Monotonic.markNow()
            usleep(20_000u) // the scene drawing, 20 ms
            target.close()
            val span = handed.elapsedNow().inWholeNanoseconds
            assertEquals(1, reported.size, "one frame, one report")
            assertTrue(reported[0] >= 20_000_000L, "the scene's 20 ms are in the frame: ${reported[0]} ns")
            assertTrue(reported[0] <= span, "the frame counted ${reported[0]} ns, more than the $span ns from the canvas handed out to close")
        } finally {
            window.onFrameRendered = null
            window.window.orderOut(null)
        }
    }
}
