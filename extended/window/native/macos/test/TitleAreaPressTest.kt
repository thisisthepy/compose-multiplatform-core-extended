@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package org.thisisthepy.compose.window.macos

import kotlinx.cinterop.useContents
import org.thisisthepy.compose.window.WindowEvent
import platform.AppKit.NSApplication
import platform.AppKit.NSEvent
import platform.AppKit.NSEventTypeLeftMouseDown
import platform.AppKit.NSEventTypeLeftMouseDragged
import platform.AppKit.NSEventTypeLeftMouseUp
import platform.CoreGraphics.CGPointMake
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A press on the window's content never moves the window by itself.
 *
 * The content reaches under the title bar, and AppKit moves a window by a press on any view
 * there that answers true to `mouseDownCanMoveWindow`, which a view that is not opaque does
 * by default. A drag begun on a button in an application's bar then moved the window by the
 * whole distance and pressed the button too. The content says which presses are presses on
 * a title bar, and the window moves by those and answers a double click as a title bar does.
 */
class TitleAreaPressTest {
    @Test
    fun a_press_on_the_content_does_not_move_the_window() {
        NSApplication.sharedApplication()
        val window = MacosWindow(name = "title area press", width = 200, height = 120)
        try {
            assertFalse(
                window.view.mouseDownCanMoveWindow,
                "the content view lets AppKit move the window by a press on it",
            )
        } finally {
            window.window.orderOut(null)
        }
    }

    @Test
    fun a_move_needs_a_press_that_is_held() {
        NSApplication.sharedApplication()
        val window = MacosWindow(name = "title area move", width = 200, height = 120)
        try {
            val before = window.window.frame.useContents { origin.x to origin.y }
            assertFalse(window.startMove(), "no press is held, so there is nothing to move the window by")
            assertEquals(before, window.window.frame.useContents { origin.x to origin.y })
        } finally {
            window.window.orderOut(null)
        }
    }

    /** The system keeps the release of a press it moves a window by, so the content is told of it. */
    @Test
    fun a_press_that_moves_the_window_ends_once_for_the_content() {
        NSApplication.sharedApplication()
        val window = MacosWindow(name = "title area release", width = 200, height = 120)
        try {
            // The view is put in the window here, as it is before any press of a user can reach it.
            window.initWindow()
            var moves = 0
            window.systemMovesWindow = { moves++ }
            val heard = mutableListOf<Int>()
            window.onEvent = { heard += it.kind }
            window.view.mouseDown(mouse(window, NSEventTypeLeftMouseDown))
            assertTrue(window.startMove(), "a held press was refused")
            assertEquals(0, moves, "the window waits for the pointer")
            window.view.mouseDragged(mouse(window, NSEventTypeLeftMouseDragged))
            assertEquals(1, moves)
            assertEquals(listOf(WindowEvent.POINTER_DOWN, WindowEvent.POINTER_UP), heard)
            window.view.mouseDragged(mouse(window, NSEventTypeLeftMouseDragged))
            window.view.mouseUp(mouse(window, NSEventTypeLeftMouseUp))
            assertEquals(listOf(WindowEvent.POINTER_DOWN, WindowEvent.POINTER_UP), heard, "the press ended twice")
            window.view.mouseDown(mouse(window, NSEventTypeLeftMouseDown))
            window.view.mouseUp(mouse(window, NSEventTypeLeftMouseUp))
            assertEquals(WindowEvent.POINTER_DOWN, heard[2], "the next click is a new press")
            assertEquals(1, moves)
        } finally {
            window.window.orderOut(null)
        }
    }

    private fun mouse(window: MacosWindow, type: ULong): NSEvent = NSEvent.mouseEventWithType(
        type = type,
        location = CGPointMake(100.0, 110.0),
        modifierFlags = 0u,
        timestamp = 1.0,
        windowNumber = window.window.windowNumber,
        context = null,
        eventNumber = 0,
        clickCount = 1,
        pressure = 1.0f,
    )!!

    @Test
    fun the_window_catches_up_with_the_pointer_before_it_is_moved() {
        // Pressed at 500, 400 and waited on for 12 points right and 9 down, which in AppKit's
        // numbering is 9 less: the window starts that much further on, so the pressed point
        // is under the pointer again.
        assertEquals(112.0 to 291.0, originAfterTravel(100.0 to 300.0, press = 500.0 to 400.0, pointer = 512.0 to 391.0))
        assertEquals(100.0 to 300.0, originAfterTravel(100.0 to 300.0, press = 500.0 to 400.0, pointer = 500.0 to 400.0))
    }

    @Test
    fun a_double_click_does_what_the_user_chose_for_title_bars() {
        assertEquals(TitleBarDoubleClick.Minimize, titleBarDoubleClick("Minimize"))
        assertEquals(TitleBarDoubleClick.Nothing, titleBarDoubleClick("None"))
        assertEquals(TitleBarDoubleClick.Zoom, titleBarDoubleClick("Maximize"))
        assertEquals(TitleBarDoubleClick.Zoom, titleBarDoubleClick("Fill"))
        assertEquals(TitleBarDoubleClick.Zoom, titleBarDoubleClick(null), "the system zooms until the user says otherwise")
    }
}
