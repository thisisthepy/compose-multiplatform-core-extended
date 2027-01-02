@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package org.thisisthepy.compose.window.scene

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.platform.FrameRecomposer
import androidx.compose.ui.platform.LocalCursorBlinkEnabled
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.SceneFramePhase
import androidx.compose.ui.scene.SceneFramePhases
import androidx.compose.ui.scene.hasInvalidations
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import org.jetbrains.skia.Surface
import org.thisisthepy.compose.window.FrameClock
import org.thisisthepy.compose.window.FrameRequestCoalescer
import org.thisisthepy.compose.window.FramePresentLog
import org.thisisthepy.compose.window.ImeSession
import org.thisisthepy.compose.window.AccessibleElement
import org.thisisthepy.compose.window.CaretRect
import org.thisisthepy.compose.window.EventClock
import org.thisisthepy.compose.window.SystemTheme
import org.thisisthepy.compose.window.WindowCaption
import org.thisisthepy.compose.window.WindowConfig
import org.thisisthepy.compose.window.WindowEvent
import org.thisisthepy.compose.window.WindowEventLog
import org.thisisthepy.compose.window.WindowFrames
import org.thisisthepy.compose.window.WindowListener
import org.thisisthepy.compose.window.WindowPlatform
import org.thisisthepy.compose.window.candidateSpot

/**
 * Implemented by a [WindowPlatform] that provides composition locals of its own to the
 * content, such as the system's clipboard, rather than leaving them to Compose's default.
 */
interface PlatformCompositionLocals {
    @Composable
    fun Provide(content: @Composable () -> Unit)
}

/** The system appearance the window reported, for content that follows it. */
val LocalSystemTheme = staticCompositionLocalOf { SystemTheme.Light }

/**
 * One frame's pixels, taken from the window and given back by [close].
 *
 * Whatever [begin][WindowSurface.begin] allocated (a render target, a drawable) is released
 * in [close], which the host calls after the frame is flushed and before it is presented.
 */
interface FrameTarget : AutoCloseable {
    /** The surface the scene paints into, exactly the size [WindowSurface.begin] was asked for. */
    val surface: Surface
}

/**
 * Where a window's frames are drawn: Metal on macOS, GL on Linux.
 *
 * Implemented beside the platform layer that owns the native handles, because the handles
 * (the Metal device and queue, the GL context) do not cross [WindowPlatform]. The host never
 * names a graphics API.
 */
interface WindowSurface : AutoCloseable {
    /**
     * Takes the next frame, [width] by [height] pixels, or null where the system has none to
     * give. Null is not a failure: it means frames are made faster than the screen takes
     * them, and the host skips one.
     */
    fun begin(width: Int, height: Int): FrameTarget?

    /**
     * Registers what draws a frame from inside the window's own resize handling, or removes
     * it when null. The display server has already moved the edge when a resize arrives, so
     * a frame drawn a turn of the loop later leaves a strip claimed and empty. The painter
     * answers whether it drew a frame.
     */
    fun setResizePainter(paint: (() -> Boolean)?)
}

/**
 * A Compose scene hosted in a window opened through [WindowPlatform].
 *
 * Everything the host decides is here and everything the operating system does is behind
 * [platform] and the surface: it pumps the platform, runs the scene's own work on the
 * thread that draws, routes what the window heard to the scene, draws a frame when
 * something changed and presents it through [WindowPlatform.present]. Each presented frame
 * is drawn at the size the window has at that moment and recorded into [presentLog], whose
 * mismatched count must stay zero through a resize.
 *
 * One thread owns it: the one that calls [turn]. [requestFrame] is the only call another
 * thread may make.
 */
