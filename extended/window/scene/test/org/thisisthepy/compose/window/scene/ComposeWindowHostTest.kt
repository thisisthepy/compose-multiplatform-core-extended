package org.thisisthepy.compose.window.scene

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalCursorBlinkEnabled
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.CompositionLocalProvider
import org.thisisthepy.compose.window.EditMenuId
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.jetbrains.skia.Surface
import org.thisisthepy.compose.window.AccessibleElement
import org.thisisthepy.compose.window.CaptionAction
import org.thisisthepy.compose.window.ContextMenuItem
import org.thisisthepy.compose.window.WindowCaption
import org.thisisthepy.compose.window.WindowEdge
import org.thisisthepy.compose.window.FieldText
import org.thisisthepy.compose.window.FramePresentRecord
import org.thisisthepy.compose.window.SystemTheme
import org.thisisthepy.compose.window.WindowConfig
import org.thisisthepy.compose.window.WindowEvent
import org.thisisthepy.compose.window.WindowListener
import org.thisisthepy.compose.window.WindowMeasurement
import org.thisisthepy.compose.window.WindowPlatform
import org.thisisthepy.compose.window.WindowVisibility

internal class FakePlatform : WindowPlatform {
    override var name = "fake"
    val chosen = ArrayList<Int>()
    var width = 200
    var height = 100
    var opened = false
    var closedCalls = 0
    var askClose = false
    val queued = ArrayList<WindowEvent>()
    var scale = 1f
    var listening = false
    var captionNow = WindowCaption.None
    var doubleClick = 500L
    override val doubleClickMillis: Long get() = doubleClick
    val pushed = ArrayList<List<AccessibleElement>>()
    val captionActions = ArrayList<CaptionAction>()
    var moves = 0
    val resizes = ArrayList<WindowEdge>()
    /** Reader requests to deliver in the next pump: id, action, argument. */
    val readerAsks = ArrayList<Triple<Int, Int, String?>>()
    val readerAnswers = ArrayList<Boolean>()
    val focusChanges = ArrayList<Boolean>()
    private var listener: WindowListener? = null

    override fun open(config: WindowConfig, listener: WindowListener): Boolean {
        width = config.width
        height = config.height
        this.listener = listener
        opened = true
        return true
    }

    override fun pump(timeoutMillis: Long) {
        val now = ArrayList(queued)
        queued.clear()
        for (event in now) listener?.onEvent(event)
        for (id in ArrayList(chosen)) listener?.onContextMenuChosen(id)
        chosen.clear()
        if (askClose) listener?.onCloseRequested()
        for ((id, action, argument) in ArrayList(readerAsks)) {
            readerAnswers += listener?.onAccessibilityAction(id, action, argument) == true
        }
        readerAsks.clear()
        for (focused in ArrayList(focusChanges)) listener?.onFocusChanged(focused)
        focusChanges.clear()
    }

    override fun caption() = captionNow
    override val accessibilityActive: Boolean get() = listening
    override fun setAccessibility(elements: List<AccessibleElement>) {
        pushed += elements
    }
    /** Every update the scene sent: the elements that changed or arrived, and the ids that went away. */
    val deltas = ArrayList<Pair<List<AccessibleElement>, List<Int>>>()
    override fun updateAccessibility(changed: List<AccessibleElement>, removed: List<Int>, all: List<AccessibleElement>) {
        deltas += changed to removed
        super.updateAccessibility(changed, removed, all)
    }
    override fun startMove(): Boolean {
        moves++
        return true
    }
    override fun startResize(edge: WindowEdge): Boolean {
        resizes += edge
        return true
    }
    override fun performCaptionAction(action: CaptionAction) {
        captionActions += action
    }

    override fun measure() = WindowMeasurement(width, height, scale)
    override fun requestFrame() {}
    override fun present(drawnWidth: Int, drawnHeight: Int) =
        FramePresentRecord(drawnWidth, drawnHeight, width, height)

