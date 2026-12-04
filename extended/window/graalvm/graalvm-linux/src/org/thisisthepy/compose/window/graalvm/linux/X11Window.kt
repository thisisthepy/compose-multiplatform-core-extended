package org.thisisthepy.compose.window.graalvm.linux

import org.graalvm.nativeimage.UnmanagedMemory
import org.graalvm.nativeimage.c.type.CCharPointer
import org.graalvm.nativeimage.c.type.CIntPointer
import org.graalvm.nativeimage.c.type.CFloatPointer
import org.graalvm.nativeimage.c.type.CTypeConversion
import org.graalvm.word.Pointer
import org.graalvm.word.WordFactory
import org.thisisthepy.compose.window.AccessibleElement
import org.thisisthepy.compose.window.CaptionAction
import org.thisisthepy.compose.window.CaptionGesture
import org.thisisthepy.compose.window.ContextMenuItem
import org.thisisthepy.compose.window.CursorShape
import org.thisisthepy.compose.window.WindowCaption
import org.thisisthepy.compose.window.WindowEdge
import org.thisisthepy.compose.window.X11Chrome
import org.thisisthepy.compose.window.atspi.AtspiWindow
import org.thisisthepy.compose.window.FocusAnswer
import org.thisisthepy.compose.window.FramePresentRecord
import org.thisisthepy.compose.window.InternalWindowApi
import org.thisisthepy.compose.window.NativeViewSlots
import org.thisisthepy.compose.window.NativeViewSlotsBackend
import org.thisisthepy.compose.window.NativeViews
import org.thisisthepy.compose.window.ResizeStats
import org.thisisthepy.compose.window.SystemTheme
import org.thisisthepy.compose.window.TextScale
import org.thisisthepy.compose.window.WindowConfig
import org.thisisthepy.compose.window.WindowEvent
import org.thisisthepy.compose.window.WindowListener
import org.thisisthepy.compose.window.WindowMeasurement
import org.thisisthepy.compose.window.WindowPlatform
import org.thisisthepy.compose.window.WindowVisibility
import org.thisisthepy.compose.window.X11Events

/**
 * The X11 window of the GraalVM path: [WindowPlatform] over `x11_window.c`.
 *
 * Every decision (minimum size, event meaning, frame coalescing) belongs to the common
 * module. This class opens the window, reads what C queued, and hands it to the listener.
 * Calls go down through [X11Natives]. The one call that comes back up is the frame painter
 * in [X11Upcalls], used while a resize is being handled.
 *
 * [viewsBackend] makes the backend of the window's native views, and [closeWindow] is what
 * closing does to the C window once the views are out: a test gives its own of both.
 */