class ComposeWindowHost(
    private val platform: WindowPlatform,
    private val config: WindowConfig,
    private val surfaceFor: (WindowPlatform) -> WindowSurface?,
    /**
     * Whether the host steps the content clear of the window's caption. False for content that
     * lays itself out against [LocalWindowCaption], such as a top bar on the buttons' line.
     */
    private val padContentForCaption: Boolean = true,
    private val content: @Composable () -> Unit,
) {
    /** Every presented frame, for the resize check. */
    val presentLog = FramePresentLog()

    /** True once the window manager asked for the window to close and it was allowed to. */
    var closed: Boolean = false
        private set

    private val requests = FrameRequestCoalescer()
    private val log = WindowEventLog()
    private val textInput = SceneTextInput().also { input ->
        // A masked field's focus, for the window's secure input (#416).
        input.onMaskedChanged = { masked -> platform.setMaskedTextInput(masked) }
        input.onFieldText = { field -> platform.setFieldText(field) }
    }
    private val work = FrameDispatcher()
    // The platform's account of when each frame reaches the screen, so an animation moves at
    // the speed of the wall clock whatever the display's refresh rate and however late a frame.
    private val clock = FrameClock(platform::frameTimeNanos)
    // When each pointer event happened, by the platform's account, on one clock: a press read
    // after a slow frame is still dated when it was made, so two presses of a double click
    // stay as far apart as they were.
    internal var eventClock = EventClock()
    private val heard = ArrayList<WindowEvent>()
    private val ime = ImeSession { event -> log.heard(event) }
    private var scene: ComposeScene? = null
    // The scene's recomposer and frame clock (v1.13.0-rc01 moved them out of the scene), on the
    // window's own work: a frame advances it before the scene lays out and draws.
    private var recomposer: FrameRecomposer? = null
    // Where the pointer last was, which is where a scroll goes.
    private val pointer = ScenePointer()
    // The modifier keys held, for LocalWindowInfo (fork #337).
    private val modifiers = SceneModifiers()
    private var surface: WindowSurface? = null
    private var frames: WindowFrames? = null
    private var theme by mutableStateOf(SystemTheme.Light)
    private var caption by mutableStateOf(WindowCaption.None)
    private var windowFocused by mutableStateOf(true)
    private var density = 1f
    private val semantics = SceneSemantics()
    private val back = SceneBackInput()
    private val fieldMenu = FieldMenuOpener()
    // The menu Compose asked the platform to put up, where its menus are the system's.
    private val systemMenus = SystemMenus()
    // Described only while a reader is listening: it costs about a third of a frame.
    private var readerWasListening = false
    // State, as upstream's own windows have it: a popup places itself by LocalWindowInfo's
    // container size, and hears of a resize only from a read that composition follows.
    private var size by mutableStateOf(IntSize.Zero)
    /** The operating system's text size, handed to Compose as `Density.fontScale`. */
    private var textScale = 1f
    private var painted = false
    // Whether events the window heard are being handed to the scene right now.
    private var receiving = false

    private val listener = object : WindowListener {
        override fun onDisplayTick() {
            drawFrame()
        }

        override fun onEvent(event: WindowEvent) {
            when (event.kind) {
                WindowEvent.PREEDIT_START -> ime.preeditStart()
                WindowEvent.PREEDIT_DRAW -> ime.preeditDraw(event.keyCode, event.codePoint, event.text, event.x.toInt())
                WindowEvent.PREEDIT_DONE -> ime.preeditDone()
                WindowEvent.TEXT_COMMIT -> ime.commit(event.text, event.replacement)
                WindowEvent.TEXT_SCALE_CHANGED -> textScale = event.textScale
                // A secondary press goes to the scene like any other: a text field or a
                // selection answers it with Compose's own menu (see SceneTextMenu.kt).
                else -> log.heard(event)
            }
        }

        override fun onContextMenuChosen(id: Int) {
            // The answer to a menu of Compose's that the platform put up for it.
            if (systemMenus.answer(id)) {
                requestFrame()
                return
            }
            val chord = editChord(id, usesCommandKey(platform.name)) ?: return
            for (press in chord) scene?.sendKeyEvent(press)
        }

        override fun onTextScaleChanged(scale: Float) {
            textScale = scale
        }

        override fun onThemeChanged(theme: SystemTheme) {
            this@ComposeWindowHost.theme = theme
        }

        override fun onCloseRequested(): Boolean {
            closed = true
            return true
        }

        override fun onFocusChanged(focused: Boolean) {
            if (windowFocused == focused) return
            windowFocused = focused
            if (!focused) modifiers.clear()
            requestFrame()
        }

        override fun onAccessibilityAction(id: Int, action: Int, argument: String?): Boolean {
            val done = semantics.perform(id, action, argument)
            requestFrame()
            return done
        }
    }

    /** Asks for a frame. Safe from any thread; requests made before the next turn coalesce. */
    fun requestFrame() = requests.request()

    /** Opens the window and the scene. False where the operating system refused. */
    fun open(): Boolean {
        if (!platform.open(config, listener)) return false
        val drawable = surfaceFor(platform)
        if (drawable == null) {
            platform.close()
            return false
        }
        surface = drawable
        theme = platform.systemTheme()
        textScale = platform.textScale()
        caption = platform.caption()
        val measured = platform.measure()
        density = measured.scale
        size = IntSize(measured.width, measured.height)
        WindowSteps.finished(WindowStep.PlatformOpened)
        // Before the scene: its constructor starts Compose's global snapshot observer on the
        // main dispatcher, which Compose asks for once.
        useAsComposeMainDispatcher(sceneMainWork)
        // Since v1.13.0-rc01 graphics and text reach Skia through a registry that upstream's own
        // containers fill; a window that makes its scene itself fills it too.
        registerSkikoComposeImplementation()
        val frameRecomposer = FrameRecomposer(work)
        recomposer = frameRecomposer
        val created = CanvasLayersComposeScene(
            frameRecomposer = frameRecomposer,
            density = Density(measured.scale, textScale),
            size = size,
            platformContext = ScenePlatformContext(
                size = { size },
                textInput = textInput,
                semanticsOwnerListener = semantics,
                doubleClickMillis = platform.doubleClickMillis,
                back = back,
                focused = { windowFocused },
                keyboardModifiers = { modifiers.value },
            ),
        )
        WindowSteps.finished(WindowStep.SceneMade)
        val cursorBlink = !isIdleSoakEnabled()
        created.setContent {
            CompositionLocalProvider(
                LocalCursorBlinkEnabled provides cursorBlink,
                LocalSystemTheme provides theme,
                LocalWindowCaption provides caption,
            ) {
                val body: @Composable () -> Unit = {
                    val frame: @Composable () -> Unit = {
                        fieldMenu.Provide {
                            WindowFrame(platform, caption, theme, config.resizable, padContentForCaption) { content() }
                        }
                    }
                    // A platform whose menus are the system's puts up Compose's menu itself, so
                    // a right click shows one menu and not the system's beside a drawn one.
                    if (platform.systemContextMenu) ProvideSystemContextMenu(systemMenus, frame) else frame()
                }
                val locals = platform as? PlatformCompositionLocals
                if (locals != null) locals.Provide(body) else body()
            }
        }
        WindowSteps.finished(WindowStep.ContentSet)
        scene = created
        frames = WindowFrames({ platform.measure() }) { width, height, scale -> paint(width, height, scale) }
        // Before the first frame and the first event is read: the events that mapped the
        // window are already waiting and one of them is its first real size.
        drawable.setResizePainter { frames?.draw() == true && drewLast }
        requests.markServed()
        return true
    }

    private var drewLast = false

    /**
     * One turn of the loop: the window's own turn first, then the scene's pending work, then
     * what the window heard, then a frame if there is anything to draw.
     */
    fun turn(timeoutMillis: Long) {
        if (turning) return
        turning = true
        try {
            turnOnce(timeoutMillis)
        } finally {
            turning = false
        }
    }

    private var turning = false
    private var delivering = false
    private val outside = ArrayList<WindowEvent>()

    /**
     * Hands the scene what the window heard since the last time, outside a [turn].
     *
     * For an embedding whose own run loop drives the application (`NSApplication.run`)
     * and so never calls [turn]: the window calls this from its event handlers and its
     * draw path, and the events reach the scene without a timer pumping the host.
     *
     * Does nothing inside a [turn], which drains the same log itself, and nothing when
     * reached from inside a delivery (a listener that makes the window hear something):
     * what that heard stays in the log and the running delivery takes it on its next
     * pass. Every event is handed over exactly once. True when anything was delivered.
     */
    fun deliverHeard(): Boolean = deliverHeard(settleBetween = true)

    private fun deliverHeard(settleBetween: Boolean): Boolean {
        if (turning || delivering) return false
        val current = scene ?: return false
        delivering = true
        var any = false
        try {
            while (true) {
                outside.clear()
                log.drain(outside)
                if (outside.isEmpty()) break
                any = true
                receiveAll(current, outside, settleBetween)
                work.runPending()
                sceneMainWork.runPending()
            }
        } finally {
            outside.clear()
            delivering = false
        }
        if (any) requestFrame()
        return any
    }

    /**
     * Hands [events] to the scene in order. [settleBetween] lets it draw a frame between two
     * field changes (see the loop); false on the draw path, where a frame is already being drawn,
     * so the second change only runs the pending work there and the next frame composes it.
     */
    private fun receiveAll(current: ComposeScene, events: List<WindowEvent>, settleBetween: Boolean) {
        val outer = receiving
        receiving = true
        try {
            receiveEach(current, events, settleBetween)
        } finally {
            receiving = outer
        }
    }

    private fun receiveEach(current: ComposeScene, events: List<WindowEvent>, settleBetween: Boolean) {
        var unsettled = Edit.NONE
        for (event in events) {
            val edit = editOf(event.kind)
            // Two things that change a field, read in one turn. A field given its value by
            // the application has the new one only after it is composed again, so the second
            // would be worked out from the value before the first: a commit after an arrow
            // key goes in at the old caret, and of two arrow keys one is lost. A frame
            // between them is what composes it.
            if (needsSettling(unsettled, edit)) {
                if (settleBetween) settle() else runPendingWork()
                unsettled = Edit.NONE
            }
            // The Menu key, or Shift and F10, over a focused field: the field is asked for its
            // menu as a right click on its caret asks for it, and the key goes no further.
            if (opensTextMenu(event)) {
                val at = textMenuPoint(textInput.caret(), textInput.selection())
                if (at != null) {
                    if (!fieldMenu.open(at)) {
                        val time = eventClock.timeOf(event.timeMillis)
                        for (press in secondaryClickAt(at, event.timeMillis)) current.receive(press, pointer, timeMillis = time)
                    }
                    unsettled = Edit.POINTER
                    continue
                }
            }
            // A key that moves the caret while a syllable is still marked: the field keeps
            // the syllable where it is and the input method is told to let go of its copy,
            // before the key is read. An input method that finishes the composition itself
            // when it sees such a key has already said so, and nothing is composing here.
            if (event.kind == WindowEvent.KEY_DOWN && movesCaret(composeKey(event.keyCode)) &&
                textInput.finishComposition()
            ) {
                ime.discard()
                platform.endComposition()
                if (settleBetween) settle() else runPendingWork()
            }
            modifiers.heard(event)
            current.receive(event, pointer, timeMillis = eventClock.timeOf(event.timeMillis), unused = ::keyLeftAlone)
            when (event.kind) {
                WindowEvent.TEXT_COMMIT -> textInput.commit(event.text, event.replacement)
                WindowEvent.TEXT_COMPOSE -> textInput.compose(event.text, event.replacement)
            }
            // Only what left the scene with something to compose has to be waited for. A
            // letter key changes nothing, the text it typed arrives beside it, and a frame
            // between the two would be a frame for every letter typed.
            val changed = edit != Edit.NONE && run {
                runPendingWork()
                current.needsFrame()
            }
            if (changed) unsettled = edit
        }
    }

    private fun turnOnce(timeoutMillis: Long) {
        val current = scene ?: return
        // The one place the operating system is read. A frame drawn inside a resize must not
        // read it again, or the rest of the drag is taken out of the queue unhandled.
        log.read { platform.pump(timeoutMillis) }
        if (closed) return
        // Drain in bounded passes so a coroutine resumed through FlushCoroutineDispatcher
        // drains both the outer launcher and its inner continuation in this turn rather
        // than leaving hasImmediateTasks() true at current.needsFrame().
        repeat(4) {
            work.runPending()
            sceneMainWork.runPending()
        }
        heard.clear()
        log.drain(heard)
        receiveAll(current, heard, settleBetween = true)
        // The caption as it is now: a change of style, scale or full screen reaches the content
        // in this frame, as a state change the scene sees as an invalidation.
        val measuredCaption = platform.caption()
        if (measuredCaption != caption) caption = measuredCaption
        val asked = requests.take()
        val wanted = !painted || heard.isNotEmpty() || asked || current.needsFrame()
        if (platform.drawsOnDisplayClock) {
            // The display's clock draws (docs/frame-clock.md): the turn only asks it, and any
            // number of asks before its next tick are one frame.
            if (wanted) platform.requestFrame()
            placeInputMethod()
            return
        }
        if (wanted) frames?.draw()
        afterFrame()
    }

    /**
     * Draws one frame, for a platform whose display clock draws ([WindowPlatform.drawsOnDisplayClock])
     * and calls this on its tick. True when a frame was drawn.
     */
    fun drawFrame(): Boolean {
        val current = scene ?: return false
        if (closed) return false
        val drew = frames?.draw() == true && drewLast
        afterFrame()
        // A scene that is still animating asks for the next tick now: waiting for the
        // embedder's next turn would leave a tick that comes first with nothing to draw.
        if (current.needsFrame()) platform.requestFrame()
        return drew
    }

    // What follows a frame: the input method placed at the caret it drew, readers told what it
    // shows, and the menu it is for put up.
    private fun afterFrame() {
        placeInputMethod()
        // Not while events are still being handed over, or some are waiting: the window has
        // already counted in the text they carry, and this frame does not show it.
        if (!receiving && log.isEmpty) textInput.tellFieldText()
        describeForReaders()
        showSystemMenu()
    }

    /**
     * Puts up the menu Compose asked for, after the frame that shows what it is for. Its loop
     * runs until it closes, which is why it is not put up from inside Compose's own work.
     */
    private fun showSystemMenu() {
        val request = systemMenus.take() ?: return
        platform.showContextMenu(request.items)
    }

    /**
     * Lets the scene take in what it was just given: its pending work, then a frame, which
     * is what composes the content again, then the work that frame started.
     */
    private fun settle() {
        runPendingWork()
        frames?.draw()
        runPendingWork()
    }

    /** Runs [turn] until the window closes, then releases everything. */
    fun run(turnMillis: Long = FRAME_MILLIS) {
        try {
            while (!closed) turn(turnMillis)
        } finally {
            close()
        }
    }

    /** Layout or drawing the scene owes, or work its recomposer has not done. */
    private fun ComposeScene.needsFrame(): Boolean =
        hasInvalidations() || recomposer?.hasPendingWork() == true

    /** One frame, as upstream's renderers draw one: the recomposer's, then layout, then drawing. */
    private fun ComposeScene.frame(canvas: Canvas, nanos: Long) {
        recomposer?.performFrame(nanos)
        measureAndLayout()
        draw(canvas)
    }

    /** Releases the scene, the surface and the window. Safe to call twice. */
    fun close() {
        // The painter first. A resize arriving between the two would otherwise ask a scene
        // that has gone to draw into a surface that has gone with it.
        surface?.setResizePainter(null)
        scene?.close()
        // While the platform can still be told: its input method may outlive this window.
        if (textInput.isComposing) platform.endComposition()
        textInput.end()
        recomposer?.close()
        recomposer = null
        surface?.close()
        platform.close()
        scene = null
        surface = null
        frames = null
        closed = true
    }

    private fun paint(width: Int, height: Int, scale: Float) {
        drewLast = false
        val current = scene ?: return
        val target = surface?.begin(width, height) ?: return
        // Told to the scene here, in the frame about to be drawn at that size, because a
        // drawable that fits and a scene that does not is a window drawing its old size
        // into a corner of its new one.
        val fitted = IntSize(width, height)
        if (current.size != fitted) current.size = fitted
        if (current.density.density != scale || current.density.fontScale != textScale) {
            current.density = Density(scale, textScale)
        }
        size = fitted
        density = scale
        try {
            current.frame(target.surface.canvas.asComposeCanvas(), clock.frameNanos())
            WindowSteps.finished(WindowStep.SceneDrawn)
            // Submitted, not only recorded: a buffer presented before the work behind it
            // runs is a buffer with nothing in it.
            SceneFramePhases.run(SceneFramePhase.Draw) {
                // In two calls so each can be timed: making the commands, then the GPU running them.
                target.surface.flush()
                WindowSteps.finished(WindowStep.Flushed)
                target.surface.flushAndSubmit(true)
                WindowSteps.finished(WindowStep.GpuFinished)
            }
        } finally {
            target.close()
        }
        presentLog.record(SceneFramePhases.run(SceneFramePhase.Present) { platform.present(width, height) })
        WindowSteps.finished(WindowStep.Presented)
        painted = true
        drewLast = true
    }

    /**
     * Renders directly to [canvas] at the given pixel dimensions, using the host's clock and
     * scene. A [scale] other than the scene's density (the window moved to a screen of another
     * density) lays the content out again at that one; null keeps the density.
     */
    fun renderTo(canvas: org.jetbrains.skia.Canvas, widthInPixels: Int, heightInPixels: Int, scale: Float? = null) {
        val current = scene ?: return
        // A window drawn by its own run loop reaches here without a turn: what it heard
        // is handed over first, so the frame shows it.
        deliverHeard(settleBetween = false)
        work.runPending()
        sceneMainWork.runPending()
        val fitted = IntSize(widthInPixels, heightInPixels)
        if (current.size != fitted) current.size = fitted
        size = fitted
        if (scale != null && scale > 0f && (current.density.density != scale || current.density.fontScale != textScale)) {
            current.density = Density(scale, textScale)
            density = scale
        }
        current.frame(canvas.asComposeCanvas(), clock.frameNanos())
        work.runPending()
        sceneMainWork.runPending()
    }

    /**
     * Hands the platform what changed in what a reader is told, while a reader is listening.
     * Only what the scene reported as changed is described again (docs/accessibility-deltas.md),
     * so a frame that changed nothing a reader is told costs nothing. When a reader starts
     * listening, every tree is described again, since what changed while nobody listened was
     * not followed.
     */
    fun describeForReaders() {
        val listening = platform.accessibilityActive
        if (!listening) {
            readerWasListening = false
            return
        }
        work.runPending()
        sceneMainWork.runPending()
        if (!readerWasListening) semantics.resync()
        readerWasListening = true
        if (!semantics.changed) return
        val update = semantics.update(density) ?: return
        platform.updateAccessibility(update.changed, update.removed, update.all)
    }

    /** The ids of the nodes described since the last call; the first call starts counting. */
    internal fun takeDescribedIds(): List<Int> {
        val log = semantics.describedLog ?: ArrayList<Int>().also { semantics.describedLog = it }
        return ArrayList(log).also { log.clear() }
    }

    /** Every control a reader is told about, described from scratch, as a full walk gives it. */
    internal fun describeWhole(): List<AccessibleElement> = semantics.describe(density)

    /** Runs pending coroutines on the host's dispatchers. */
    fun runPendingWork() {
        work.runPending()
        sceneMainWork.runPending()
    }

    /** Does what a reader asked of control [id]. */
    fun onAccessibilityAction(id: Int, action: Int, argument: String?): Boolean =
        semantics.perform(id, action, argument).also { if (it) requestFrame() }

    /**
     * A key the scene did not use: Escape goes back, which closes a popup or a menu, and an
     * arrow in an open menu steps through it (see [menuStepFor]). Answers whether it was used.
     */
    private fun keyLeftAlone(key: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (back.onKeyEvent(key)) return true
        val steps = menuStepFor(key) ?: return false
        if (!semantics.menuOpen()) return false
        val current = scene ?: return false
        for (step in steps) current.sendKeyEvent(step)
        return true
    }

    /** Where the focused field's caret is, in window pixels, or null with none laid out. */
    internal fun focusedCaret(): CaretRect? = textInput.caret()

    private fun placeInputMethod() {
        if (!textInput.isActive) return
        val spot = candidateSpot(textInput.caret(), 1f) ?: return
        platform.setImeSpot(spot.first, spot.second)
    }

    private companion object {
        const val FRAME_MILLIS = 16L
    }
}