    override fun systemTheme() = SystemTheme.Light
    override fun setTitle(title: String) {}
    override fun setMinimumSize(width: Int, height: Int) {}
    override fun setVisibility(visibility: WindowVisibility) {}
    override fun readClipboardText(): String? = null
    override fun writeClipboardText(text: String) {}
    override fun setImeSpot(x: Int, y: Int) {}
    /** How many times the scene asked the input method to let go of its composition. */
    var endedCompositions = 0
    override fun endComposition() {
        endedCompositions++
    }
    /** Every [WindowPlatform.setFieldText] the scene made, in order. */
    val fieldTexts = ArrayList<FieldText?>()
    override fun setFieldText(field: FieldText?) {
        fieldTexts += field
    }
    /** Every [WindowPlatform.setMaskedTextInput] the scene made, in order. */
    val maskedInput = ArrayList<Boolean>()
    override fun setMaskedTextInput(masked: Boolean) {
        maskedInput += masked
    }
    /** Whether this platform's menus are the system's ([WindowPlatform.systemContextMenu]). */
    var systemMenu = false
    override val systemContextMenu: Boolean get() = systemMenu
    /** Every menu the scene asked the platform to put up. Answer one through [chosen]. */
    val menusShown = ArrayList<List<ContextMenuItem>>()
    override fun showContextMenu(items: List<ContextMenuItem>) {
        menusShown += items
    }
    override fun close() {
        closedCalls++
    }
}

internal class FakeSurface : WindowSurface {
    var painter: (() -> Boolean)? = null
    var begun = 0
    var closed = false

    override fun begin(width: Int, height: Int): FrameTarget {
        begun++
        val surface = Surface.makeRasterN32Premul(width, height)
        return object : FrameTarget {
            override val surface = surface
            override fun close() = surface.close()
        }
    }

    override fun setResizePainter(paint: (() -> Boolean)?) {
        painter = paint
    }

    override fun close() {
        closed = true
    }
}

class ComposeWindowHostTest {

    private fun host(platform: FakePlatform, surface: FakeSurface, content: @androidx.compose.runtime.Composable () -> Unit) =
        ComposeWindowHost(platform, WindowConfig("test", 200, 100), { surface }, content = content)

    @Test
    fun resize_every_presented_frame_is_drawn_at_the_current_window_size() {
        val platform = FakePlatform()
        val surface = FakeSurface()
        val host = host(platform, surface) { Box(Modifier.fillMaxSize().background(Color.Red)) }
        assertTrue(host.open())
        host.turn(0)
        // A drag: the window changes size, and the frame is drawn from inside the resize
        // handling as well as from the loop.
        for (step in 1..30) {
            platform.width = 200 + step * 7
            platform.height = 100 + step * 3
            platform.queued.add(WindowEvent(WindowEvent.RESIZE, platform.width.toFloat(), platform.height.toFloat(), 0, 0, 0, 0, ""))
            assertTrue(surface.painter!!.invoke())
            if (step % 2 == 0) host.turn(0)
        }
        assertTrue(host.presentLog.frames >= 31, "frames: ${host.presentLog.frames}")
        assertEquals(0, host.presentLog.mismatched)
        val last = host.presentLog.lastFrame!!
        assertEquals(platform.width, last.drawnWidth)
        assertEquals(platform.height, last.drawnHeight)
        host.close()
        assertTrue(surface.closed)
        assertEquals(null, surface.painter)
    }

    @Test
    fun a_refused_window_opens_nothing() {
        val platform = object : WindowPlatform by FakePlatform() {
            override fun open(config: WindowConfig, listener: WindowListener) = false
        }
        val host = ComposeWindowHost(platform, WindowConfig("x", 10, 10), { error("no surface for a refused window") }) {}
        assertTrue(!host.open())
    }

    @Test
    fun a_close_request_ends_the_loop_and_releases_the_window() {
        val platform = FakePlatform()
        val surface = FakeSurface()
        val host = host(platform, surface) { Box(Modifier.fillMaxSize()) }
        assertTrue(host.open())
        host.turn(0)
        platform.askClose = true
        host.run(0)
        assertTrue(host.closed)
        assertEquals(1, platform.closedCalls)
        assertTrue(surface.closed)
    }

