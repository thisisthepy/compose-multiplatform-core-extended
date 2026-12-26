@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package org.thisisthepy.compose.window.macos

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource
import platform.AppKit.NSApplication
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSDate
import platform.Foundation.NSDefaultRunLoopMode
import platform.Foundation.NSRunLoop
import platform.Foundation.NSRunLoopCommonModes
import platform.Foundation.NSTimer
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runMode

/**
 * NFR-9 (compose-rust #1148, docs/accessibility-deltas.md): with VoiceOver's questions answered,
 * an animation that changes nothing a reader is told gives the window's accessibility tree
 * nothing, frame after frame.
 */
class AccessibilityDeltaTest {

    @Test
    fun nfr9_an_animation_gives_a_listening_reader_nothing_new() {
        NSApplication.sharedApplication()
        val window = MacosWindow(name = "a11y deltas", width = 200, height = 120)
        var presented = 0L
        window.onFrameDrawn = { _, _ -> presented++ }
        val pump = NSTimer.timerWithTimeInterval(1.0 / 60.0, repeats = true) { _: NSTimer? -> window.pumpHost(0) }
        try {
            window.setContent {
                val turning = rememberInfiniteTransition().animateFloat(
                    0f, 360f, infiniteRepeatable(tween(700), RepeatMode.Restart),
                )
                Column {
                    BasicText("Loading")
                    Box(Modifier.size(40.dp).graphicsLayer { rotationZ = turning.value }.background(Color.Red))
                }
            }
            NSRunLoop.mainRunLoop.addTimer(pump, NSRunLoopCommonModes)
            // Asked as a reader asks, which is also what turns the description on.
            window.window.contentView?.accessibilityChildren()
            runFor(WARM_UP_SECONDS)
            assertTrue(window.reader.all.any { it.element.label == "Loading" }, "the reader was never told about the label")

            val updatesBefore = window.reader.updates
            val presentedBefore = presented
            runFor(MEASURED_SECONDS)
            val frames = presented - presentedBefore

            println("accessibility deltas: $frames frames, ${window.reader.updates - updatesBefore} updates in $MEASURED_SECONDS s")
            assertTrue(frames >= MEASURED_SECONDS * 10, "the animation did not run: $frames frames")
            assertEquals(updatesBefore, window.reader.updates, "frames that changed nothing a reader is told updated the reader's tree")
        } finally {
            pump.invalidate()
            // Taken off the screen rather than closed, as FrameTimeTest does: a closed window
            // releases itself.
            window.window.orderOut(null)
        }
    }

    @Test
    fun nfr9_a_frame_of_a_resize_tells_a_listening_reader_where_things_are() {
        NSApplication.sharedApplication()
        val window = MacosWindow(name = "a11y resize", width = 200, height = 120)
        val pump = NSTimer.timerWithTimeInterval(1.0 / 60.0, repeats = true) { _: NSTimer? -> window.pumpHost(0) }
        fun width() = window.reader.all.firstOrNull { it.element.label == "Fills" }?.element?.width
        try {
            window.setContent { Box(Modifier.fillMaxSize().semantics { contentDescription = "Fills" }) }
            NSRunLoop.mainRunLoop.addTimer(pump, NSRunLoopCommonModes)
            window.window.contentView?.accessibilityChildren()
            runFor(WARM_UP_SECONDS)
            assertEquals(200f, width(), "the reader was never told about the box")

            // AppKit asks for the frame itself, with no turn of the loop before or after it.
            window.window.setContentSize(CGSizeMake(320.0, 120.0))
            window.window.displayIfNeeded()
            assertEquals(320f, width(), "the reader still has the box as wide as it was before the resize")
        } finally {
            pump.invalidate()
            window.window.orderOut(null)
        }
    }

    private fun runFor(seconds: Double) {
        val start = TimeSource.Monotonic.markNow()
        while (start.elapsedNow().inWholeMilliseconds < seconds * 1000) {
            NSRunLoop.currentRunLoop.runMode(NSDefaultRunLoopMode, beforeDate = NSDate.dateWithTimeIntervalSinceNow(0.05))
        }
    }

    private companion object {
        const val WARM_UP_SECONDS = 0.5
        const val MEASURED_SECONDS = 2.0
    }
}