/** What an event may change in a field: nothing, or the kind of thing that changes it. */
internal enum class Edit { NONE, KEY, TEXT, POINTER }

internal fun editOf(kind: Int): Edit = when (kind) {
    WindowEvent.KEY_DOWN -> Edit.KEY
    WindowEvent.TEXT_COMMIT, WindowEvent.TEXT_COMPOSE -> Edit.TEXT
    WindowEvent.POINTER_DOWN, WindowEvent.POINTER_UP -> Edit.POINTER
    else -> Edit.NONE
}

/**
 * Whether the scene has to compose again between a change of kind [before], already made in
 * this turn, and one of kind [next].
 *
 * Text after text does not: the commands go through one editing buffer, which has the first
 * when the second arrives. A press and its release do not either. Everything else does,
 * because a key is worked out from the value the field was last composed with.
 */
internal fun needsSettling(before: Edit, next: Edit): Boolean = when {
    before == Edit.NONE || next == Edit.NONE -> false
    before == next && before != Edit.KEY -> false
    else -> true
}

/**
 * Opens a window through [platform], hosts [content] in it, and runs it until it closes.
 *
 * [surfaceFor] is called once with the opened platform and answers the surface frames are
 * drawn into. Returns false without running where the window could not be opened.
 *
 * The thread that calls this is the one every later call is made from: the display server
 * delivers on it and the scene's work runs on it.
 */
fun runComposeWindow(
    platform: WindowPlatform,
    config: WindowConfig,
    surfaceFor: (WindowPlatform) -> WindowSurface?,
    padContentForCaption: Boolean = true,
    content: @Composable () -> Unit,
): Boolean {
    val host = ComposeWindowHost(platform, config, surfaceFor, padContentForCaption, content)
    if (!host.open()) return false
    host.run()
    return true
}
