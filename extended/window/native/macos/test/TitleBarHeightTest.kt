@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package org.thisisthepy.compose.window.macos

import kotlinx.cinterop.useContents
import platform.AppKit.NSApplication
import platform.AppKit.NSWindowCloseButton
import platform.AppKit.NSWindowMiniaturizeButton
import platform.AppKit.NSWindowZoomButton
import platform.Foundation.NSDate
import platform.Foundation.NSDefaultRunLoopMode
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRunLoop
import platform.Foundation.compare
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** The window buttons follow the height the application gives its own bar (compose-rust#1302). */
class TitleBarHeightTest {
    private fun spin(seconds: Double = 0.2) {
        val until = NSDate.dateWithTimeIntervalSinceNow(seconds)
        while (until.compare(NSDate()) > 0) {
            NSRunLoop.currentRunLoop.runMode(NSDefaultRunLoopMode, beforeDate = until)
        }
    }

    /** Each button's centre in points from the window's top. */
    private fun centres(window: MacosWindow): List<Double> {
        val height = window.window.frame.useContents { size.height }
        return listOf(NSWindowCloseButton, NSWindowMiniaturizeButton, NSWindowZoomButton).map { kind ->
            val button = window.window.standardWindowButton(kind)!!
            button.superview!!.convertRect(button.frame, toView = null).useContents {
                height - (origin.y + size.height / 2)
            }
        }
    }

    private fun assertCentred(window: MacosWindow, at: Double, bar: Float, say: String) {
        for (centre in centres(window)) assertEquals(at, centre, 0.5, "$say: the buttons' centre")
        window.measureCaption()
        assertEquals(bar, barHeight(window), 0.5f, "$say: the strip's height")
    }

    private fun barHeight(window: MacosWindow): Float = window.caption.value.height.value

    @Test
    fun fr19_macos_a_window_opens_with_the_bar_height_it_was_given() {
        NSApplication.sharedApplication()
        val window = MacosWindow("bar", 480, 320)
        window.setTitleBarHeight(36.0)
        window.initWindow()
        try {
            spin()
            assertCentred(window, 18.0, 36f, "given before the window opened")
            window.setTitleBarHeight(null)
            val own = centres(window).first()
            window.window.title = "laid out again"
            spin()
            assertEquals(own, centres(window).first(), 0.5, "given back where AppKit puts them itself")
        } finally {
            window.close()
            spin(0.05)
        }
    }

    @Test
    fun fr19_macos_the_window_buttons_centre_in_the_bar_height() {
        NSApplication.sharedApplication()
        val window = MacosWindow("bar", 480, 320)
        window.initWindow()
        try {
            spin()
            window.measureCaption()
            val system = barHeight(window)
            val before = centres(window).first()
            val width = window.caption.value.buttonsWidth

            window.setTitleBarHeight(36.0)
            assertCentred(window, 18.0, 36f, "asked for 36")
            assertEquals(width, window.caption.value.buttonsWidth, "the buttons' room along the bar is unchanged")

            window.window.setFrame(NSMakeRect(80.0, 80.0, 700.0, 520.0), display = true)
            spin()
            assertCentred(window, 18.0, 36f, "after a resize")
            window.window.title = "another title"
            spin()
            assertCentred(window, 18.0, 36f, "after a new title")
            window.beginFullScreen()
            assertEquals(0f, barHeight(window), "full screen has no bar")
            window.endFullScreen()
            spin()
            assertCentred(window, 18.0, 36f, "after full screen")

            window.setTitleBarHeight(10.0)
            assertCentred(window, 14.0, 28f, "a bar lower than the buttons need")
            window.setTitleBarHeight(400.0)
            assertCentred(window, system / 2.0, system, "a bar taller than the system's")
            window.setTitleBarHeight(36.0)
            window.setTitleBarHeight(null)
            assertCentred(window, before, system, "given back")
        } finally {
            window.close()
            spin(0.05)
        }
    }
}
