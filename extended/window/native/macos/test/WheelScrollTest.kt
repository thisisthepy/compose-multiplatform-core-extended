@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package org.thisisthepy.compose.window.macos

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import org.thisisthepy.compose.window.WindowEvent
import platform.AppKit.NSApplication
import platform.AppKit.NSApplicationActivationPolicy
import platform.AppKit.NSEvent
import platform.AppKit.NSEventTypeMouseMoved
import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGEventCreateScrollWheelEvent2
import platform.CoreGraphics.CGEventSetTimestamp
import platform.CoreGraphics.CGEventSetIntegerValueField
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGScrollEventUnit
import platform.CoreGraphics.kCGScrollEventUnitLine
import platform.CoreGraphics.kCGScrollEventUnitPixel
import platform.CoreGraphics.kCGScrollWheelEventMomentumPhase
import platform.CoreGraphics.kCGScrollWheelEventScrollPhase
import platform.Foundation.NSDate
import platform.Foundation.NSDefaultRunLoopMode
import platform.Foundation.NSMakePoint
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSRunLoop
import platform.Foundation.NSRunLoopCommonModes
import platform.Foundation.NSTimer
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A wheel or a trackpad scrolls a real window's content.
 *
 * Nothing scrolled on this window: every scroll reached the scene at the top left corner, and
 * the scrollable under the pointer was never hit; and Compose's macOS scroll distance came
 * from the NSEvent alone, which this window does not hand the scene, so each scroll that did
 * land moved nothing. The column here keeps clear of the corner, so a scroll that went there
 * would be missed.
 *
 * The scroll events are AppKit's own, made with CGEventCreateScrollWheelEvent2 in lines (a
 * wheel) and in pixels (a trackpad), and handed to the content view's scrollWheel as AppKit
 * would hand them.
 */
class WheelScrollTest {

    private class Fixture(
        val window: MacosWindow,
        val heard: MutableList<WindowEvent>,
        val state: ScrollState,
        val columnHeard: MutableList<Offset>,
    ) {
        val scale: Double get() = window.window.backingScaleFactor
    }

    private fun turn(seconds: Double) {
        val begun = kotlin.time.TimeSource.Monotonic.markNow()
        while (begun.elapsedNow().inWholeMilliseconds < seconds * 1000) {
            NSRunLoop.currentRunLoop.runMode(NSDefaultRunLoopMode, beforeDate = NSDate.dateWithTimeIntervalSinceNow(0.02))
        }
    }