    @Test
    fun text_from_the_input_method_reaches_the_focused_field() {
        val platform = FakePlatform()
        val surface = FakeSurface()
        var typed by mutableStateOf("")
        val host = host(platform, surface) {
            CompositionLocalProvider(LocalCursorBlinkEnabled provides false) {
                BasicTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    modifier = Modifier.size(180.dp, 40.dp),
                )
            }
        }
        assertTrue(host.open())
        host.turn(0)
        platform.queued.add(WindowEvent(WindowEvent.POINTER_DOWN, 10f, 10f, WindowEvent.PRIMARY_HELD, 0, 0, 0, ""))
        platform.queued.add(WindowEvent(WindowEvent.POINTER_UP, 10f, 10f, 0, 0, 0, 0, ""))
        repeat(6) { host.turn(0) }
        platform.queued.add(WindowEvent(WindowEvent.TEXT_COMMIT, 0f, 0f, 0, 0, 0, 0, "가"))
        repeat(6) { host.turn(0) }
        assertEquals("가", typed)
        host.close()
    }

    @Test
    fun fr33_6_every_edit_entry_stands_for_its_own_key_with_the_platforms_shortcut_modifier() {
        val keys = mapOf(
            EditMenuId.CUT to Key.X,
            EditMenuId.COPY to Key.C,
            EditMenuId.PASTE to Key.V,
            EditMenuId.SELECT_ALL to Key.A,
        )
        for ((id, key) in keys) {
            for (command in listOf(true, false)) {
                val sent = editChord(id, command)!!
                assertEquals(listOf(KeyEventType.KeyDown, KeyEventType.KeyUp), sent.map { it.type })
                assertTrue(sent.all { it.key == key && it.isMetaPressed == command && it.isCtrlPressed != command })
            }
        }
        assertEquals(null, editChord(-1, true), "a dismissed menu presses nothing")
        assertEquals(null, editChord(99, true), "a number nobody sent presses nothing")
        assertTrue(usesCommandKey("appkit-graalvm") && usesCommandKey("macos-native"))
        assertTrue(!usesCommandKey("graalvm-linux-x11"))
    }

    @Test
    fun fr33_6_a_chosen_menu_entry_reaches_the_focused_field_as_the_shortcut() {
        val platform = FakePlatform().also { it.name = "appkit-graalvm" }
        val surface = FakeSurface()
        val heard = ArrayList<KeyEvent>()
        val host = host(platform, surface) {
            Box(Modifier.size(180.dp, 40.dp).onPreviewKeyEvent { heard += it; true }) {
                BasicTextField(value = "x", onValueChange = {}, modifier = Modifier.size(180.dp, 40.dp))
            }
        }
        assertTrue(host.open())
        host.turn(0)
        platform.queued.add(WindowEvent(WindowEvent.POINTER_DOWN, 10f, 10f, WindowEvent.PRIMARY_HELD, 0, 0, 0, ""))
        platform.queued.add(WindowEvent(WindowEvent.POINTER_UP, 10f, 10f, 0, 0, 0, 0, ""))
        repeat(6) { host.turn(0) }
        heard.clear()
        platform.chosen.add(EditMenuId.COPY)
        repeat(3) { host.turn(0) }
        assertEquals(listOf(KeyEventType.KeyDown, KeyEventType.KeyUp), heard.map { it.type })
        assertTrue(heard.all { it.key == Key.C && it.isMetaPressed })
        host.close()
    }

    @Test
    fun idle_turns_after_text_commit_do_not_redraw_when_nothing_changed() {
        val platform = FakePlatform()
        val surface = FakeSurface()
        var typed by mutableStateOf("")
        val host = host(platform, surface) {
            CompositionLocalProvider(LocalCursorBlinkEnabled provides false) {
                BasicTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    modifier = Modifier.size(180.dp, 40.dp),
                )
            }
        }
        assertTrue(host.open())
        host.turn(0)
        platform.queued.add(WindowEvent(WindowEvent.POINTER_DOWN, 10f, 10f, WindowEvent.PRIMARY_HELD, 0, 0, 0, ""))
        platform.queued.add(WindowEvent(WindowEvent.POINTER_UP, 10f, 10f, 0, 0, 0, 0, ""))
        repeat(4) { host.turn(0) }
        platform.queued.add(WindowEvent(WindowEvent.TEXT_COMMIT, 0f, 0f, 0, 0, 0, 0, "hello"))
        repeat(4) { host.turn(0) }
        assertEquals("hello", typed)
        val settledFrames = host.presentLog.frames
        repeat(60) { host.turn(0) }
        assertEquals(settledFrames, host.presentLog.frames, "idle turns must not redraw")
        host.close()
    }

    @Test
    fun events_heard_outside_a_turn_reach_the_scene_once() {
        val platform = FakePlatform()
        val surface = FakeSurface()
        var clicks = 0
        val host = host(platform, surface) { Box(Modifier.size(100.dp).clickable { clicks++ }) }
        assertTrue(host.open())
        host.turn(0)
        // What a window driven by NSApplication.run does: the event arrives from the run
        // loop, not from a turn, and the window hands it over itself.
        platform.queued.add(WindowEvent(WindowEvent.POINTER_DOWN, 10f, 10f, WindowEvent.PRIMARY_HELD, 0, 0, 0, ""))
        platform.queued.add(WindowEvent(WindowEvent.POINTER_UP, 10f, 10f, 0, 0, 0, 0, ""))
        platform.pump(0)
        assertTrue(host.deliverHeard())
        assertEquals(1, clicks)
        // Nothing is left for a turn or a second delivery to hand over again.
        assertTrue(!host.deliverHeard())
        repeat(4) { host.turn(0) }
        assertEquals(1, clicks)
        host.close()
    }

    @Test
    fun a_delivery_asked_for_inside_a_turn_leaves_the_events_to_the_turn() {
        val platform = FakePlatform()
        val surface = FakeSurface()
        var clicks = 0
        lateinit var host: ComposeWindowHost
        val delivered = ArrayList<Boolean>()
        val inner = object : WindowPlatform by platform {
            override fun open(config: WindowConfig, listener: WindowListener): Boolean =
                platform.open(config, object : WindowListener by listener {
                    override fun onEvent(event: WindowEvent) {
                        listener.onEvent(event)
                        // The window's event handler, reached from the turn's own pump.
                        delivered += host.deliverHeard()
                    }
                })
        }
        host = ComposeWindowHost(inner, WindowConfig("test", 200, 100), { surface }) {
            Box(Modifier.size(100.dp).clickable { clicks++ })
        }
        assertTrue(host.open())
        host.turn(0)
        platform.queued.add(WindowEvent(WindowEvent.POINTER_DOWN, 10f, 10f, WindowEvent.PRIMARY_HELD, 0, 0, 0, ""))
        platform.queued.add(WindowEvent(WindowEvent.POINTER_UP, 10f, 10f, 0, 0, 0, 0, ""))
        repeat(4) { host.turn(0) }
        assertEquals(listOf(false, false), delivered)
        assertEquals(1, clicks)
        host.close()
    }

    @Test
    fun window_focus_changes_reach_window_info() {
        val platform = FakePlatform()
        val surface = FakeSurface()
        var focused: Boolean? = null
        val host = host(platform, surface) {
            focused = LocalWindowInfo.current.isWindowFocused
            Box(Modifier.fillMaxSize())
        }
        assertTrue(host.open())
        host.turn(0)
        assertEquals(true, focused)

        platform.focusChanges.add(false)
        repeat(3) { host.turn(0) }
        assertEquals(false, focused)

        platform.focusChanges.add(true)
        repeat(3) { host.turn(0) }
        assertEquals(true, focused)
        host.close()
    }

    /** What the content read of the window's size when it was last composed, and where a popup was asked to go. */
    private class SizeSeen {
        var composed: IntSize? = null
        var placedIn: IntSize? = null
        val content: @Composable () -> Unit = {
            composed = LocalWindowInfo.current.containerSize
            Box(Modifier.fillMaxSize()) {
                Popup(popupPositionProvider = object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize,
                    ): IntOffset {
                        placedIn = windowSize
                        return IntOffset(windowSize.width - popupContentSize.width, 0)
                    }
                }) { Box(Modifier.size(10.dp)) }
            }
        }
    }

    @Test
    fun a_resize_reaches_window_info_and_an_open_popup_in_the_same_frame() {
        val platform = FakePlatform()
        val surface = FakeSurface()
        val seen = SizeSeen()
        val host = host(platform, surface) { seen.content() }
        assertTrue(host.open())
        repeat(3) { host.turn(0) }
        assertEquals(IntSize(200, 100), seen.composed)
        assertEquals(IntSize(200, 100), seen.placedIn)

        // Drawn from inside the window's own resize handling, which takes no turn.
        platform.width = 320
        platform.height = 240
        assertTrue(surface.painter!!.invoke())
        assertEquals(IntSize(320, 240), seen.composed, "the content was not composed for the new size")
        assertEquals(IntSize(320, 240), seen.placedIn, "the popup was placed in the window's old size")

        // And from a turn, smaller again.
        platform.width = 150
        platform.height = 90
        platform.queued.add(WindowEvent(WindowEvent.RESIZE, 150f, 90f, 0, 0, 0, 0, ""))
        repeat(2) { host.turn(0) }
        assertEquals(IntSize(150, 90), seen.composed)
        assertEquals(IntSize(150, 90), seen.placedIn)
        host.close()
    }

    @Test
    fun a_frame_drawn_to_a_canvas_of_another_size_reaches_window_info() {
        val platform = FakePlatform()
        val seen = SizeSeen()
        val host = host(platform, FakeSurface()) { seen.content() }
        assertTrue(host.open())
        repeat(3) { host.turn(0) }
        val picture = Surface.makeRasterN32Premul(260, 130)
        host.renderTo(picture.canvas, 260, 130)
        assertEquals(IntSize(260, 130), seen.composed)
        assertEquals(IntSize(260, 130), seen.placedIn)
        picture.close()
        host.close()
    }
}
