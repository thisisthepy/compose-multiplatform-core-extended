@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package org.thisisthepy.compose.window.macos

import kotlinx.cinterop.useContents
import org.thisisthepy.compose.window.macosTitleBarHeight
import platform.AppKit.NSButton
import platform.AppKit.NSView
import platform.AppKit.NSViewFrameDidChangeNotification
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowButton
import platform.AppKit.NSWindowCloseButton
import platform.AppKit.NSWindowDidResizeNotification
import platform.AppKit.NSWindowMiniaturizeButton
import platform.AppKit.NSWindowZoomButton
import platform.AppKit.layoutIfNeeded
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRunLoopAddObserver
import platform.CoreFoundation.CFRunLoopGetMain
import platform.CoreFoundation.CFRunLoopObserverCreateWithHandler
import platform.CoreFoundation.CFRunLoopObserverInvalidate
import platform.CoreFoundation.CFRunLoopObserverRef
import platform.CoreFoundation.kCFRunLoopBeforeWaiting
import platform.CoreFoundation.kCFRunLoopCommonModes
import platform.CoreFoundation.kCFRunLoopExit
import platform.CoreGraphics.CGPointMake
import platform.Foundation.NSNotificationCenter
import platform.darwin.NSObjectProtocol
import kotlin.math.abs

/**
 * Keeps the close, minimise and zoom buttons of [window] centred in a bar lower than the
 * system's, with public calls only. The GraalVM window's twin is `DxcBarButtons`.
 *
 * AppKit has no setting for the buttons' height and lays the title bar out again whenever it
 * likes. A resize or a button's new frame is told, a new title or appearance is not, so the
 * buttons are also looked at before each commit of Core Animation. Nothing is watched while no
 * height is asked for. `scripts/check-macos-button-position.sh` counts the frames in which a
 * button is out of place.
 */
internal class MacosTitleBarButtons(private val window: NSWindow) {
    private var asked: Double? = null

    /** Where AppKit had the buttons, from the window's top. Not the middle of its own bar on macOS 26. */
    private var ownCentre: Double? = null
    private var observer: CFRunLoopObserverRef? = null
    private val notices = mutableListOf<NSObjectProtocol>()

    /** The bar's height in points, or null while none is asked for or the window has no bar yet. */
    var height: Double? = null
        private set

    /** From the start of entering full screen to the end of leaving, when the buttons are AppKit's. */
    var fullScreen: Boolean = false

    /** Centres the buttons in a bar of [points], or gives them back to AppKit for null. */
    fun follow(points: Double?) {
        asked = points
        settle()
        if (points == null) {
            // AppKit moves them only when it next lays the bar out, so they are put back here.
            place(ownCentre)
            stop()
        } else if (observer == null) {
            watch()
        }
    }

    /** Reads the system's bar, which the asked height is held to, and places the buttons. */
    fun settle() {
        if (fullScreen) return
        // The bar's height is only right once the window has done the layout it owes.
        window.layoutIfNeeded()
        val system = systemHeight()
        height = asked?.takeIf { system > 0.0 }?.let { macosTitleBarHeight(it, system) }
        if (height != null && ownCentre == null) {
            ownCentre = window.standardWindowButton(NSWindowCloseButton)?.let(::centreOf)
        }
        place(height?.div(2))
    }

    fun stop() {
        observer?.let {
            CFRunLoopObserverInvalidate(it)
            CFRelease(it)
        }
        observer = null
        notices.forEach { NSNotificationCenter.defaultCenter.removeObserver(it) }
        notices.clear()
    }

    private fun systemHeight(): Double =
        window.frame.useContents { size.height } - window.contentLayoutRect.useContents { size.height }

    private fun buttons(): List<NSButton> = KINDS.mapNotNull { window.standardWindowButton(it) }

    /** [button]'s centre in points from the window's top. */
    private fun centreOf(button: NSButton): Double? {
        val windowHeight = window.frame.useContents { size.height }
        return button.superview?.convertRect(button.frame, toView = null)?.useContents {
            windowHeight - (origin.y + size.height / 2)
        }
    }

    private fun place(centre: Double?) {
        if (centre == null || fullScreen) return
        for (kind in KINDS) {
            val button = window.standardWindowButton(kind) ?: continue
            val parent = button.superview ?: continue
            val below = (centreOf(button) ?: continue) - centre
            if (abs(below) < 0.25) continue
            button.setFrameOrigin(
                button.frame.useContents {
                    CGPointMake(origin.x, if (parent.isFlipped()) origin.y - below else origin.y + below)
                },
            )
        }
    }

    private fun watch() {
        val center = NSNotificationCenter.defaultCenter
        fun on(name: String?, of: Any) {
            notices += center.addObserverForName(name, `object` = of, queue = null) { _ -> place(height?.div(2)) }
        }
        on(NSWindowDidResizeNotification, window)
        // The title bar can move or grow under the buttons without changing their frames.
        val views: Set<NSView> = buttons().flatMap { listOfNotNull(it, it.superview) }.toSet()
        for (view in views) {
            view.postsFrameChangedNotifications = true
            on(NSViewFrameDidChangeNotification, view)
        }
        val created = CFRunLoopObserverCreateWithHandler(
            null,
            kCFRunLoopBeforeWaiting or kCFRunLoopExit,
            true,
            BEFORE_CORE_ANIMATION,
        ) { _, _ -> settle() }
        CFRunLoopAddObserver(CFRunLoopGetMain(), created, kCFRunLoopCommonModes)
        observer = created
    }

    private companion object {
        val KINDS: List<NSWindowButton> = listOf(NSWindowCloseButton, NSWindowMiniaturizeButton, NSWindowZoomButton)

        /** Core Animation commits in a run loop observer of order 2000000. */
        const val BEFORE_CORE_ANIMATION = 1_999_999L
    }
}