    private fun withColumn(body: (Fixture) -> Unit) {
        val application = NSApplication.sharedApplication()
        application.setActivationPolicy(NSApplicationActivationPolicy.NSApplicationActivationPolicyRegular)
        application.finishLaunching()
        val window = MacosWindow(name = "wheel scroll", width = 400, height = 400)
        val timer = NSTimer.timerWithTimeInterval(1.0 / 60.0, repeats = true) { _: NSTimer? -> window.pumpHost(0L) }
        val state = ScrollState(0)
        val columnHeard = ArrayList<Offset>()
        try {
            window.setContent {
                Box(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .offset(COLUMN_X.dp, COLUMN_Y.dp)
                            .size(COLUMN_SIZE.dp)
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        if (event.type == PointerEventType.Scroll) columnHeard += event.changes.first().scrollDelta
                                    }
                                }
                            }
                            .verticalScroll(state),
                    ) {
                        Box(Modifier.size(COLUMN_SIZE.dp, 4000.dp))
                    }
                }
            }
            val heard = ArrayList<WindowEvent>()
            val forward = window.onEvent
            window.onEvent = { event ->
                heard += event
                forward?.invoke(event)
            }
            NSRunLoop.mainRunLoop.addTimer(timer, forMode = NSRunLoopCommonModes)
            window.window.orderFront(null)
            turn(0.5)
            body(Fixture(window, heard, state, columnHeard))
        } finally {
            timer.invalidate()
            window.window.orderOut(null)
        }
    }

    /** A point [x], [y] in content points from the top left, in the window's coordinates. */
    private fun Fixture.inWindow(x: Double, y: Double): CValue<CGPoint> {
        val content = window.window.contentView!!
        val height = content.bounds.useContents { size.height }
        return content.convertPoint(NSMakePoint(x, height - y), toView = null)
    }

    private fun Fixture.moveTo(x: Double, y: Double) {
        window.view.mouseMoved(
            NSEvent.mouseEventWithType(
                type = NSEventTypeMouseMoved,
                location = inWindow(x, y),
                modifierFlags = 0u,
                timestamp = NSProcessInfo.processInfo.systemUptime,
                windowNumber = window.window.windowNumber,
                context = null,
                eventNumber = 0L,
                clickCount = 1,
                pressure = 0f,
            )!!,
        )
    }

    /**
     * AppKit's scroll of [vertical] in [unit]: positive asks for what is above, as AppKit's
     * scrollingDeltaY counts, and negative for what is below.
     *
     * [phase] and [momentum] are CoreGraphics' numbers, not NSEventPhase's: a scroll phase of
     * Began 1, Changed 2, Ended 4, Cancelled 8, MayBegin 128 reads back as NSEvent.phase 1, 4, 8,
     * 16, 32, and a momentum phase of Begin 1, Continue 2, End 3 as momentumPhase 1, 4, 8
     * (docs/trackpad-pan.md, "Tests"). kCGScrollWheelEventIsContinuous is not set: the unit
     * already decides hasPreciseScrollingDeltas, and setting it scales the deltas by ten.
     *
     * [at] is when it happened, as the uptime in seconds.
     */
    private fun Fixture.scroll(
        vertical: Int,
        unit: CGScrollEventUnit,
        phase: Long = 0,
        momentum: Long = 0,
        at: Double = NSProcessInfo.processInfo.systemUptime,
    ) {
        val made = CGEventCreateScrollWheelEvent2(
            source = null,
            units = unit,
            wheelCount = 1u,
            wheel1 = vertical,
            wheel2 = 0,
            wheel3 = 0,
        )!!
        // A scroll event made with no source has timestamp 0 (WindowEvent.TIME_UNKNOWN once read
        // back); AppKit's own carry the uptime, in nanoseconds here, seconds in NSEvent.timestamp.
        CGEventSetTimestamp(made, (at * 1e9).toULong())
        if (phase != 0L) CGEventSetIntegerValueField(made, kCGScrollWheelEventScrollPhase, phase)
        if (momentum != 0L) CGEventSetIntegerValueField(made, kCGScrollWheelEventMomentumPhase, momentum)
        try {
            window.view.scrollWheel(NSEvent.eventWithCGEvent(made)!!)
        } finally {
            CFRelease(made)
        }
    }

    // AppKit's zero horizontal travel arrives negated, as -0, which an Offset tells apart from 0.
    private fun plain(x: Float, y: Float) = Offset(x + 0f, y + 0f)

    private fun Fixture.scrolls() = heard.filter { it.kind == WindowEvent.SCROLL }

    /** The scroll position settles once the scroll's animation ends; waits for that. */
    private fun Fixture.settled(): Int {
        var last = state.value
        var still = 0
        val begun = kotlin.time.TimeSource.Monotonic.markNow()
        while (still < 10 && begun.elapsedNow().inWholeMilliseconds < 3000) {
            turn(0.05)
            if (state.value == last) still++ else still = 0
            last = state.value
        }
        return last
    }

    /** Ten dp a line, in the scene's pixels; the scene's density is the backing scale. */
    private fun Fixture.lines(count: Int): Double = count * 10 * scale

    @Test
    fun a_wheel_over_the_column_reaches_it_with_the_travel_in_lines() = withColumn { f ->
        f.moveTo(COLUMN_X + 75.0, COLUMN_Y + 75.0)
        f.heard.clear()
        f.scroll(-3, kCGScrollEventUnitLine)
        f.scroll(3, kCGScrollEventUnitLine)
        turn(0.3)
        assertEquals(
            listOf(Offset(0f, 3f), Offset(0f, -3f)),
            f.scrolls().map { plain(it.x, it.y) },
            "the window sends three lines down and three up",
        )
        assertEquals(
            listOf(Offset(0f, 3f), Offset(0f, -3f)),
            f.columnHeard.map { plain(it.x, it.y) },
            "both reached the column under the pointer, not the corner",
        )
    }

    @Test
    fun a_trackpad_over_the_column_reaches_it_with_ten_points_a_line() = withColumn { f ->
        f.moveTo(COLUMN_X + 75.0, COLUMN_Y + 75.0)
        f.heard.clear()
        f.scroll(-30, kCGScrollEventUnitPixel)
        turn(0.3)
        assertEquals(listOf(Offset(0f, 3f)), f.scrolls().map { plain(it.x, it.y) }, "thirty points are three lines")
        assertEquals(listOf(Offset(0f, 3f)), f.columnHeard.map { plain(it.x, it.y) }, "it reached the column under the pointer")
    }

    @Test
    fun a_scroll_before_any_move_is_placed_where_the_pointer_is_now() = withColumn { f ->
        f.scroll(-1, kCGScrollEventUnitLine)
        val scroll = f.heard.indexOfFirst { it.kind == WindowEvent.SCROLL }
        assertTrue(scroll >= 0, "the scroll was sent: ${f.heard}")
        val place = assertNotNull(
            f.heard.subList(0, scroll).lastOrNull {
                it.kind == WindowEvent.POINTER_MOVE || it.kind == WindowEvent.POINTER_ENTER
            },
            "the scene was told where the pointer is before the scroll: ${f.heard}",
        )
        val now = scenePoint(f.window.view, f.window.window.mouseLocationOutsideOfEventStream, f.scale)
        assertEquals(now.x, place.x, 1f, "at the pointer's place now")
        assertEquals(now.y, place.y, 1f, "at the pointer's place now")
    }

    // The two below scroll the column end to end. They need the fork's foundation with the
    // macOS scroll distance worked out from the travel when no NSEvent comes with it. CI builds
    // that foundation from the same commit before it runs these; a local run against an older
    // published foundation fails them with the position still at 0.

    @Test
    fun a_wheel_moves_the_column_the_way_an_appkit_view_moves() = withColumn { f ->
        f.moveTo(COLUMN_X + 75.0, COLUMN_Y + 75.0)
        // A wheel turned toward the reader (natural scrolling off): AppKit's -3 lines, what is
        // below comes into view and the scroll position grows by three lines.
        f.scroll(-3, kCGScrollEventUnitLine)
        val down = f.settled()
        assertTrue(abs(down - f.lines(3)) <= 1.0, "three lines down is ${f.lines(3)} pixels, was $down")
        f.scroll(2, kCGScrollEventUnitLine)
        val up = f.settled()
        assertTrue(abs(up - f.lines(1)) <= 1.0, "two lines back up leaves ${f.lines(1)} pixels, was $up")
    }

    @Test
    fun a_trackpad_moves_the_column_as_far_as_the_fingers_moved() = withColumn { f ->
        f.moveTo(COLUMN_X + 75.0, COLUMN_Y + 75.0)
        // Two fingers pushed up with natural scrolling on: AppKit's -40 points, the content
        // follows them up by forty points.
        f.scroll(-40, kCGScrollEventUnitPixel)
        val moved = f.settled()
        val expected = 40 * f.scale
        assertTrue(abs(moved - expected) <= 1.0, "forty points are $expected pixels, was $moved")
    }

    private fun Fixture.pans() = heard.filter {
        it.kind == WindowEvent.PAN_START || it.kind == WindowEvent.PAN_MOVE || it.kind == WindowEvent.PAN_END ||
            it.kind == WindowEvent.SCROLL
    }

    /**
     * Two fingers down, pushed up 40 points three times (natural scrolling on), lifted [rest]
     * seconds after the last push.
     *
     * The events carry times [PAN_STEP] apart, not the times this loop got to them. The speed at
     * the lift comes from those times, and a push more than 40 ms before the next event counts as
     * fingers at rest, so on a slow machine the clock's own times lost the fling. Pushes waiting
     * together are added up, with the last one's time, so the whole gesture has to fit in 40 ms.
     *
     * The gesture is over by the time it is sent, as a real one is: the scene gives an event from
     * the future the time it is now, and the times between such events would be lost.
     */
    private fun Fixture.pushUpThreeTimes(rest: Double = PAN_STEP) {
        val long = 3 * PAN_STEP + rest
        turn(long + 0.1)
        val began = NSProcessInfo.processInfo.systemUptime - long - 0.05
        scroll(0, kCGScrollEventUnitPixel, phase = CG_BEGAN, at = began)
        for (push in 1..3) scroll(-40, kCGScrollEventUnitPixel, phase = CG_CHANGED, at = began + push * PAN_STEP)
        scroll(0, kCGScrollEventUnitPixel, phase = CG_ENDED, at = began + 3 * PAN_STEP + rest)
    }

    @Test
    fun a_trackpad_gesture_is_a_pan_in_pixels_with_a_lift() = withColumn { f ->
        f.moveTo(COLUMN_X + 75.0, COLUMN_Y + 75.0)
        f.heard.clear()
        f.pushUpThreeTimes()
        val s = f.scale.toFloat()
        assertEquals(
            listOf(
                WindowEvent.PAN_START to Offset.Zero,
                WindowEvent.PAN_MOVE to Offset(0f, 40f * s),
                WindowEvent.PAN_MOVE to Offset(0f, 40f * s),
                WindowEvent.PAN_MOVE to Offset(0f, 40f * s),
                WindowEvent.PAN_END to Offset.Zero,
            ),
            f.pans().map { it.kind to plain(it.x, it.y) },
            "the window sends the gesture as a pan, not as a scroll",
        )
        assertTrue(f.pans().all { it.timeMillis != WindowEvent.TIME_UNKNOWN }, "every pan record has the event's time")
        // The fork's foundation scrolls a pan as the fingers moved, then flings on the lift.
        turn(0.05)
        val lifted = f.state.value
        assertTrue(lifted >= 120 * f.scale - 1, "three moves of 40 points are ${120 * f.scale} pixels, was $lifted")
        val flung = f.settled()
        assertTrue(flung > lifted, "the lift flings the column on, from $lifted to $flung")
    }

    @Test
    fun fingers_that_rest_before_the_lift_do_not_fling() = withColumn { f ->
        f.moveTo(COLUMN_X + 75.0, COLUMN_Y + 75.0)
        f.pushUpThreeTimes(rest = 0.1)
        val stopped = f.settled()
        assertTrue(
            abs(stopped - 120 * f.scale) <= 1.0,
            "three moves of 40 points and no fling are ${120 * f.scale} pixels, was $stopped",
        )
    }

    @Test
    fun the_momentum_after_a_lift_sends_nothing() = withColumn { f ->
        f.moveTo(COLUMN_X + 75.0, COLUMN_Y + 75.0)
        f.pushUpThreeTimes()
        f.heard.clear()
        f.scroll(-30, kCGScrollEventUnitPixel, momentum = CG_MOMENTUM_BEGIN)
        f.scroll(-20, kCGScrollEventUnitPixel, momentum = CG_MOMENTUM_CONTINUE)
        f.scroll(0, kCGScrollEventUnitPixel, momentum = CG_MOMENTUM_END)
        assertEquals(emptyList(), f.pans(), "momentum neither scrolls nor pans")
    }

    @Test
    fun fingers_that_rest_and_lift_send_nothing() = withColumn { f ->
        f.moveTo(COLUMN_X + 75.0, COLUMN_Y + 75.0)
        f.heard.clear()
        f.scroll(0, kCGScrollEventUnitPixel, phase = CG_MAY_BEGIN)
        f.scroll(0, kCGScrollEventUnitPixel, phase = CG_CANCELLED)
        assertEquals(emptyList(), f.pans())
    }

    private companion object {
        // CoreGraphics' kCGScrollPhase* and kCGMomentumScrollPhase* numbers.
        const val CG_BEGAN = 1L
        const val CG_CHANGED = 2L
        const val CG_ENDED = 4L
        const val CG_CANCELLED = 8L
        const val CG_MAY_BEGIN = 128L
        const val CG_MOMENTUM_BEGIN = 1L
        const val CG_MOMENTUM_CONTINUE = 2L
        const val CG_MOMENTUM_END = 3L

        /** Seconds between a gesture's events: a trackpad's 120 a second, rounded to whole ms. */
        const val PAN_STEP = 0.008

        // Clear of the top left corner, where every scroll used to land.
        const val COLUMN_X = 100
        const val COLUMN_Y = 100
        const val COLUMN_SIZE = 150
    }
}
