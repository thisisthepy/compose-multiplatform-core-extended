package org.thisisthepy.compose.window.macos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.TimeSource
import org.thisisthepy.compose.window.scene.WindowStep
import org.thisisthepy.compose.window.scene.WindowSteps
import platform.AppKit.NSApplication

/**
 * A window reports every step until its first frame, once and in order (compose-rust#1250).
 *
 * The times are printed, not judged. They tell what the first window of a process costs only when
 * nothing before it in the process opened one, so CI also runs this test alone in a new process.
 */
class WindowStepsTest {
    @Test
    fun a_window_reports_each_step_until_its_first_frame_once_and_in_order() {
        NSApplication.sharedApplication()
        assertEquals(WindowStep.entries.toList(), stepsOfAWindow("first window"))
        assertEquals(WindowStep.entries.toList(), stepsOfAWindow("second window"))
    }

    private fun stepsOfAWindow(label: String): List<WindowStep> {
        val started = TimeSource.Monotonic.markNow()
        val steps = ArrayList<Pair<WindowStep, Long>>()
        WindowSteps.listener = { step -> steps += step to started.elapsedNow().inWholeMicroseconds }
        var window: MacosWindow? = null
        try {
            window = MacosWindow(name = "window steps", width = 320, height = 200)
            window.setContent { Box(Modifier.fillMaxSize().background(Color.Red)) }
        } finally {
            WindowSteps.listener = null
            window?.window?.orderOut(null)
        }
        var before = 0L
        val took = steps.joinToString { (step, at) ->
            val tenths = (at - before) / 100
            before = at
            "$step ${tenths / 10}.${tenths % 10}"
        }
        println("window steps, $label, ms each: $took; total ${before / 1000}")
        return steps.map { it.first }
    }
}
