@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package org.thisisthepy.compose.window.macos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.cinterop.CValue
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.readValue
import kotlinx.cinterop.toKString
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import org.thisisthepy.compose.window.PixelRect
import org.thisisthepy.compose.window.PixelRoundRect
import org.thisisthepy.compose.window.WindowEvent
import org.thisisthepy.compose.window.WebView
import org.thisisthepy.compose.window.WebViewConfig
import org.thisisthepy.compose.window.WebViewListener
import org.thisisthepy.compose.window.apple.webview.AppleWebViewHost
import platform.AppKit.NSApplication
import platform.AppKit.NSApplicationActivationPolicy
import platform.AppKit.NSBitmapImageFileType
import platform.AppKit.NSBitmapImageRep
import platform.AppKit.NSColor
import platform.AppKit.NSCursor
import platform.AppKit.NSEvent
import platform.AppKit.NSEventType
import platform.AppKit.NSEventTypeLeftMouseDown
import platform.AppKit.NSEventTypeLeftMouseUp
import platform.AppKit.NSEventTypeMouseMoved
import platform.AppKit.NSView
import platform.AppKit.NSWindow
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSWindowStyleMaskTitled
import platform.AppKit.representationUsingType
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGRect
import platform.Foundation.NSDate
import platform.Foundation.NSDefaultRunLoopMode
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSRunLoop
import platform.Foundation.NSRunLoopCommonModes
import platform.Foundation.NSTimer
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runMode
import platform.Foundation.writeToFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A plain view of one colour that takes the keyboard when clicked, as a web view does. */
private class SolidView : NSView(NSMakeRect(0.0, 0.0, 10.0, 10.0)) {
    init {
        wantsLayer = true
        layer?.backgroundColor = NSColor.redColor.CGColor
    }

    override fun acceptsFirstResponder() = true

    // Takes the click that also brings the window forward, as a web view does.
    override fun acceptsFirstMouse(event: NSEvent?) = true
}

/**
 * A native view placed in a real window through [MacosNativeViews]: where it shows, what the
 * window's own image shows through a hole in it, where the pointer and the keyboard go, and
 * what the scene is told.
 *
 * The scene is one green colour and the slot's view one red colour, so the window's own image
 * (taken through CGWindowListCreateImage, which needs no permission for the process's own
 * windows) says which one is on top at a pixel. A runner with no screen to capture from skips
 * the image checks and says so; everything else runs there too.
 *
 * `DXC_NATIVE_VIEW_CAPTURE=<file.png>` saves the image the hole check looked at.
 */
class NativeViewSlotTest {
    private class Fixture(val window: MacosWindow, val views: MacosNativeViews, val heard: MutableList<WindowEvent>) {
        val scale: Double get() = window.window.backingScaleFactor
        fun px(points: Int): Int = (points * scale).toInt()
        fun kinds(): List<Int> = heard.map { it.kind }
    }

    private fun turn(seconds: Double) {
        val begun = kotlin.time.TimeSource.Monotonic.markNow()
        while (begun.elapsedNow().inWholeMilliseconds < seconds * 1000) {
            NSRunLoop.currentRunLoop.runMode(NSDefaultRunLoopMode, beforeDate = NSDate.dateWithTimeIntervalSinceNow(0.02))
        }
    }

