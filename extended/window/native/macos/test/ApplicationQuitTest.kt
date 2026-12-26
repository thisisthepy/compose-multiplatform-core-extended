@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package org.thisisthepy.compose.window.macos

import kotlinx.cinterop.staticCFunction
import platform.AppKit.NSApplication
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSEventModifierFlagCommand
import platform.AppKit.NSMenu
import platform.AppKit.NSMenuItem
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowStyleMaskTitled
import platform.Foundation.NSAppleEventDescriptor
import platform.Foundation.NSAppleEventSendNoReply
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRunLoop
import platform.Foundation.NSRunLoopCommonModes
import platform.Foundation.NSTimer
import platform.posix._exit
import platform.posix.atexit
import platform.posix.getpid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `kAnyTransactionID` and `kAutoGenerateReturnID`, which an event that waits for no answer carries. */
private const val ANY_TRANSACTION = 0
private const val AUTO_RETURN_ID: Short = -1

private var watchingExit = false

/** Whether the application's loop is running, which an exit must not come out of. */
private var insideRun = false

/**
 * A quit in an application that is in `NSApplication.run()`. A quit that takes AppKit's own way
 * out calls `exit(0)` inside `run`, which would read as a pass, so an exit there fails instead.
 */
class ApplicationQuitTest {
    private val app = NSApplication.sharedApplication()

    /** Sends this process the event the Dock and a logout send. */
    private fun sendQuitEvent() {
        val event = NSAppleEventDescriptor.appleEventWithEventClass(
            CORE_EVENT_CLASS,
            eventID = QUIT_APPLICATION,
            targetDescriptor = NSAppleEventDescriptor.descriptorWithProcessIdentifier(getpid()),
            returnID = AUTO_RETURN_ID,
            transactionID = ANY_TRANSACTION,
        )
        event.sendEventWithOptions(NSAppleEventSendNoReply, timeout = 5.0, error = null)
    }

    /** Runs the application with [act] done inside its loop, and says whether [act] ended it. */
    private fun runUntilQuit(act: () -> Unit): Boolean {
        MacosApplicationLoop.install()
        MacosApplicationLoop.forgetQuit()
        var gaveUp = false
        fun later(seconds: Double, what: () -> Unit): NSTimer =
            NSTimer.timerWithTimeInterval(seconds, repeats = false) { _: NSTimer? -> what() }
                .also { NSRunLoop.mainRunLoop.addTimer(it, forMode = NSRunLoopCommonModes) }
        if (!watchingExit) {
            watchingExit = true
            atexit(staticCFunction<Unit> { if (insideRun) _exit(1) })
        }
        insideRun = true
        val timers = listOf(
            later(0.2, act),
            later(10.0) {
                gaveUp = true
                MacosApplicationLoop.end()
            },
        )
        app.run()
        insideRun = false
        timers.forEach { it.invalidate() }
        return !gaveUp
    }

    @Test
    fun fr53_a_quit_from_the_system_lets_the_loop_return() {
        assertTrue(runUntilQuit(::sendQuitEvent), "the quit event ends the loop")
        assertTrue(MacosApplicationLoop.quitRequested, "and it is known to be a quit")
    }

    @Test
    fun fr53_a_second_quit_does_not_end_the_process() {
        val twice = runUntilQuit {
            MacosApplicationLoop.quit()
            MacosApplicationLoop.quit()
        }
        assertTrue(twice)
        assertTrue(MacosApplicationLoop.quitRequested)
    }

    @Test
    fun fr53_a_quit_ends_the_loop_while_a_panel_is_modal() {
        val panel = NSWindow(
            contentRect = NSMakeRect(0.0, 0.0, 120.0, 60.0),
            styleMask = NSWindowStyleMaskTitled,
            backing = NSBackingStoreBuffered,
            defer = true,
        )
        panel.releasedWhenClosed = false
        val ended = runUntilQuit {
            NSRunLoop.mainRunLoop.addTimer(
                NSTimer.timerWithTimeInterval(0.2, repeats = false) { _: NSTimer? -> sendQuitEvent() },
                forMode = NSRunLoopCommonModes,
            )
            app.runModalForWindow(panel)
            panel.orderOut(null)
        }
        assertTrue(ended, "the panel's loop ends and the application's after it")
    }

    @Test
    fun fr53_code_that_terminates_the_application_goes_the_same_way() {
        MacosProcess.install()
        assertNotNull(app.delegate, "the application has a delegate to ask")
        assertTrue(runUntilQuit { app.terminate(null) })
        assertTrue(MacosApplicationLoop.quitRequested)
    }

    @Test
    fun fr53_ending_the_loop_is_not_a_quit() {
        assertTrue(runUntilQuit { MacosApplicationLoop.end() })
        assertFalse(MacosApplicationLoop.quitRequested, "the last window closing asked nobody to quit")
    }

    @Test
    fun fr53_the_application_menu_quits_the_same_way() {
        val target = MacosQuitTarget()
        val bar = applicationMenu("Example", target)
        assertEquals(1L, bar.numberOfItems)
        val menu: NSMenu = assertNotNull(bar.itemAtIndex(0)?.submenu)
        val items = (0 until menu.numberOfItems).map { menu.itemAtIndex(it) as NSMenuItem }
        val hide = items.first()
        assertEquals("Hide Example", hide.title)
        assertEquals("h", hide.keyEquivalent)
        assertNull(hide.target, "the application itself hides")
        val quit = items.last()
        assertEquals("Quit Example", quit.title)
        assertEquals("q", quit.keyEquivalent)
        assertEquals(NSEventModifierFlagCommand, quit.keyEquivalentModifierMask)
        assertTrue(runUntilQuit { menu.performActionForItemAtIndex(menu.numberOfItems - 1) }, "Quit ends the loop")
        assertTrue(MacosApplicationLoop.quitRequested)
    }
}