class X11Window @OptIn(InternalWindowApi::class) internal constructor(
    viewsBackend: (X11Window) -> X11ViewsBackend,
    private val closeWindow: () -> Unit,
) : WindowPlatform {

    /**
     * A window whose native views are placed through linux-shared's C. Kept apart from the
     * constructor above so that a caller is not made to opt in to [InternalWindowApi] by a
     * parameter it never passes.
     */
    @OptIn(InternalWindowApi::class)
    constructor() : this({ sharedViewsBackend(it) }, { closeNativeWindow() })

    override val name: String = "graalvm-linux-x11"

    private var listener: WindowListener? = null
    private var windowPointer: Long = 0
    private var queuePointer: Long = 0
    // Addresses, with zero for none. A word value is never compared with null or put in a
    // collection here, because native-image rejects both: a word is not an object.
    private var eventBuffer: Long = 0
    private var windowBuffer: Long = 0
    private var textBuffer: Long = 0
    private var sizeBuffer: Long = 0
    private var frameWanted = false
    private var lastScale = 0f
    private var lastTheme: SystemTheme? = null
    private var lastTextScale = TextScale.DEFAULT
    private var nextTextScaleCheck = 0L

    // What the C window records, a key as a keysym, a state word and the text it typed and the
    // preedit callbacks as they came, turned into events by the same code the Kotlin/Native X11
    // window uses. A click while composing ends the composition with what the method kept.
    private val x11Events = X11Events(::resetInputMethod)

    /**
     * What a resize showed: every size the window took and every frame presented, judged
     * against the window's size at that moment. Printed by the host as [ResizeStats.report]
     * when `DXC_REPORT_RESIZE` is set, which is also when the size is asked of the server at
     * each present; without it the last size event answers, which costs nothing.
     */
    val resizeStats = ResizeStats()
    private val strictResizeAccounting = System.getenv("DXC_REPORT_RESIZE") != null || resizeDetailWanted()
    private val resizeDetail = resizeDetailWanted()

    private fun resizeDetailWanted() = System.getenv("DXC_REPORT_RESIZE_DETAIL") != null
    private var countedSerial = 0L

    /** Whether a frame was asked for since the last [present]; [requestFrame] coalesces. */
    val frameRequested: Boolean get() = frameWanted

    /** Whether the window may be resized, set before [open]. */
    var resizable: Boolean = true

    /** Whether the window shows what is behind it, set before [open]. */
    var backdrop: Boolean = false

    private var config: WindowConfig? = null
    private var fullscreen = false
    private var closed = false

    // Whether the window has the keyboard, as the server last said. Not key until it says so: a
    // window opens without the focus, and asks for it.
    private var key = false

    // A slot was detached or found gone, so the focus may have moved: read at the end of the turn,
    // with what the C heard (dxc_native_take_focus_dirty).
    private var focusDirty = false

    /** The display while the window is open, 0 before and after. */
    internal val openDisplay: Long get() = if (closed) 0 else queuePointer

    /** The window's X id while it is open, 0 before and after. */
    internal val openWindowId: Long get() = if (closed) 0 else windowPointer

    @OptIn(InternalWindowApi::class)
    private val viewBackend: X11ViewsBackend = viewsBackend(this)

    // The views answer as a closed window's once close has run: no handle to make a view
    // against and nothing attached, whatever the backend would say.
    @OptIn(InternalWindowApi::class)
    private val slots = NativeViewSlots(
        object : NativeViewSlotsBackend by viewBackend {
            override val parentHandle: Long get() = if (closed) 0 else viewBackend.parentHandle

            override fun attach(id: Int, handle: Long): Boolean = !closed && viewBackend.attach(id, handle)
        },
        key = false,
    )

    /**
     * The platform views placed in this window, such as a web view's X window the caller made
     * against [NativeViews.parentHandle] (this window's X id). Focus moving into and out of them
     * arrives through [WindowListener.onEvent].
     */
    @OptIn(InternalWindowApi::class)
    override val nativeViews: NativeViews get() = slots

    // The last press of the primary button, in window pixels and on the monotonic clock, which
    // is where a press in the caption the scene draws was made.
    private var pressX = 0f
    private var pressY = 0f
    private var pressNanos = 0L
    private val gesture = CaptionGesture()

    /** Whether a frame has been presented, after which the window joins the accessibility bus. */
    private var presented = false

    /** This window on the AT-SPI bus, published from the records [setAccessibility] is given. */
    private val accessibility = AtspiWindow(
        openSession = { JvmBusConnection.open() },
        openAccessibility = { address -> JvmBusConnection.open(address) },
        userId = { JvmBusConnection.userId() },
        applicationName = { JvmBusConnection.applicationName() },
        windowOrigin = { originOnScreen() },
        requestFrame = { requestFrame() },
        disabled = System.getenv("NO_AT_BRIDGE") == "1",
    )

    override fun open(config: WindowConfig, listener: WindowListener): Boolean {
        this.listener = listener
        this.config = config
        // Either side may say no: the property set before open, or the config.
        resizable = resizable && config.resizable
        X11Natives.windowConfigure(
            if (resizable) 1 else 0, config.minWidth, config.minHeight,
            if (X11Chrome.keepsFrame(config)) 1 else 0, if (backdrop) 1 else 0,
        )
        accessibility.listener = listener
        accessibility.setTitle(config.title)
        // The desktop's text size (GNOME's factor, KDE's forced font DPI) is in Xft.dpi too, and
        // this window reports it as its text scale, so the C side takes it out of the scale the
        // window opens at.
        tellTextFactor()
        val title = CTypeConversion.toCString(config.title)
        val out = UnmanagedMemory.calloc<Pointer>(X11Layout.WINDOW_BYTES)
        try {
            if (X11Natives.windowOpen(title.get(), config.width, config.height, out) != 0) {
                UnmanagedMemory.free(out)
                return false
            }
        } finally {
            title.close()
        }
        // linux-shared's X error handler, first in the process, ahead of the native views' requests.
        installX11ErrorTrap()
        windowBuffer = out.rawValue()
        windowPointer = out.readWord<Pointer>(0).rawValue()
        queuePointer = out.readWord<Pointer>(24).rawValue()
        eventBuffer = UnmanagedMemory.calloc<Pointer>(X11Layout.EVENT_BYTES).rawValue()
        textBuffer = UnmanagedMemory.calloc<Pointer>(TEXT_CAPACITY).rawValue()
        sizeBuffer = UnmanagedMemory.calloc<Pointer>(12).rawValue()
        lastScale = measure().scale
        lastTheme = systemTheme()
        return true
    }

    @OptIn(InternalWindowApi::class)
    override fun pump(timeoutMillis: Long) {
        pump(timeoutMillis, NO_DESCRIPTORS)
    }

    /**
     * [pump], whose wait also ends when any of [extraDescriptors] is readable: a WebView
     * host's (GraalWebViewHost.pollDescriptors), waited on beside the X connection
     * (compose-rust #1127). They are polled for POLLIN and never read; the caller reads them
     * after this returns.
     */
    @OptIn(InternalWindowApi::class)
    fun pump(timeoutMillis: Long, extraDescriptors: IntArray) {
        val seconds = timeoutMillis.coerceAtLeast(0) / 1000.0
        if (extraDescriptors.isEmpty()) {
            X11Natives.pumpFds(seconds, WordFactory.nullPointer(), 0)
        } else {
            val fds = UnmanagedMemory.malloc<CIntPointer>(extraDescriptors.size * 4)
            try {
                for ((index, descriptor) in extraDescriptors.withIndex()) fds.write(index, descriptor)
                X11Natives.pumpFds(seconds, fds, extraDescriptors.size)
            } finally {
                UnmanagedMemory.free(fds)
            }
        }
        if (eventBuffer == 0L) return
        if (X11Natives.takeFocusDirty() != 0 || focusDirty) readFocus()
        while (X11Natives.pollEvent(WordFactory.pointer<Pointer>(eventBuffer)) != 0) {
            if (WordFactory.pointer<Pointer>(eventBuffer).readInt(0) == EVENT_TEXT_PASTE) {
                takePaste()?.let { listener?.onEvent(WindowEvent(WindowEvent.TEXT_COMMIT, 0f, 0f, 0, 0, 0, 0, it)) }
                continue
            }
            val record = read(eventBuffer)
            // Motion and buttons over a native view came up from a view whose client does not
            // take them. The pointer is the view's there, so the scene does not hear them.
            if ((record.kind == WindowEvent.POINTER_MOVE || record.kind == WindowEvent.POINTER_DOWN ||
                    record.kind == WindowEvent.POINTER_UP) &&
                slots.covers(record.x.toDouble(), record.y.toDouble())
            ) {
                continue
            }
            for (event in x11Events.heard(record)) {
                when (event.kind) {
                    WindowEvent.POINTER_DOWN -> if (event.buttons and WindowEvent.PRIMARY_HELD != 0 &&
                        !event.isSecondaryPress
                    ) {
                        pressX = event.x
                        pressY = event.y
                        pressNanos = System.nanoTime()
                    }
                    WindowEvent.POINTER_UP -> if (event.buttons and WindowEvent.PRIMARY_HELD == 0) gesture.released()
                    WindowEvent.POINTER_MOVE -> if (gesture.waiting) {
                        if (event.buttons and WindowEvent.PRIMARY_HELD == 0) {
                            gesture.released()
                        } else {
                            val direction = gesture.moved(event.x, event.y)
                            if (direction != CaptionGesture.NONE) X11Natives.windowBeginDragAt(dragEdgeOf(direction), pressX, pressY)
                        }
                    }
                }
                listener?.onEvent(event)
            }
        }
        var scale = measure().scale
        if (scale != lastScale) {
            // The desktop rewrites Xft.dpi when its text size changes, before this window's next
            // read of the factor: read it now, so the new DPI is not taken for a new scale.
            tellTextFactor()
            scale = measure().scale
        }
        if (scale != lastScale) {
            lastScale = scale
            listener?.onScaleChanged(scale)
        }
        checkTextScale()
        val theme = systemTheme()
        if (theme != lastTheme) {
            lastTheme = theme
            listener?.onThemeChanged(theme)
        }
        if (X11Natives.windowClosed() != 0 && listener?.onCloseRequested() != false) {
            close()
            return
        }
        // After the events, so that a reader's action lands after the input that came before
        // it, and on this thread, which is the one the scene is on.
        val size = measure()
        accessibility.setGeometry(size.width, size.height, size.scale)
        if (presented) accessibility.join()
        accessibility.pump(isFocused)
        // Last, so what the listener asked for in this turn goes out with it. A frame drawn
        // since then has already given the native views their places, when it was presented.
        if (!closed) viewBackend.apply()
    }

    /**
     * Asks the server where the keyboard focus is, and reports what changed: a native view
     * gaining or losing the focus, and the window becoming key or not
     * ([WindowListener.onFocusChanged]). Focus events alone cannot say this: a top level that
     * loses the focus to one of its own native views hears a FocusOut, and so does one that
     * loses it to another application.
     */
    @OptIn(InternalWindowApi::class)
    private fun readFocus() {
        focusDirty = false
        if (closed) return
        val answer = viewBackend.readFocus() ?: return
        val heard = slots.focusChanged(answer)
        val now = answer != FocusAnswer.Outside
        // Keys that come up from a view while it has the focus are dropped, and the input
        // method has the keyboard only while the scene has it.
        X11Natives.setFocus(if (now) 1 else 0, if (now && slots.focused != null) 1 else 0)
        for (event in heard) listener?.onEvent(event)
        if (key != now) {
            key = now
            listener?.onFocusChanged(now)
        }
    }

    /** A native view was detached or found gone: the focus is read again at the end of the turn. */
    internal fun focusMayHaveMoved() {
        focusDirty = true
    }

    /**
     * Ends the wait in [pump] early, so the loop turns now rather than at the end of the
     * frame's wait. Any thread may call it, before the window opens and after it closes too:
     * it is how work sent to the window's thread from another one is noticed at once.
     */
    override fun wake() = X11Natives.wake()

    /** Whether the window has the keyboard, as the server last said. */
    val isFocused: Boolean get() = key

    override val isKey: Boolean get() = key

    /** Where the window's top left corner is on the screen, in pixels. */
    fun originOnScreen(): Pair<Int, Int> {
        if (sizeBuffer == 0L) return 0 to 0
        val origin = WordFactory.pointer<Pointer>(sizeBuffer)
        X11Natives.windowOrigin(
            WordFactory.pointer<CIntPointer>(sizeBuffer),
            WordFactory.pointer<CIntPointer>(sizeBuffer + 4),
        )
        return origin.readInt(0) to origin.readInt(4)
    }

    /** Ends the input method's composition where it stands and answers what it kept. */
    private fun resetInputMethod(): String {
        if (textBuffer == 0L) return ""
        val buffer = WordFactory.pointer<Pointer>(textBuffer)
        val length = X11Natives.imeReset(WordFactory.pointer<CCharPointer>(textBuffer), IME_RESET_BYTES)
        if (length <= 0) return ""
        val bytes = ByteArray(length)
        for (i in 0 until length) bytes[i] = buffer.readByte(i)
        return bytes.decodeToString()
    }

    /** The whole of a paste the window is holding, so that it lands as one edit. */
    private fun takePaste(): String? {
        if (textBuffer == 0L) return null
        val buffer = WordFactory.pointer<Pointer>(textBuffer)
        val length = X11Natives.takePaste(WordFactory.pointer<CCharPointer>(textBuffer), TEXT_CAPACITY)
        if (length <= 0) return null
        val bytes = ByteArray(length)
        for (i in 0 until length) bytes[i] = buffer.readByte(i)
        return bytes.decodeToString()
    }

    // Takes the address, not a word: native-image rejects a word passed as an argument to a
    // method that is not inlined, so each read makes the word where it uses it.
    private fun read(address: Long): WindowEvent {
        val record = WordFactory.pointer<Pointer>(address)
        val bytes = ByteArray(X11Layout.EVENT_TEXT_BYTES)
        var length = 0
        while (length < bytes.size) {
            val b = record.readByte(28 + length)
            if (b.toInt() == 0) break
            bytes[length++] = b
        }
        return WindowEvent(
            kind = record.readInt(0),
            x = record.readFloat(4),
            y = record.readFloat(8),
            buttons = record.readInt(12),
            modifiers = record.readInt(16),
            keyCode = record.readInt(20),
            codePoint = record.readInt(24),
            text = bytes.decodeToString(0, length),
            timeMillis = record.readLong(X11Layout.EVENT_TIME_OFFSET),
        )
    }

    override fun measure(): WindowMeasurement {
        if (sizeBuffer == 0L) return WindowMeasurement(0, 0, 1f)
        val size = WordFactory.pointer<Pointer>(sizeBuffer)
        X11Natives.windowSize(
            WordFactory.pointer<Pointer>(windowPointer),
            WordFactory.pointer<CIntPointer>(sizeBuffer),
            WordFactory.pointer<CIntPointer>(sizeBuffer + 4),
            WordFactory.pointer<CFloatPointer>(sizeBuffer + 8),
        )
        return WindowMeasurement(size.readInt(0), size.readInt(4), size.readFloat(8))
    }

    override fun requestFrame() {
        frameWanted = true
    }

    /**
     * The monotonic clock when the frame is started.
     *
     * Xlib says nothing about when the server will show a frame: a swap is queued and the
     * compositor, if there is one, presents it on its own schedule. The time a frame is
     * started is the closest answer this window has, and it moves at the speed of the wall
     * clock whatever the refresh rate. `System.nanoTime` reads `CLOCK_MONOTONIC` on Linux,
     * the clock Rust's `Instant` reads there too.
     */
    override fun frameTimeNanos(): Long = System.nanoTime()

    /**
     * Swaps the frame just drawn onto the screen and reports it. The window size is read
     * after the swap, so a frame drawn for an older size shows up as a mismatch.
     */
    @OptIn(InternalWindowApi::class)
    override fun present(drawnWidth: Int, drawnHeight: Int): FramePresentRecord {
        frameWanted = false
        presented = true
        X11Natives.frameEnd(WordFactory.pointer<Pointer>(queuePointer))
        // The native views move with the frame just presented, not ahead of it.
        if (!closed) viewBackend.apply()
        val window = measure()
        countSizes(window)
        val (width, height) = if (strictResizeAccounting) serverSize() else window.width to window.height
        resizeStats.presentAgainst(drawnWidth, drawnHeight, width, height)
        if (resizeDetail) {
            System.err.println(
                "dxc resize detail: t=${System.nanoTime() / 1000}us present drawn=${drawnWidth}x$drawnHeight " +
                    "configured=${window.width}x${window.height} server=${width}x$height",
            )
        }
        return FramePresentRecord(drawnWidth, drawnHeight, width, height)
    }

    /**
     * Takes the window through the sizes a drag would, from its size now to [toWidth] by
     * [toHeight] in [steps], pausing [pauseMicros] on each, for measuring. The frame for each
     * size is drawn inside its handling, through the frame painter. The count starts again.
     */
    fun scriptedResize(toWidth: Int, toHeight: Int, steps: Int, pauseMicros: Int) {
        if (windowPointer == 0L) return
        val from = measure()
        resizeStats.reset()
        countedSerial = X11Natives.resizeSerial()
        X11Natives.debugResize(
            WordFactory.pointer<Pointer>(windowPointer), WordFactory.nullPointer<Pointer>(),
            from.width, from.height, toWidth, toHeight, steps, pauseMicros,
        )
        countSizes(measure())
    }

    /** The resize report line, with any size the window took since the last frame counted. */
    fun resizeReport(): String {
        countSizes(measure())
        return resizeStats.report()
    }

    // Every size C saw since the last count is a step, the latest at the size the window has.
    // Several between two frames means all but the last were left without one.
    private fun countSizes(window: WindowMeasurement) {
        val serial = X11Natives.resizeSerial()
        while (countedSerial < serial) {
            resizeStats.step(window.width, window.height)
            countedSerial++
        }
    }

    private fun serverSize(): Pair<Int, Int> {
        if (sizeBuffer == 0L) return 0 to 0
        val size = WordFactory.pointer<Pointer>(sizeBuffer)
        X11Natives.windowServerSize(
            WordFactory.pointer<CIntPointer>(sizeBuffer),
            WordFactory.pointer<CIntPointer>(sizeBuffer + 4),
        )
        return size.readInt(0) to size.readInt(4)
    }

    /** Read the way the Kotlin/Native X11 window reads it: from `GTK_THEME`. */
    override fun textScale(): Float = LinuxTextScale.read()

    /** GNOME's, else KDE's, else 500 ms. Read once: `gsettings` is a process start. */
    override val doubleClickMillis: Long by lazy { LinuxTextScale.doubleClickMillis() }

    /** Read again every few seconds: neither GNOME nor KDE announces the change on the X connection. */
    private fun checkTextScale() {
        val now = System.nanoTime()
        if (now < nextTextScaleCheck) return
        nextTextScaleCheck = now + 3_000_000_000L
        // Scale changes it makes are told on the next turn, with the others.
        val scale = tellTextFactor()?.factor ?: TextScale.DEFAULT
        if (scale != lastTextScale) {
            lastTextScale = scale
            listener?.onTextScaleChanged(scale)
        }
    }

    /** Reads the desktop's text size and tells the C side, which takes it out of Xft.dpi. */
    private fun tellTextFactor(): TextScale.LinuxTextFactor? {
        val text = LinuxTextScale.factor()
        X11Natives.setTextFactorFor(text?.factor ?: 0f, text?.desktopScale ?: 0f)
        return text
    }

    override fun systemTheme(): SystemTheme = X11Theme.fromGtkTheme(System.getenv("GTK_THEME"))

    /**
     * Makes the window's GL context current for the frame about to be drawn. False where
     * there is nothing to draw into, which is a closed window or one with no pixels; the
     * frame is then skipped rather than waited for.
     */
    fun beginFrame(): Boolean = X11Natives.frameBegin(WordFactory.pointer<Pointer>(windowPointer)) == 0

    /**
     * Sets the shape of the pointer over the window. [shape] is one of the small numbers the
     * renderer and `x11_window.c` agree on: 0 arrow, 1 hand, 2 text, 3 crosshair, 4 resize
     * left and right, 5 resize up and down.
     */
    fun setCursor(shape: Int) = X11Natives.setCursor(shape)

    /**
     * Sets the pointer over the window by its CSS keyword (FR-47.1, #283): the X cursor font's
     * glyph [CursorShape.x11Font] names, the table the Kotlin/Native X11 window uses, or a blank
     * cursor for [CursorShape.None]. Asking for the shape the pointer already has sends nothing
     * to the server.
     */
    fun setCursorShape(shape: CursorShape) = X11Natives.setCursorFont(shape.x11Font)

    // The chrome: what the scene draws instead of the window manager's frame, and the moves
    // and resizes a press in it hands to the manager.

    /**
     * The caption the scene draws, or none where the window manager draws its own frame. None
     * while the window is full screen, which has no caption on any desktop.
     */
    override fun caption(): WindowCaption =
        config?.let { X11Chrome.caption(it, fullscreen) } ?: WindowCaption.None

    /**
     * Hands the move to the window manager, from a press in an empty part of the caption, once
     * the pointer has moved a few pixels with the button down ([CaptionGesture] says why). A
     * second press close in time and place to the one before is a double click, which
     * maximises or restores instead, as a double click on any title bar does.
     */
    override fun startMove(): Boolean {
        if (windowPointer == 0L || closed) return false
        if (gesture.move(pressNanos, pressX, pressY)) performCaptionAction(CaptionAction.ToggleMaximize)
        return true
    }

    /** Hands the resize from [edge] to the window manager, from a press at that edge, once the pointer goes. */
    override fun startResize(edge: WindowEdge): Boolean {
        if (windowPointer == 0L || closed || !resizable) return false
        gesture.resize(X11Chrome.direction(edge), pressX, pressY)
        return true
    }

    /**
     * Minimises, maximises or restores (`_NET_WM_STATE`), or closes. Closing goes the way the
     * manager's own close button does: the listener is asked at the next pump.
     */
    override fun performCaptionAction(action: CaptionAction) {
        if (windowPointer == 0L || closed) return
        X11Natives.windowAction(
            when (action) {
                CaptionAction.Minimize -> ACTION_MINIMIZE
                CaptionAction.ToggleMaximize -> ACTION_TOGGLE_MAXIMIZE
                CaptionAction.Close -> ACTION_CLOSE
            },
        )
    }

    // Accessibility: the scene's records, published on the AT-SPI bus.

    override fun setAccessibility(elements: List<AccessibleElement>) = accessibility.setElements(elements)

    override val accessibilityActive: Boolean get() = accessibility.readerListening

    /** What this window is called on the accessibility bus; empty until it has joined. */
    val accessibilityBusName: String get() = accessibility.busName

    override fun setTitle(title: String) {
        accessibility.setTitle(title)
        val holder = CTypeConversion.toCString(title)
        try {
            X11Natives.setTitle(holder.get())
        } finally {
            holder.close()
        }
    }

    override fun setMinimumSize(width: Int, height: Int) = X11Natives.setMinSize(width, height)

    override fun setVisibility(visibility: WindowVisibility) {
        when (visibility) {
            WindowVisibility.Visible -> fullscreen = false
            WindowVisibility.Fullscreen -> fullscreen = true
            else -> {}
        }
        X11Natives.setVisibility(X11Visibility.code(visibility))
    }

    override fun readClipboardText(): String? {
        if (textBuffer == 0L) return null
        val buffer = WordFactory.pointer<Pointer>(textBuffer)
        val length = X11Natives.clipboardRead(WordFactory.pointer<CCharPointer>(textBuffer), TEXT_CAPACITY)
        if (length <= 0) return null
        val bytes = ByteArray(length)
        for (i in 0 until length) bytes[i] = buffer.readByte(i)
        return bytes.decodeToString()
    }

    /** The paths of the files last dropped on the window, one string, NUL between them. */
    fun readDroppedPaths(): String {
        if (textBuffer == 0L) return ""
        val buffer = WordFactory.pointer<Pointer>(textBuffer)
        val length = X11Natives.droppedPaths(WordFactory.pointer<CCharPointer>(textBuffer), DROPPED_PATHS_BYTES)
        if (length <= 0) return ""
        val bytes = ByteArray(length)
        for (i in 0 until length) bytes[i] = buffer.readByte(i)
        return bytes.decodeToString()
    }

    override fun writeClipboardText(text: String) {
        val holder = CTypeConversion.toCString(text)
        try {
            X11Natives.clipboardWrite(holder.get())
        } finally {
            holder.close()
        }
    }

    override fun setImeSpot(x: Int, y: Int) = X11Natives.setImeSpot(x.toFloat(), y.toFloat())

    override fun endComposition() = x11Events.endComposition()

    /**
     * Bare X11 has no native context menu, and the Kotlin/Native X11 window does not draw
     * one either: the items are not shown and the listener hears the menu was dismissed, so
     * a host that wants a menu draws it in its own scene.
     */
    override fun showContextMenu(items: List<ContextMenuItem>) {
        listener?.onContextMenuChosen(-1)
    }

    /**
     * Closes the window: every native view is detached first, in the order they were attached,
     * so each is hidden, given back to the root and kept for its caller to destroy, and the
     * keyboard is back with the scene, while the window still exists. Safe to call more than once.
     */
    @OptIn(InternalWindowApi::class)
    override fun close() {
        if (closed) return
        slots.detachAll()
        closed = true
        accessibility.close()
        closeWindow()
        freeBuffer(eventBuffer)
        freeBuffer(windowBuffer)
        freeBuffer(textBuffer)
        freeBuffer(sizeBuffer)
        eventBuffer = 0
        windowBuffer = 0
        textBuffer = 0
        sizeBuffer = 0
    }

    private fun freeBuffer(address: Long) {
        if (address != 0L) UnmanagedMemory.free(WordFactory.pointer<Pointer>(address))
    }

    private companion object {
        @OptIn(InternalWindowApi::class)
        fun sharedViewsBackend(window: X11Window): X11ViewsBackend = X11NativeViewsBackend(
            SharedX11NativeViewCalls,
            display = { window.openDisplay },
            window = { window.openWindowId },
            focusMayHaveMoved = { window.focusMayHaveMoved() },
        )

        /** What closing does to the C window: the frame painter dropped, and the window closed. */
        fun closeNativeWindow() {
            X11Upcalls.clearFramePainter()
            X11Natives.windowAction(ACTION_CLOSE)
            X11Natives.pump(0.0)
        }

        // 4 MiB, the most one X11 property read returns: a longer clipboard answers empty.
        const val TEXT_CAPACITY = 4 * 1024 * 1024

        /** What [pump] without extra descriptors passes: none. */
        val NO_DESCRIPTORS = IntArray(0)

        // dxc_native_window_action's numbers.
        const val ACTION_MINIMIZE = 0
        const val ACTION_TOGGLE_MAXIMIZE = 1
        const val ACTION_CLOSE = 2

        /**
         * dxc_native_window_begin_drag's number for a `_NET_WM_MOVERESIZE` direction: 0 moves,
         * then the left, right, top and bottom edges, then the corners top left, top right,
         * bottom left and bottom right.
         */
        fun dragEdgeOf(direction: Int): Int = when (direction) {
            X11Chrome.MOVE -> 0
            7 -> 1
            3 -> 2
            1 -> 3
            5 -> 4
            0 -> 5
            2 -> 6
            6 -> 7
            4 -> 8
            else -> 0
        }
        const val DROPPED_PATHS_BYTES = 64 * 1024
        /** `DXC_EVENT_TEXT_PASTE`: not a shared event kind, so outside their numbers. */
        const val EVENT_TEXT_PASTE = 64
        const val IME_RESET_BYTES = 4096
    }
}