    /** [laidOut] runs in the scene's layout, each time the content's size changed. */
    private fun withSlot(
        laidOut: (MacosWindow) -> Unit = {},
        transparent: Boolean = false,
        body: (Fixture, SolidView) -> Unit,
    ) {
        val application = NSApplication.sharedApplication()
        application.setActivationPolicy(NSApplicationActivationPolicy.NSApplicationActivationPolicyRegular)
        application.finishLaunching()
        application.activateIgnoringOtherApps(true)
        val window = MacosWindow(name = "native view", width = 400, height = 320, transparent = transparent)
        val timer = NSTimer.timerWithTimeInterval(1.0 / 60.0, repeats = true) { _: NSTimer? -> window.pumpHost(0L) }
        try {
            window.setContent {
                Box(Modifier.fillMaxSize().background(Color(0xFF00C000)).onSizeChanged { laidOut(window) })
            }
            val heard = ArrayList<WindowEvent>()
            val forward = window.onEvent
            window.onEvent = { event ->
                heard += event
                forward?.invoke(event)
            }
            NSRunLoop.mainRunLoop.addTimer(timer, forMode = NSRunLoopCommonModes)
            window.window.makeKeyAndOrderFront(null)
            turn(0.5)
            val views = window.nativeViews
            val fixture = Fixture(window, views, heard)
            val view = SolidView()
            assertTrue(views.attach(1, view.objcPtr().toLong()), "a plain view can be attached")
            assertFalse(views.attach(2, view.objcPtr().toLong()), "the same view twice cannot")
            assertFalse(views.attach(1, SolidView().objcPtr().toLong()), "the same id twice cannot")
            assertFalse(views.attach(3, 0L), "nor a null handle")
            assertTrue(view.superview != null && view.superview!!.hidden, "attached hidden")
            views.setFrame(1, fixture.px(SLOT_X), fixture.px(SLOT_Y), fixture.px(SLOT_W), fixture.px(SLOT_H))
            views.setVisible(1, true)
            turn(0.3)
            body(fixture, view)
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

    private fun Fixture.mouse(type: NSEventType, x: Double, y: Double): NSEvent =
        NSEvent.mouseEventWithType(
            type = type,
            location = inWindow(x, y),
            modifierFlags = 0u,
            timestamp = NSProcessInfo.processInfo.systemUptime,
            windowNumber = window.window.windowNumber,
            context = null,
            eventNumber = 0L,
            clickCount = 1,
            pressure = if (type == NSEventTypeLeftMouseDown) 1f else 0f,
        )!!

    private fun Fixture.click(x: Double, y: Double) {
        window.window.sendEvent(mouse(NSEventTypeLeftMouseDown, x, y))
        window.window.sendEvent(mouse(NSEventTypeLeftMouseUp, x, y))
    }

    /** What the window's image shows at a point of its content, in points: 'S' scene, 'V' view, '?' neither. */
    private class Image(val pixels: ByteArray, val width: Int, val height: Int, val left: Double, val top: Double, val scale: Double) {
        fun at(x: Int, y: Int): Char {
            val ix = (left + x * scale).toInt()
            val iy = (top + y * scale).toInt()
            if (ix !in 0 until width || iy !in 0 until height) return '?'
            val i = (iy * width + ix) * 4
            val r = pixels[i].toInt() and 0xFF
            val g = pixels[i + 1].toInt() and 0xFF
            val b = pixels[i + 2].toInt() and 0xFF
            return when {
                r > 180 && g < 80 && b < 80 -> 'V'
                g > 140 && r < 80 && b < 80 -> 'S'
                else -> '?'
            }
        }

        /** Its red, green and blue, for a failure to say what stood there instead. */
        fun colourAt(x: Int, y: Int): String {
            val ix = (left + x * scale).toInt()
            val iy = (top + y * scale).toInt()
            if (ix !in 0 until width || iy !in 0 until height) return "outside the image"
            return (0..2).joinToString(" ") { (pixels[(iy * width + ix) * 4 + it].toInt() and 0xFF).toString() }
        }
    }

    private fun Fixture.image(saveTo: String? = null): Image? {
        @Suppress("DEPRECATION")
        val image: CGImageRef = platform.CoreGraphics.CGWindowListCreateImage(
            platform.CoreGraphics.CGRectNull.readValue(),
            1u shl 3,
            window.window.windowNumber.toUInt(),
            (1u shl 0) or (1u shl 3),
        ) ?: return null
        val width = platform.CoreGraphics.CGImageGetWidth(image).toInt()
        val height = platform.CoreGraphics.CGImageGetHeight(image).toInt()
        if (saveTo != null) {
            NSBitmapImageRep(cGImage = image)
                .representationUsingType(NSBitmapImageFileType.NSBitmapImageFileTypePNG, properties = emptyMap<Any?, Any?>())
                ?.writeToFile(saveTo, atomically = true)
        }
        val pixels = ByteArray(width * height * 4)
        pixels.usePinned { pinned ->
            val space = platform.CoreGraphics.CGColorSpaceCreateDeviceRGB()
            val context = platform.CoreGraphics.CGBitmapContextCreate(
                pinned.addressOf(0), width.toULong(), height.toULong(), 8u, (width * 4).toULong(), space,
                platform.CoreGraphics.CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value,
            )
            platform.CoreGraphics.CGContextDrawImage(
                context, platform.CoreGraphics.CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), image,
            )
            platform.CoreGraphics.CGContextRelease(context)
            platform.CoreGraphics.CGColorSpaceRelease(space)
        }
        platform.CoreGraphics.CGImageRelease(image)
        val content = window.window.contentView!!
        val rect: CValue<CGRect> = content.convertRect(content.bounds, toView = null)
        val windowHeight = window.window.frame.useContents { size.height }
        val imageScale = width / window.window.frame.useContents { size.width }
        val left = rect.useContents { origin.x } * imageScale
        val top = rect.useContents { windowHeight - (origin.y + size.height) } * imageScale
        val image2 = Image(pixels, width, height, left, top, imageScale)
        // A screen that is locked or absent gives an image with neither colour in it.
        if (image2.at(5, 300) != 'S') return null
        return image2
    }

    @Test
    fun a_move_that_keeps_the_size_and_a_resize_that_keeps_the_place_each_land_where_set_frame_says() = withSlot { f, view ->
        val container = view.superview!!
        val height = f.window.window.contentView!!.bounds.useContents { size.height }
        fun placed() = container.frame.useContents { listOf(origin.x, origin.y, size.width, size.height) } +
            view.frame.useContents { listOf(origin.x, origin.y, size.width, size.height) }
        // Moved only, as a scroll does: the container goes, the view inside it stays put.
        f.views.setFrame(1, f.px(SLOT_X + 7), f.px(SLOT_Y + 30), f.px(SLOT_W), f.px(SLOT_H))
        assertEquals(
            listOf((SLOT_X + 7).toDouble(), height - SLOT_Y - 30 - SLOT_H, SLOT_W.toDouble(), SLOT_H.toDouble(), 0.0, 0.0, SLOT_W.toDouble(), SLOT_H.toDouble()),
            placed(),
        )
        // Resized only: the top edge stays where it was, so the unflipped origin moves down by the growth.
        f.views.setFrame(1, f.px(SLOT_X + 7), f.px(SLOT_Y + 30), f.px(SLOT_W + 12), f.px(SLOT_H + 8))
        assertEquals(
            listOf((SLOT_X + 7).toDouble(), height - SLOT_Y - 30 - SLOT_H - 8, (SLOT_W + 12).toDouble(), (SLOT_H + 8).toDouble(), 0.0, 0.0, (SLOT_W + 12).toDouble(), (SLOT_H + 8).toDouble()),
            placed(),
        )
        // Clipped from the top while it moves: the container shrinks to what shows, the view keeps its whole frame.
        f.views.setFrameAndVisibleRegion(1, f.px(SLOT_X), f.px(SLOT_Y), f.px(SLOT_W), f.px(SLOT_H), PixelRect(0, f.px(SLOT_Y + 40), f.px(400), f.px(320)), emptyList())
        assertEquals(
            listOf(SLOT_X.toDouble(), height - SLOT_Y - SLOT_H, SLOT_W.toDouble(), (SLOT_H - 40).toDouble(), 0.0, 0.0, SLOT_W.toDouble(), SLOT_H.toDouble()),
            placed(),
        )
    }

    @Test
    fun a_frame_and_region_set_before_the_view_is_attached_are_applied_when_it_is() = withSlot { f, _ ->
        // As the scene does when it lays out before the caller attaches: the placing comes first.
        val content = f.window.window.contentView!!
        val height = content.bounds.useContents { size.height }
        f.views.setFrame(7, f.px(SLOT_X + 10), f.px(SLOT_Y + 5), f.px(SLOT_W - 20), f.px(SLOT_H))
        f.views.setVisibleRegion(7, PixelRect(0, 0, f.px(400), f.px(SLOT_Y + 5 + SLOT_H / 2)), emptyList())
        val late = SolidView()
        assertTrue(f.views.attach(7, late.objcPtr().toLong()), "a second view can be attached")
        val region = f.views.slot(7)!!.region
        assertEquals(PixelRect(f.px(SLOT_X + 10), f.px(SLOT_Y + 5), f.px(SLOT_W - 20), f.px(SLOT_H)), region.frame)
        assertEquals(PixelRect(0, 0, f.px(400), f.px(SLOT_Y + 5 + SLOT_H / 2)), region.clip)
        val frame = late.superview!!.frame
        frame.useContents {
            assertEquals((SLOT_X + 10).toDouble(), origin.x, "x of the placing made before attach")
            assertEquals(height - SLOT_Y - 5 - SLOT_H / 2, origin.y, "y, from the top, of what shows")
            assertEquals((SLOT_W - 20).toDouble(), size.width)
            assertEquals((SLOT_H / 2).toDouble(), size.height, "the clip set before attach")
        }

        // Detached, the slot's placing is forgotten: attached again, it starts unplaced.
        f.views.detach(7)
        assertTrue(f.views.attach(7, late.objcPtr().toLong()), "attached again")
        assertEquals(PixelRect(0, 0, 0, 0), f.views.slot(7)!!.region.frame)
        f.views.detach(7)
    }

    @Test
    fun the_view_is_placed_where_set_frame_says_in_points_of_the_backing_scale() = withSlot { f, view ->
        val container = view.superview!!
        val content = f.window.window.contentView!!
        val height = content.bounds.useContents { size.height }
        container.frame.useContents {
            assertEquals(SLOT_X.toDouble(), origin.x, "x: ${f.px(SLOT_X)} pixels at scale ${f.scale}")
            assertEquals(height - SLOT_Y - SLOT_H, origin.y, "y, from the top")
            assertEquals(SLOT_W.toDouble(), size.width)
            assertEquals(SLOT_H.toDouble(), size.height)
        }
        assertSame(content, container.superview, "a sibling of the scene's view in the content view")
        assertEquals(f.views.parentHandle, content.objcPtr().toLong())
        assertTrue(content.subviews.indexOf(container) > content.subviews.indexOf(f.window.view), "above the scene")

        f.views.setFrame(1, f.px(SLOT_X + 10), f.px(SLOT_Y + 5), f.px(SLOT_W - 20), f.px(SLOT_H))
        container.frame.useContents {
            assertEquals((SLOT_X + 10).toDouble(), origin.x)
            assertEquals(height - SLOT_Y - 5 - SLOT_H, origin.y)
            assertEquals((SLOT_W - 20).toDouble(), size.width)
        }
        f.views.setFrame(1, f.px(SLOT_X), f.px(SLOT_Y), f.px(SLOT_W), f.px(SLOT_H))
        turn(0.3)
        val image = f.image()
        if (image == null) {
            println("native view: no image of the window to look at")
            return@withSlot
        }
        assertEquals('V', image.at(SLOT_X + 2, SLOT_Y + 2), "the view's top left corner")
        assertEquals('S', image.at(SLOT_X - 2, SLOT_Y + 2), "left of it the scene")
        assertEquals('S', image.at(SLOT_X + 2, SLOT_Y - 2), "above it the scene")
        assertEquals('V', image.at(SLOT_X + SLOT_W - 2, SLOT_Y + SLOT_H - 2), "its bottom right corner")
        assertEquals('S', image.at(SLOT_X + SLOT_W + 2, SLOT_Y + SLOT_H - 2), "right of it the scene")
    }

    @Test
    fun a_rounded_hole_and_a_clip_show_the_scene_where_they_cut_the_view() = withSlot { f, _ ->
        // A hole at the view's top left corner only, so a mask upside down would show.
        f.views.setVisibleRegion(
            1,
            clip = PixelRect(0, 0, f.px(SLOT_X + SLOT_W - 40), f.px(1000)),
            holes = listOf(PixelRoundRect(f.px(SLOT_X), f.px(SLOT_Y), f.px(80), f.px(60), cornerRadius = f.px(24))),
        )
        turn(0.3)
        val image = f.image(platform.posix.getenv("DXC_NATIVE_VIEW_CAPTURE")?.toKString())
        if (image != null) {
            assertEquals('S', image.at(SLOT_X + 40, SLOT_Y + 30), "the scene in the middle of the hole")
            assertEquals('V', image.at(SLOT_X + 2, SLOT_Y + 2), "the view in the hole's rounded-off corner")
            assertEquals('S', image.at(SLOT_X + 40, SLOT_Y + 2), "the scene along the hole's top edge past the corner")
            assertEquals('V', image.at(SLOT_X + 40, SLOT_Y + SLOT_H - 10), "the view below the hole, not a hole mirrored there")
            assertEquals('V', image.at(SLOT_X + 100, SLOT_Y + 30), "the view right of the hole")
            assertEquals('S', image.at(SLOT_X + SLOT_W - 20, SLOT_Y + 30), "the scene past the clip")
        } else {
            println("native view: no image of the window to look at")
        }
        // The pointer goes the same way: a click in the hole is the scene's, one beside it the view's.
        f.heard.clear()
        f.click(SLOT_X + 40.0, SLOT_Y + 30.0)
        assertTrue(WindowEvent.POINTER_DOWN in f.kinds(), "a click in the hole reaches the scene")
        f.heard.clear()
        f.click(SLOT_X + 100.0, SLOT_Y + 30.0)
        assertFalse(WindowEvent.POINTER_DOWN in f.kinds(), "a click on the view does not: ${f.heard}")
        f.heard.clear()
        f.click(SLOT_X + SLOT_W - 20.0, SLOT_Y + 30.0)
        assertTrue(WindowEvent.POINTER_DOWN in f.kinds(), "a click past the clip reaches the scene")
    }

    @Test
    fun overlapping_holes_are_both_cut_out() = withSlot { f, _ ->
        f.views.setVisibleRegion(
            1,
            clip = null,
            holes = listOf(
                PixelRoundRect(f.px(SLOT_X + 20), f.px(SLOT_Y + 20), f.px(60), f.px(60), cornerRadius = f.px(8)),
                PixelRoundRect(f.px(SLOT_X + 50), f.px(SLOT_Y + 50), f.px(60), f.px(60), cornerRadius = f.px(8)),
            ),
        )
        turn(0.3)
        val image = f.image() ?: return@withSlot println("native view: no image of the window to look at")
        assertEquals('S', image.at(SLOT_X + 65, SLOT_Y + 65), "where the two holes overlap")
        assertEquals('S', image.at(SLOT_X + 30, SLOT_Y + 30), "in the first only")
        assertEquals('S', image.at(SLOT_X + 100, SLOT_Y + 100), "in the second only")
        assertEquals('V', image.at(SLOT_X + 150, SLOT_Y + 30), "outside both")
    }

    @Test
    fun a_hidden_view_is_kept_and_shows_again() = withSlot { f, view ->
        val container = view.superview!!
        f.views.setVisible(1, false)
        assertTrue(container.hidden)
        assertSame(container, view.superview, "the view is kept")
        turn(0.3)
        f.image()?.let { assertEquals('S', it.at(SLOT_X + 50, SLOT_Y + 50), "the scene where the view was") }
        f.heard.clear()
        f.click(SLOT_X + 50.0, SLOT_Y + 50.0)
        assertTrue(WindowEvent.POINTER_DOWN in f.kinds(), "a hidden view takes no click")
        f.views.setVisible(1, true)
        turn(0.3)
        f.image()?.let { assertEquals('V', it.at(SLOT_X + 50, SLOT_Y + 50), "the view again") }
    }

    @Test
    fun the_backdrop_blur_is_held_still_while_a_view_shows() = withSlot(transparent = true) { f, _ ->
        val backdrop = f.window.window.contentView!!.subviews.first() as platform.AppKit.NSVisualEffectView
        val inactive = platform.AppKit.NSVisualEffectState.NSVisualEffectStateInactive
        val follows = platform.AppKit.NSVisualEffectState.NSVisualEffectStateFollowsWindowActiveState
        assertEquals(inactive, backdrop.state, "a live blur would let the view reach the screen apart from its frame")
        f.views.setVisible(1, false)
        assertEquals(follows, backdrop.state, "with no view showing it follows the window again")
        val second = SolidView()
        assertTrue(f.views.attach(2, second.objcPtr().toLong()))
        f.views.setVisible(2, true)
        f.views.setVisible(1, true)
        f.views.detach(2)
        assertEquals(inactive, backdrop.state, "one view still shows")
        f.views.detach(1)
        assertEquals(follows, backdrop.state, "none left")
    }

    @Test
    fun a_click_in_the_view_gives_it_the_keyboard_and_focus_scene_takes_it_back() = withSlot { f, view ->
        if (!f.window.window.keyWindow) {
            // No key window to be had (the process is not the active one): the window is told
            // it is key, as AppKit would tell it, so the focus events are reported.
            println("native view: the window cannot become key here; told it is key directly")
            f.window.window.becomeKeyWindow()
        }
        f.heard.clear()
        f.click(SLOT_X + 50.0, SLOT_Y + 50.0)
        assertSame<Any?>(view, f.window.window.firstResponder, "the clicked view is first responder")
        assertEquals(1, f.views.focused)
        assertFalse(WindowEvent.POINTER_DOWN in f.kinds(), "the scene did not get the click: ${f.heard}")
        assertEquals(listOf(WindowEvent.NativeViewFocusIn(1)), f.heard.filter { it.isFocusEvent() })
        f.heard.clear()
        f.views.focusScene()
        assertSame<Any?>(f.window.view, f.window.window.firstResponder, "the scene's view is first responder")
        assertEquals(listOf(WindowEvent.NativeViewFocusOut(1)), f.heard.filter { it.isFocusEvent() })
        f.heard.clear()
        f.views.focus(1)
        assertSame<Any?>(view, f.window.window.firstResponder, "focus(id) gives it back")
        f.heard.clear()
        f.click(SLOT_X - 20.0, SLOT_Y + 50.0)
        assertSame<Any?>(f.window.view, f.window.window.firstResponder, "a click on the scene takes it back")
        assertEquals(listOf(WindowEvent.NativeViewFocusOut(1)), f.heard.filter { it.isFocusEvent() })
    }

    @Test
    fun the_window_losing_and_regaining_key_says_focus_out_and_in() = withSlot { f, view ->
        f.views.focus(1)
        val other = NSWindow(
            contentRect = NSMakeRect(500.0, 500.0, 200.0, 100.0),
            styleMask = NSWindowStyleMaskTitled,
            backing = NSBackingStoreBuffered,
            defer = false,
        )
        other.releasedWhenClosed = false
        try {
            f.window.window.makeKeyAndOrderFront(null)
            turn(0.2)
            val real = f.window.window.keyWindow
            f.heard.clear()
            if (real) {
                other.makeKeyAndOrderFront(null)
                turn(0.2)
            } else {
                // No key window to be had (the process is not the active one): what AppKit
                // calls when it would take it away and give it back.
                println("native view: the window cannot become key here; key changes driven directly")
                f.window.window.becomeKeyWindow()
                f.heard.clear()
                f.window.window.resignKeyWindow()
            }
            assertEquals(listOf(WindowEvent.NativeViewFocusOut(1)), f.heard.filter { it.isFocusEvent() }, "out on deactivate")
            f.heard.clear()
            if (real) {
                f.window.window.makeKeyAndOrderFront(null)
                turn(0.2)
            } else {
                f.window.window.becomeKeyWindow()
            }
            assertEquals(listOf(WindowEvent.NativeViewFocusIn(1)), f.heard.filter { it.isFocusEvent() }, "in on reactivate")
            assertSame<Any?>(view, f.window.window.firstResponder, "the view has the keyboard again")
        } finally {
            other.orderOut(null)
        }
    }

    @Test
    fun hiding_or_detaching_the_focused_view_gives_the_keyboard_back_to_the_scene() = withSlot { f, view ->
        if (!f.window.window.keyWindow) f.window.window.becomeKeyWindow()
        f.views.focus(1)
        f.heard.clear()
        f.views.setVisible(1, false)
        assertEquals(listOf(WindowEvent.NativeViewFocusOut(1)), f.heard.filter { it.isFocusEvent() }, "hidden: focus out")
        assertSame<Any?>(f.window.view, f.window.window.firstResponder, "hidden: the scene")
        assertNull(f.views.focused)
        f.views.setVisible(1, true)
        f.views.focus(1)
        val container = view.superview!!
        f.heard.clear()
        f.views.detach(1)
        assertSame<Any?>(f.window.view, f.window.window.firstResponder, "detached: the scene")
        assertEquals(listOf(WindowEvent.NativeViewFocusOut(1)), f.heard.filter { it.isFocusEvent() }, "detached: focus out")
        assertNull(view.superview, "the view is out of the window")
        assertNull(container.superview, "and so is its container")
        assertNull(f.views.slot(1))
        f.heard.clear()
        f.click(SLOT_X + 50.0, SLOT_Y + 50.0)
        assertTrue(WindowEvent.POINTER_DOWN in f.kinds(), "the scene has the place back")
        assertTrue(f.views.attach(1, view.objcPtr().toLong()), "the view can be attached again")
    }

    @Test
    fun the_pointer_moving_into_the_view_is_an_exit_for_the_scene_and_back_an_enter() = withSlot { f, _ ->
        f.heard.clear()
        val sceneView = f.window.view
        sceneView.mouseMoved(f.mouse(NSEventTypeMouseMoved, SLOT_X - 20.0, SLOT_Y + 50.0))
        sceneView.mouseMoved(f.mouse(NSEventTypeMouseMoved, SLOT_X + 20.0, SLOT_Y + 50.0))
        sceneView.mouseMoved(f.mouse(NSEventTypeMouseMoved, SLOT_X + 40.0, SLOT_Y + 50.0))
        sceneView.mouseMoved(f.mouse(NSEventTypeMouseMoved, SLOT_X - 10.0, SLOT_Y + 50.0))
        assertEquals(
            listOf(WindowEvent.POINTER_MOVE, WindowEvent.POINTER_EXIT, WindowEvent.POINTER_ENTER, WindowEvent.POINTER_MOVE),
            f.kinds().filter { it in POINTER_KINDS },
            "moves over the view are not the scene's; crossing in is an exit and out an enter",
        )
        val exit = f.heard.first { it.kind == WindowEvent.POINTER_EXIT }
        assertEquals((SLOT_X + 20) * f.scale, exit.x.toDouble(), 0.5, "the exit is where the pointer crossed")
    }

    @Test
    fun a_scroll_over_the_view_does_not_reach_the_scene() = withSlot { f, _ ->
        f.heard.clear()
        val scroll = platform.CoreGraphics.CGEventCreateScrollWheelEvent(null, 0u, 1u, -3)
        val location = f.inWindow(SLOT_X + 50.0, SLOT_Y + 50.0)
        val event = NSEvent.eventWithCGEvent(scroll!!)!!
        // A scroll goes to the view under the pointer, found as a click is.
        val content = f.window.window.contentView!!
        val target = content.hitTest(content.superview!!.convertPoint(location, fromView = null))
        assertTrue(target != null && target !== f.window.view, "the view under the pointer is the slot's")
        target!!.scrollWheel(event)
        platform.CoreFoundation.CFRelease(scroll)
        assertFalse(WindowEvent.SCROLL in f.kinds(), "the scene heard no scroll: ${f.heard}")
    }

    @Test
    fun the_scene_does_not_reset_the_cursor_the_view_set() = withSlot { f, _ ->
        val sceneView = f.window.view
        // What a web view does when the pointer is over a link.
        NSCursor.crosshairCursor.set()
        sceneView.mouseMoved(f.mouse(NSEventTypeMouseMoved, SLOT_X + 20.0, SLOT_Y + 50.0))
        sceneView.cursorUpdate(f.mouse(NSEventTypeMouseMoved, SLOT_X + 20.0, SLOT_Y + 50.0))
        sceneView.mouseMoved(f.mouse(NSEventTypeMouseMoved, SLOT_X + 30.0, SLOT_Y + 50.0))
        assertEquals(NSCursor.crosshairCursor, NSCursor.currentCursor, "the view's cursor stays")
        NSCursor.arrowCursor.set()
    }

    @Test
    fun a_clip_with_no_hole_inside_it_is_cut_by_the_container_alone() = withSlot { f, view ->
        val layer = view.superview!!.layer!!
        // Cut to its top half: the container's bounds are the clip, so no mask is needed.
        f.views.setVisibleRegion(1, PixelRect(0, 0, f.px(1000), f.px(SLOT_Y + SLOT_H / 2)), emptyList())
        assertNull(layer.mask, "a clip alone needs no mask")
        assertTrue(layer.masksToBounds)
        view.superview!!.frame.useContents { assertEquals((SLOT_H / 2).toDouble(), size.height, "cut to the clip") }
        // A hole in the part the clip cut away is not inside what shows.
        f.views.setVisibleRegion(
            1,
            PixelRect(0, 0, f.px(1000), f.px(SLOT_Y + SLOT_H / 2)),
            listOf(PixelRoundRect(f.px(SLOT_X), f.px(SLOT_Y + SLOT_H - 20), f.px(40), f.px(20))),
        )
        assertNull(layer.mask, "a hole outside what shows needs no mask either")
        // One inside does.
        f.views.setVisibleRegion(
            1,
            PixelRect(0, 0, f.px(1000), f.px(SLOT_Y + SLOT_H / 2)),
            listOf(PixelRoundRect(f.px(SLOT_X), f.px(SLOT_Y), f.px(40), f.px(20))),
        )
        assertNotNull(layer.mask, "a hole inside what shows is cut by a mask")
        turn(0.3)
        val image = f.image() ?: return@withSlot println("native view: no image of the window to look at")
        assertEquals('S', image.at(SLOT_X + 10, SLOT_Y + 10), "the hole")
        assertEquals('V', image.at(SLOT_X + 60, SLOT_Y + 10), "beside it the view")
        assertEquals('S', image.at(SLOT_X + 60, SLOT_Y + SLOT_H - 10), "past the clip the scene")
    }

    @Test
    fun the_same_frame_and_region_again_change_nothing() = withSlot { f, view ->
        val container = view.superview!!
        val layer = container.layer!!
        val clip = PixelRect(0, 0, f.px(1000), f.px(SLOT_Y + SLOT_H - 30))
        val holes = listOf(PixelRoundRect(f.px(SLOT_X + 20), f.px(SLOT_Y + 20), f.px(40), f.px(40), cornerRadius = f.px(8)))
        f.views.setVisibleRegion(1, clip, holes)
        // The layer itself, not the Kotlin object standing for it, which is made anew per read.
        // Held, so a new layer cannot be given the old one's address.
        val held = assertNotNull(layer.mask)
        val mask = held.objcPtr()
        val frame = container.frame.useContents { listOf(origin.x, origin.y, size.width, size.height) }
        val viewFrame = view.frame.useContents { listOf(origin.x, origin.y, size.width, size.height) }
        // What a caller sends every frame for a view that did not move.
        repeat(3) {
            f.views.setFrame(1, f.px(SLOT_X), f.px(SLOT_Y), f.px(SLOT_W), f.px(SLOT_H))
            f.views.setVisibleRegion(1, clip, holes.toList())
        }
        assertEquals(mask, layer.mask?.objcPtr(), "the mask is the one already made")
        assertEquals(frame, container.frame.useContents { listOf(origin.x, origin.y, size.width, size.height) })
        assertEquals(viewFrame, view.frame.useContents { listOf(origin.x, origin.y, size.width, size.height) })
        // A move that keeps the part shown and the holes where they are in it keeps the mask
        // too, sent as callers send it: the frame, then the region.
        f.views.setFrame(1, f.px(SLOT_X + 10), f.px(SLOT_Y), f.px(SLOT_W), f.px(SLOT_H))
        f.views.setVisibleRegion(1, clip, listOf(PixelRoundRect(f.px(SLOT_X + 30), f.px(SLOT_Y + 20), f.px(40), f.px(40), cornerRadius = f.px(8))))
        assertEquals(mask, layer.mask?.objcPtr(), "the same cut, moved with the view")
        container.frame.useContents { assertEquals((SLOT_X + 10).toDouble(), origin.x, "but the container moved") }
        // A hole that moves inside the view is a new mask, cut where the hole now is.
        f.views.setVisibleRegion(1, clip, listOf(PixelRoundRect(f.px(SLOT_X + 60), f.px(SLOT_Y + 20), f.px(40), f.px(40), cornerRadius = f.px(8))))
        assertTrue(layer.mask != null && layer.mask?.objcPtr() != mask, "a new mask for a hole that moved")
        assertNotNull(held.superlayer ?: held, "the old mask was held until here")
        turn(0.3)
        val image = f.image() ?: return@withSlot println("native view: no image of the window to look at")
        assertEquals('S', image.at(SLOT_X + 80, SLOT_Y + 40), "the scene in the hole")
        assertEquals('V', image.at(SLOT_X + 40, SLOT_Y + 40), "the view where the hole was")
    }

    @Test
    fun the_frame_and_the_region_in_one_call_place_as_the_two_calls_do() = withSlot { f, view ->
        val container = view.superview!!
        val clip = PixelRect(0, 0, f.px(1000), f.px(SLOT_Y + SLOT_H - 30))
        val holes = listOf(PixelRoundRect(f.px(SLOT_X + 40), f.px(SLOT_Y + 20), f.px(40), f.px(40), cornerRadius = f.px(8)))
        fun placed() = container.frame.useContents { listOf(origin.x, origin.y, size.width, size.height) } +
            view.frame.useContents { listOf(origin.x, origin.y, size.width, size.height) }
        f.views.setFrame(1, f.px(SLOT_X + 5), f.px(SLOT_Y + 7), f.px(SLOT_W), f.px(SLOT_H))
        f.views.setVisibleRegion(1, clip, holes)
        val twoCalls = placed()
        f.views.setFrameAndVisibleRegion(1, f.px(SLOT_X), f.px(SLOT_Y), f.px(SLOT_W), f.px(SLOT_H), null, emptyList())
        assertNull(container.layer!!.mask)
        f.views.setFrameAndVisibleRegion(1, f.px(SLOT_X + 5), f.px(SLOT_Y + 7), f.px(SLOT_W), f.px(SLOT_H), clip, holes)
        assertEquals(twoCalls, placed())
        assertNotNull(container.layer!!.mask)
        turn(0.3)
        val image = f.image() ?: return@withSlot println("native view: no image of the window to look at")
        assertEquals('S', image.at(SLOT_X + 65, SLOT_Y + 47), "the hole")
        assertEquals('V', image.at(SLOT_X + 20, SLOT_Y + 47), "beside it the view")
        assertEquals('S', image.at(SLOT_X + 20, SLOT_Y + SLOT_H - 20), "past the clip the scene")
    }

    /**
     * What placing costs: four views, each told its frame and its region every frame, as a
     * caller laying out a scrolling page tells them, and the same again with nothing moving.
     * Printed for the record; what is asserted is only that the views end where they were told.
     */
    @Test
    fun placing_four_views_a_frame_costs_what_changed() = withSlot { f, view ->
        val extra = (2..4).map { id -> SolidView().also { assertTrue(f.views.attach(id, it.objcPtr().toLong())); f.views.setVisible(id, true) } }
        val clip = PixelRect(0, f.px(40), f.px(400), f.px(240))
        val frames = 120
        fun frame(offset: Int) {
            for (id in 1..4) {
                f.views.setFrame(id, f.px(10 + (id - 1) * 90), f.px(20 + offset), f.px(80), f.px(120))
                f.views.setVisibleRegion(id, clip, emptyList())
            }
        }
        val begun = kotlin.time.TimeSource.Monotonic.markNow()
        for (i in 0 until frames) frame(i % 100)
        val moving = begun.elapsedNow().inWholeNanoseconds / 1000.0 / (frames * 8)
        val still = kotlin.time.TimeSource.Monotonic.markNow()
        for (i in 0 until frames) frame(0)
        val idle = still.elapsedNow().inWholeNanoseconds / 1000.0 / (frames * 8)
        val combined = kotlin.time.TimeSource.Monotonic.markNow()
        for (i in 0 until frames) {
            for (id in 1..4) {
                f.views.setFrameAndVisibleRegion(id, f.px(10 + (id - 1) * 90), f.px(20 + i % 100), f.px(80), f.px(120), clip, emptyList())
            }
        }
        val once = combined.elapsedNow().inWholeNanoseconds / 1000.0 / (frames * 4)
        for (id in 1..4) f.views.setFrameAndVisibleRegion(id, f.px(10 + (id - 1) * 90), f.px(20), f.px(80), f.px(120), clip, emptyList())
        fun tenths(micros: Double) = kotlin.math.round(micros * 10) / 10
        println(
            "native view: placing four scrolling clipped views, ${tenths(moving)} µs a call; " +
                "the same views standing still, ${tenths(idle)} µs a call; " +
                "scrolling through setFrameAndVisibleRegion, ${tenths(once)} µs a view",
        )
        // Standing at 20 points with the clip's top at 40, each shows its lower 100 points.
        (extra + view).forEach { it.superview!!.frame.useContents { assertEquals(100.0, size.height) } }
    }

    private fun WindowEvent.isFocusEvent() =
        kind == WindowEvent.NATIVE_VIEW_FOCUS_IN || kind == WindowEvent.NATIVE_VIEW_FOCUS_OUT

    /**
     * The window's height changes in one step, as a zoom or a tiling does. The scene lays out
     * inside that resize and places the view there and then, and AppKit goes over the content
     * view's other subviews after it: the view must still be where it was placed.
     */
    @Test
    fun a_height_changed_in_one_step_leaves_the_view_where_the_scene_placed_it() {
        var placings = 0
        withSlot(
            laidOut = { window ->
                val scale = window.window.backingScaleFactor
                fun px(points: Int) = (points * scale).toInt()
                window.nativeViews.setFrame(1, px(SLOT_X), px(SLOT_Y), px(SLOT_W), px(SLOT_H))
                placings++
            },
        ) { f, view ->
            val content = f.window.window.contentView!!
            fun height() = content.bounds.useContents { size.height }
            val (left, bottom, width, start) = f.window.window.frame.useContents {
                listOf(origin.x, origin.y, size.width, size.height)
            }
            for (step in listOf(-40.0, 20.0, 0.0)) {
                val before = placings
                val was = height()
                f.window.window.setFrame(NSMakeRect(left, bottom - step, width, start + step), display = true)
                assertTrue(height() != was, "$step: the height changed")
                assertTrue(placings > before, "$step: the scene placed the view during the resize")
                fun top() = view.superview!!.frame.useContents { height() - origin.y - size.height }
                assertEquals(SLOT_Y.toDouble(), top(), 0.01, "$step: from the top, at once")
                turn(0.2)
                assertEquals(SLOT_Y.toDouble(), top(), 0.01, "$step: from the top, a while later")
            }
        }
    }

    @Test
    fun a_web_view_is_placed_and_cut_by_a_hole_like_any_view() = withSlot { f, _ ->
        // The webview host's §9 placement probe (extended/window/docs/webview-host.md): a
        // WKWebView from AppleWebViewHost, red, in slot 2 where slot 1 was, with a menu's hole.
        f.views.setVisible(1, false)
        var ready: WebView? = null
        var loaded = false
        val web = AppleWebViewHost().create(
            WebViewConfig(html = "<!doctype html><style>html,body{margin:0;height:100%;background:#ff0000}</style>"),
            object : WebViewListener {
                override fun onReady(view: WebView) {
                    ready = view
                }

                override fun onLoadFinished(url: String, success: Boolean) {
                    loaded = success
                }
            },
        )
        try {
            val begun = kotlin.time.TimeSource.Monotonic.markNow()
            while (ready == null || !loaded) {
                check(begun.elapsedNow().inWholeSeconds < 20) { "the web view did not load" }
                turn(0.05)
            }
            val loadedAfter = begun.elapsedNow().inWholeMilliseconds
            assertTrue(f.views.attach(2, web.handle), "the web view's handle is a view a slot takes")
            f.views.setFrameAndVisibleRegion(
                2, f.px(SLOT_X), f.px(SLOT_Y), f.px(SLOT_W), f.px(SLOT_H),
                clip = null,
                holes = listOf(PixelRoundRect(f.px(SLOT_X + 10), f.px(SLOT_Y + 10), f.px(60), f.px(40))),
            )
            f.views.setVisible(2, true)
            turn(0.5)
            val image = f.image() ?: return@withSlot println("native view: no image of the window to look at")
            assertEquals(
                'V', image.at(SLOT_X + SLOT_W - 10, SLOT_Y + SLOT_H - 10),
                "the page, loaded after $loadedAfter ms, is ${image.colourAt(SLOT_X + SLOT_W - 10, SLOT_Y + SLOT_H - 10)}",
            )
            assertEquals('S', image.at(SLOT_X + 40, SLOT_Y + 30), "the scene through the hole")
            assertEquals('S', image.at(SLOT_X + SLOT_W + 4, SLOT_Y + 20), "the scene beside the view")
        } finally {
            f.views.detach(2)
            web.destroy()
        }
    }

    /**
     * When the page shows after its slot does, and what stands there before (#504). Each page is
     * new. The page puts "drawn" in its title in its second animation frame, and the times of
     * that and of the first picture with the page in it are printed side by side. The pages run
     * past the five seconds at rest after which the window fits its drawable.
     */
    @Test
    fun how_long_a_web_page_takes_to_show_after_its_slot_does() = withSlot { f, _ ->
        f.views.setVisible(1, false)
        val opened = kotlin.time.TimeSource.Monotonic.markNow()
        val late = ArrayList<String>()
        repeat(12) { round ->
            var ready: WebView? = null
            var loaded = false
            var pageTitle = ""
            val web = AppleWebViewHost().create(
                WebViewConfig(html = "<!doctype html><style>html,body{margin:0;height:100%;background:#ff0000}</style>"),
                object : WebViewListener {
                    override fun onReady(view: WebView) {
                        ready = view
                    }

                    override fun onLoadFinished(url: String, success: Boolean) {
                        loaded = success
                    }

                    override fun onTitleChanged(title: String) {
                        pageTitle = title
                    }
                },
            )
            try {
                val begun = kotlin.time.TimeSource.Monotonic.markNow()
                while (ready == null || !loaded) {
                    check(begun.elapsedNow().inWholeSeconds < 20) { "the web view did not load" }
                    turn(0.02)
                }
                val load = begun.elapsedNow().inWholeMilliseconds
                assertTrue(f.views.attach(2, web.handle))
                f.views.setFrameAndVisibleRegion(
                    2, f.px(SLOT_X), f.px(SLOT_Y), f.px(SLOT_W), f.px(SLOT_H), clip = null, holes = emptyList(),
                )
                f.views.setVisible(2, true)
                val shown = kotlin.time.TimeSource.Monotonic.markNow()
                web.evaluateJavaScript(
                    "requestAnimationFrame(function(){requestAnimationFrame(function(){document.title='drawn'})});1",
                ) {}
                val before = LinkedHashMap<String, Long>()
                var red = -1L
                var said = -1L
                while ((red < 0 || said < 0) && shown.elapsedNow().inWholeSeconds < 8) {
                    turn(0.01)
                    if (said < 0 && pageTitle == "drawn") said = shown.elapsedNow().inWholeMilliseconds
                    if (red >= 0) continue
                    val at = shown.elapsedNow().inWholeMilliseconds
                    val image = f.image()
                    if (image == null) {
                        before.getOrPut("no image") { at }
                    } else if (image.at(SLOT_X + SLOT_W - 10, SLOT_Y + SLOT_H - 10) == 'V') {
                        red = at
                    } else {
                        before.getOrPut(image.colourAt(SLOT_X + SLOT_W - 10, SLOT_Y + SLOT_H - 10)) { at }
                    }
                }
                val line = "web page $round, ${opened.elapsedNow().inWholeMilliseconds} ms into the window: " +
                    "loaded after $load ms, in the picture $red ms after its slot showed, " +
                    "said it had drawn at $said ms, before that: $before"
                println("native view: $line")
                if (red < 0) late += line
            } finally {
                f.views.detach(2)
                web.destroy()
            }
        }
        assertTrue(late.isEmpty(), "a page never came into the picture:\n" + late.joinToString("\n"))
    }

    private companion object {
        // The slot, in content points.
        const val SLOT_X = 60
        const val SLOT_Y = 80
        const val SLOT_W = 220
        const val SLOT_H = 160
        val POINTER_KINDS = setOf(
            WindowEvent.POINTER_MOVE, WindowEvent.POINTER_ENTER, WindowEvent.POINTER_EXIT, WindowEvent.POINTER_DOWN,
        )
    }
}
