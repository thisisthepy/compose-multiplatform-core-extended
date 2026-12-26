@file:JvmName("AppKitWindow")

package org.thisisthepy.compose.window.graalvm.macos

import org.graalvm.nativeimage.StackValue
import org.graalvm.nativeimage.UnmanagedMemory
import org.graalvm.nativeimage.c.function.CFunction
import org.graalvm.nativeimage.c.type.CCharPointer
import org.graalvm.nativeimage.c.type.CIntPointer
import org.graalvm.nativeimage.c.type.CFloatPointer
import org.graalvm.nativeimage.c.type.CTypeConversion
import org.graalvm.nativeimage.IsolateThread
import org.graalvm.nativeimage.c.function.CFunctionPointer
import org.graalvm.word.Pointer
import org.graalvm.word.WordFactory
import org.thisisthepy.compose.window.AccessibleElement
import org.thisisthepy.compose.window.FieldText
import org.thisisthepy.compose.window.InternalWindowApi
import org.thisisthepy.compose.window.NativeViewSlots
import org.thisisthepy.compose.window.NativeViewSlotsBackend
import org.thisisthepy.compose.window.NativeViews
import org.thisisthepy.compose.window.WindowEvent
import org.thisisthepy.compose.window.macosCornerRadius
import org.thisisthepy.compose.window.WindowMeasurement
import java.util.concurrent.atomic.AtomicBoolean

// The Kotlin face of `native/appkit_window.m`, for the GraalVM native-image path.
//
// The C side owns the window, the view, the layer, the Metal device and the queue, and
// answers with pointers. Nothing there draws. This file declares the entry points with
// `@CFunction` and reads the event queue the window fills; it names no toolkit type and
// no Compose type, so it compiles on a JVM with no AWT on the path.

@CFunction("dxc_native_window_open")
private external fun openWindow(
    title: CCharPointer?,
    width: Int,
    height: Int,
    out: Pointer?,
): Int

@CFunction("dxc_native_window_size")
private external fun windowSize(
    view: Pointer?,
    width: CIntPointer?,
    height: CIntPointer?,
    scale: CFloatPointer?,
)

@CFunction("dxc_native_frame_begin")
private external fun beginFrame(layer: Pointer?, textureOut: Pointer?): Int

@CFunction("dxc_native_frame_end")
private external fun endFrame(queue: Pointer?)

@CFunction("dxc_native_poll_event")
private external fun pollEvent(out: Pointer?): Int

@CFunction("dxc_native_set_accessibility")
private external fun setAccessibility(elements: Pointer?, count: Int, view: Pointer?)

@CFunction("dxc_native_accessibility_active")
private external fun accessibilityActiveNative(): Int

@CFunction("dxc_native_take_accessibility_argument")
private external fun takeAccessibilityArgument(out: Pointer?, capacity: Int): Int

@CFunction("dxc_native_ax_api_probe")
private external fun axApiProbeNative(trusted: CIntPointer?, windows: CIntPointer?): Int

@CFunction("dxc_native_accessibility_snapshot")
private external fun accessibilitySnapshotNative(out: Pointer?, capacity: Int): Int

@CFunction("dxc_native_set_cursor")
private external fun setCursorShape(shape: Int)

@CFunction("dxc_native_pump")
private external fun pumpEvents(seconds: Double)

@CFunction("dxc_native_frame_time_nanos")
private external fun nativeFrameTimeNanos(): Long

@CFunction("dxc_native_set_draw_callback")
private external fun setAppKitDrawCallback(callback: CFunctionPointer?, isolateThread: IsolateThread?)

@CFunction("dxc_native_debug_resize")
private external fun debugResize(
    window: Pointer?,
    view: Pointer?,
    fromWidth: Int,
    fromHeight: Int,
    toWidth: Int,
    toHeight: Int,
    steps: Int,
    pauseMicros: Int,
)

@CFunction("dxc_native_debug_key")
private external fun debugKey(window: Pointer?, keyCode: Int, characters: CCharPointer?)

@CFunction("dxc_native_clipboard_read")
private external fun clipboardRead(out: Pointer?, capacity: Int): Int

@CFunction("dxc_native_clipboard_write")
private external fun clipboardWrite(text: CCharPointer?)

@CFunction("dxc_native_install_menu")
private external fun installMenu(name: CCharPointer?)

@CFunction("dxc_native_window_configure")
private external fun configureWindow(
    resizable: Int,
    minWidth: Int,
    minHeight: Int,
    systemChrome: Int,
    backdrop: Int,
)

@CFunction("dxc_native_window_chrome")
private external fun windowChrome(
    fullSizeContent: Int,
    transparentTitleBar: Int,
    titleHidden: Int,
    unifiedToolbar: Int,
)

@CFunction("dxc_native_window_title_bar")
private external fun windowTitleBar(view: Pointer?, out: CFloatPointer?)

@CFunction("dxc_native_set_icon")
private external fun setIcon(rgba: CCharPointer?, width: Int, height: Int)

@CFunction("dxc_native_dropped_paths")
private external fun droppedPaths(out: Pointer?, capacity: Int): Int

@CFunction("dxc_native_window_closed")
private external fun windowClosed(): Int

@CFunction("dxc_native_window_take_close_requested")
private external fun windowTakeCloseRequested(): Int

@CFunction("dxc_native_window_close")
private external fun closeWindow(
    window: Pointer?,
    view: Pointer?,
    device: Pointer?,
    queue: Pointer?,
    layer: Pointer?,
)

@CFunction("dxc_native_window_focused")
private external fun windowFocused(): Int

@CFunction("dxc_native_soak_state")
private external fun soakState(): Int

@CFunction("dxc_native_process_footprint_mb")
private external fun nativeProcessFootprintMb(): Int

@CFunction("dxc_native_process_resident_mb")
private external fun nativeProcessResidentMb(): Int

@CFunction("dxc_native_metal_allocated_mb")
private external fun nativeMetalAllocatedMb(device: Pointer?): Int

@CFunction("dxc_native_idle_soak_breakdown")
private external fun nativeIdleSoakBreakdown(elapsedS: Int, isEnd: Int)
/**
 * The four pointers a window is, once AppKit has made one.
 *
 * Words rather than objects, because that is what crosses: native-image accepts a word
 * value in straight-line code inside one method and nowhere else, so each is read out
 * once, here, and carried as a plain `Long` after that.
 */
class NativeWindow @OptIn(InternalWindowApi::class) internal constructor(
    val window: Long,
    val view: Long,
    val device: Long,
    val queue: Long,
    val layer: Long,
    viewsBackend: GraalMacosViewsBackend,
    private val destroyWindow: (NativeWindow) -> Unit,
) {

    // The backend is kept in a property of the body, opted in there, rather than as a `val` of
    // the constructor: a property declared in the constructor is a declaration of its own that
    // the constructor's opt-in does not cover, and its type needs one (as Win32GraalWindow).
    @OptIn(InternalWindowApi::class)
    private val viewsBackend: GraalMacosViewsBackend = viewsBackend

    /**
     * The window over its five pointers, its views placed through AppKit. Kept apart from the
     * constructor above so that a caller is not made to opt in to [InternalWindowApi] by a
     * parameter it never passes.
     */
    @OptIn(InternalWindowApi::class)
    internal constructor(window: Long, view: Long, device: Long, queue: Long, layer: Long) :
        this(window, view, device, queue, layer, GraalMacosNativeViewsBackend(), { it.destroyNative() })

    // A word value is made where it is used and nowhere else. Native-image accepts one
    // in straight-line code inside a single method, so a helper that returned one, or a
    // variable that held one across a call, is rejected: `WordFactory.pointer` is
    // written out at each call rather than wrapped.

    /** The size of the drawable in pixels, and how many of them go to a point. */
    fun measure(): WindowMeasurement {
        val width = StackValue.get<CIntPointer>(4)
        val height = StackValue.get<CIntPointer>(4)
        val scale = StackValue.get<CFloatPointer>(4)
        windowSize(WordFactory.pointer(layer), width, height, scale)
        return WindowMeasurement(width.read(), height.read(), scale.read())
    }

    /**
     * The texture this frame paints into, or zero where the system had none to give.
     *
     * Zero is not a failure. It means frames are being produced faster than the screen
     * takes them, and the answer to that is to skip one rather than to wait.
     */
    fun beginFrame(): Long {
        val texture = StackValue.get<Pointer>(8)
        if (beginFrame(WordFactory.pointer(layer), texture) != 0) return 0
        return texture.readWord<Pointer>(0).rawValue()
    }

    /** Puts the painted frame on the screen. */
    fun endFrame() = endFrame(WordFactory.pointer(queue))

    /** Posts a key press for [character] to the window. See `DXC_SYNTH`. */
    fun postKey(keyCode: Int, character: String) {
        val holder = CTypeConversion.toCString(character)
        try {
            debugKey(WordFactory.pointer(window), keyCode, holder.get())
        } finally {
            holder.close()
        }
    }

    /** Takes the window through the sizes a drag would, for measuring. See `DXC_SYNTH_RESIZE`. */
    fun scriptedResize(from: Pair<Int, Int>, to: Pair<Int, Int>, steps: Int, pauseMicros: Int) {
        debugResize(
            WordFactory.pointer(window), WordFactory.pointer(view),
            from.first, from.second, to.first, to.second, steps, pauseMicros,
        )
    }

    private val closed = AtomicBoolean(false)

    // The views answer as a closed window's once close has begun: no handle to make a view
    // against and nothing attached, whatever the C would say.
    @OptIn(InternalWindowApi::class)
    private val slots = NativeViewSlots(
        object : NativeViewSlotsBackend by viewsBackend {
            override val parentHandle: Long get() = if (closed.get()) 0 else viewsBackend.parentHandle

            override fun attach(id: Int, handle: Long): Boolean = !closed.get() && viewsBackend.attach(id, handle)
        },
    )

    /**
     * The platform views placed in this window, such as a web view the caller made and added
     * to [NativeViews.parentHandle] (the window's slot root `NSView`): above the scene, in the
     * order attached. Focus moving into and out of them, and the pointer leaving the scene for
     * one, arrive among [drainEvents].
     */
    @OptIn(InternalWindowApi::class)
    val nativeViews: NativeViews get() = slots

    /**
     * Takes everything the window has heard since the last frame, as [drainWindowEvents] does,
     * with what the focus did among native views put where the C said it may have moved.
     */
    fun drainEvents(): List<WindowEvent> = withFocus(pollWindowEvents(measure().scale.toDouble()))

    /**
     * [raw] with each internal "focus may have moved" event replaced by what common's slot logic
     * makes of where AppKit says the focus is now. That event never reaches a caller.
     */
    @OptIn(InternalWindowApi::class)
    internal fun withFocus(raw: List<WindowEvent>): List<WindowEvent> {
        if (raw.none { it.kind == FOCUS_MAYBE_MOVED_EVENT }) return raw
        val events = ArrayList<WindowEvent>(raw.size)
        for (event in raw) {
            if (event.kind != FOCUS_MAYBE_MOVED_EVENT) {
                events += event
            } else if (!closed.get()) {
                events += slots.focusChanged(viewsBackend.focusAnswer())
            }
        }
        return events
    }

    /** Current Metal allocated bytes on this window's device, rounded to megabytes. */
    fun metalAllocatedMb(): Int = nativeMetalAllocatedMb(WordFactory.pointer(device))

    /**
     * Closes the native window and releases its handles. Every native view is detached first, in
     * the order they were attached, so each is out of the window and kept for its caller to
     * release, and the keyboard is back with the scene; then the window is destroyed. Safe to
     * call more than once, and after the system closed the window.
     */
    @OptIn(InternalWindowApi::class)
    fun close() {
        if (!closed.compareAndSet(false, true)) return
        scrollGesture.clear()
        slots.detachAll()
        if (openWindow === this) openWindow = null
        destroyWindow(this)
    }

    private fun destroyNative() {
        closeWindow(
            WordFactory.pointer(window),
            WordFactory.pointer(view),
            WordFactory.pointer(device),
            WordFactory.pointer(queue),
            WordFactory.pointer(layer),
        )
    }

    internal companion object {
        /** The window open in this process (there is one), for [drainWindowEvents]. */
        @Volatile
        var openWindow: NativeWindow? = null
    }

}

/**
 * Takes everything the window has heard since the last frame.
 *
 * Drained rather than delivered. AppKit answers on its own thread and the Host keeps its
 * state on the one that draws, so an event that arrived as a call would arrive on the
 * wrong thread; the shell writes them down and this reads them where they can be used.
 */
@OptIn(InternalWindowApi::class)
fun drainWindowEvents(): List<WindowEvent> {
    val open = NativeWindow.openWindow
    if (open != null) return open.drainEvents()
    // No window is open to say its scale; a pan read here has nothing to scroll.
    return pollWindowEvents(1.0).filter { it.kind != FOCUS_MAYBE_MOVED_EVENT }
}

/**
 * The window's queue as the C wrote it, flagsChanged: made key presses and releases and each
 * raw scrollWheel: made a scroll, a trackpad pan or nothing, at the window's [scale].
 */
private fun pollWindowEvents(scale: Double): List<WindowEvent> {
    val record = StackValue.get<Pointer>(EVENT_STRUCT_BYTES)
    val events = ArrayList<WindowEvent>()
    // A key remembered down while the window had the keyboard may be let go elsewhere.
    if (windowFocused() == 0) modifierKeys.clear()
    // Everything about the record is read here. A word value may not leave the method it
    // was made in, so the text is copied out byte by byte rather than by handing the
    // pointer to something that knows how to read a string.
    val bytes = ByteArray(TEXT_BYTES)
    while (pollEvent(record) != 0) {
        var length = 0
        while (length < TEXT_BYTES) {
            val byte = record.readByte(TEXT_OFFSET + length)
            if (byte == ZERO) break
            bytes[length] = byte
            length++
        }
        val event =
            WindowEvent(
                kind = record.readInt(0),
                x = record.readFloat(4),
                y = record.readFloat(8),
                buttons = record.readInt(12),
                modifiers = record.readInt(16),
                keyCode = record.readInt(20),
                codePoint = record.readInt(24),
                text = if (length == 0) "" else String(bytes, 0, length, Charsets.UTF_8),
                timeMillis = record.readLong(TIME_OFFSET),
            )
        if (event.kind == APPKIT_SCROLL_EVENT) {
            // scrollWheel: becomes what the Kotlin/Native window sends for it (#401).
            events += scrollGesture.heardRaw(event, scale)
        } else {
            // flagsChanged: becomes the press or release of its modifier key, as on Kotlin/Native.
            modifierKeys.heard(event)?.let(events::add)
        }
    }
    return events
}

/** Whether a trackpad pan is open in the view; one window, so one for the process. */
private val scrollGesture = org.thisisthepy.compose.window.AppKitScrollGesture()

/**
 * `appkit_window.m`'s raw scrollWheel: record (DXC_EVENT_APPKIT_SCROLL): AppKit's deltas in x
 * and y, the phase in keyCode, the momentum phase in codePoint, and [SCROLL_PRECISE] in buttons.
 * C-only, outside the shared numbers, as X11's paste record is.
 */
internal const val APPKIT_SCROLL_EVENT = 64

/** `DXC_SCROLL_PRECISE`: the raw scroll's deltas are precise (points, not lines). */
internal const val SCROLL_PRECISE = 1 shl 24

/** The records a raw scroll record [raw] becomes, decided in common as on Kotlin/Native. */
internal fun org.thisisthepy.compose.window.AppKitScrollGesture.heardRaw(raw: WindowEvent, scale: Double): List<WindowEvent> =
    heard(
        phase = raw.keyCode,
        momentumPhase = raw.codePoint,
        precise = raw.buttons and SCROLL_PRECISE != 0,
        deltaX = raw.x.toDouble(),
        deltaY = raw.y.toDouble(),
        scale = scale,
        buttons = raw.buttons and SCROLL_PRECISE.inv(),
        modifiers = raw.modifiers,
        timeMillis = raw.timeMillis,
    )

/** Which modifier keys are down, for flagsChanged:; one keyboard, so one for the process. */
private val modifierKeys = org.thisisthepy.compose.window.AppKitModifierKeys()

/**
 * Hands the platform what the window would tell a reader who cannot see it.
 *
 * Written into stack storage and copied on the other side. The elements are few, they
 * change when the screen changes rather than when a frame is drawn, and the alternative
 * is the platform asking across threads at a moment nobody chose.
 */
fun NativeWindow.describeTo(elements: List<AccessibleElement>) = describeWindow(view, elements)

/**
 * Writes the records and hands them to whichever window asked.
 *
 * Apart from the extension above because the windows the other desktops open are not this
 * class, and what a tree looks like on the way across does not differ between them: one
 * layout, written once, so a field that moves cannot move in one place only.
 */
fun describeWindow(view: Long, elements: List<AccessibleElement>) {
    val bytes = encodeAccessibilityRecords(elements)
    val count = bytes.size / AX_RECORD_BYTES
    if (count == 0) {
        setAccessibility(WordFactory.nullPointer(), 0, WordFactory.pointer(view))
        return
    }
    // On the heap rather than the stack: a full tree is close to a megabyte.
    val records = UnmanagedMemory.malloc<Pointer>(bytes.size)
    try {
        CTypeConversion.asByteBuffer(records, bytes.size).put(bytes)
        setAccessibility(records, count, WordFactory.pointer(view))
    } finally {
        UnmanagedMemory.free(records)
    }
}

/** Whether a reader is listening to the window: one has asked it something, or VoiceOver is on. */
fun isAccessibilityActive(): Boolean = accessibilityActiveNative() != 0

/**
 * Every accessibility element of the application's visible windows, as the snapshot text the
 * common module reads (`parseMacosAxSnapshot`), walked in process through what AppKit's
 * accessibility server answers clients from. For a check on a machine where no outside client
 * is trusted for accessibility.
 */
fun accessibilitySnapshotText(): String {
    var capacity = 64 * 1024
    while (true) {
        val buffer = UnmanagedMemory.malloc<Pointer>(capacity)
        try {
            val length = accessibilitySnapshotNative(buffer, capacity)
            if (length <= capacity) {
                val bytes = ByteArray(length.coerceAtLeast(0))
                if (length > 0) CTypeConversion.asByteBuffer(buffer, length).get(bytes)
                return String(bytes, Charsets.UTF_8)
            }
            capacity = length
        } finally {
            UnmanagedMemory.free(buffer)
        }
    }
}

/**
 * Asks the system's accessibility API for this application's windows, as an outside client
 * does, and says what it answered: on a machine that has not trusted the process, an error.
 */
fun axApiProbe(): org.thisisthepy.compose.window.MacosAxApiAnswer {
    val trusted = StackValue.get<CIntPointer>(4)
    val windows = StackValue.get<CIntPointer>(4)
    val error = axApiProbeNative(trusted, windows)
    return org.thisisthepy.compose.window.MacosAxApiAnswer(error, trusted.read(), windows.read())
}

/**
 * The new value a reader set with the oldest set-value request still to be read, or null
 * where there is none. One is kept for each such request the event queue carries.
 */
fun takeAccessibilityArgument(): String? {
    var capacity = 1024
    while (true) {
        val buffer = UnmanagedMemory.malloc<Pointer>(capacity)
        try {
            val length = takeAccessibilityArgument(buffer, capacity)
            if (length < 0) return null
            if (length <= capacity) {
                val bytes = ByteArray(length)
                CTypeConversion.asByteBuffer(buffer, length).get(bytes)
                return String(bytes, Charsets.UTF_8)
            }
            capacity = length
        } finally {
            UnmanagedMemory.free(buffer)
        }
    }
}

/**
 * Sets the shape of the pointer over the window.
 *
 * The scene decides: a control that is a link asks for a hand, a field asks for a bar.
 * Which platform cursor that is belongs to the shell, so what crosses is a number.
 */
fun setPointerShape(shape: Int) = setCursorShape(shape)

/**
 * What the application asked of its window, handed over before the window is made.
 *
 * Sizes are in points, which is what the window measures its content in.
 */
fun configureNativeWindow(
    resizable: Boolean,
    minWidth: Int,
    minHeight: Int,
    systemChrome: Boolean,
    backdrop: Boolean,
) = configureWindow(
    if (resizable) 1 else 0,
    minWidth,
    minHeight,
    if (systemChrome) 1 else 0,
    if (backdrop) 1 else 0,
)

/**
 * How the title bar is built, handed over before the window is made: whether the content
 * runs under the bar, whether the bar is transparent, whether the title is hidden, and
 * whether the window has an empty unified toolbar, which sets the bar's height and the
 * window's corner radius on macOS 26.
 */
fun configureNativeWindowChrome(
    fullSizeContentView: Boolean,
    titlebarAppearsTransparent: Boolean,
    titleHidden: Boolean,
    unifiedToolbar: Boolean,
) = windowChrome(
    if (fullSizeContentView) 1 else 0,
    if (titlebarAppearsTransparent) 1 else 0,
    if (titleHidden) 1 else 0,
    if (unifiedToolbar) 1 else 0,
)

/**
 * What the title bar's size is worked out from, as the window reports it, in points.
 *
 * Measured rather than assumed, because the height follows the platform: it is taller
 * under a toolbar than under the standard bar and has changed between releases.
 */
fun NativeWindow.measureTitleBar(): TitleBarMetrics {
    val out = StackValue.get<CFloatPointer>(7 * 4)
    windowTitleBar(WordFactory.pointer(view), out)
    val close = out.read(2)
    val zoom = out.read(3)
    val plain = out.read(6).takeIf { it > 0f }
    return TitleBarMetrics(
        windowHeight = out.read(0),
        contentLayoutHeight = out.read(1),
        closeMinX = close.takeIf { it >= 0f },
        zoomMaxX = zoom.takeIf { it >= 0f },
        // AppKit reports no corner radius through a public API, so it is looked up by
        // style and release in the table the Kotlin/Native window uses too. In full screen the
        // window reports no plain bar, and its corners are the screen's.
        cornerRadius = if (plain == null) null else macosCornerRadius(
            toolbar = out.read(4) > 0f,
            macosMajor = out.read(5).toInt(),
        )?.toFloat(),
        plainHeight = plain,
    )
}

/**
 * The strip of the window the title bar occupies and the room its three buttons take at the
 * leading edge, in points, or null while the window is between sizes. The gap in front of
 * the first button is mirrored after the last.
 */
fun NativeWindow.measureCaption(): CaptionMetrics? = measureTitleBar().caption()

/** The paths of the files last dragged over the window, one string, NUL between them. */
fun readDroppedPaths(): String {
    val buffer = StackValue.get<Pointer>(DROPPED_PATHS_BYTES)
    val length = droppedPaths(buffer, DROPPED_PATHS_BYTES)
    if (length <= 0) return ""
    val bytes = ByteArray(length)
    for (index in 0 until length) {
        bytes[index] = buffer.readByte(index)
    }
    return String(bytes, Charsets.UTF_8)
}

private const val DROPPED_PATHS_BYTES = 64 * 1024

/**
 * Puts a picture on the application, which is what the Dock and the switcher show.
 *
 * [rgba] is eight bits each of red, green, blue and alpha, the colour already multiplied by
 * the alpha, row after row with no padding.
 */
fun setApplicationIcon(rgba: ByteArray, width: Int, height: Int) {
    val holder = CTypeConversion.toCBytes(rgba)
    try {
        setIcon(holder.get(), width, height)
    } finally {
        holder.close()
    }
}

/**
 * Lets the window answer for itself for a moment.
 *
 * Called once a frame. The thread that draws is the thread the platform delivers on, so a
 * loop that never gave it a turn would be a window that heard nothing.
 */
fun pumpWindowEvents(seconds: Double) = pumpEvents(seconds)

/**
 * When the frame drawn now will be on the screen, in nanoseconds of host time: the display
 * link's next presentation, or the time now while the link has nothing to say.
 *
 * Asked once a frame, on the thread that draws, and handed to the scene through a
 * [org.thisisthepy.compose.window.FrameClock]. Host time is the clock Rust's `Instant`
 * reads on macOS.
 */
fun frameTimeNanos(): Long = nativeFrameTimeNanos()

/** True once the reader has closed the window. */
fun isWindowClosed(): Boolean = windowClosed() != 0

/** True once when the user asked to close the window since the last check. */
fun takeWindowCloseRequested(): Boolean = windowTakeCloseRequested() != 0

/** True while the window is the key window. */
fun isWindowFocused(): Boolean = windowFocused() != 0

/**
 * Where the resize soak asked for with DXC_RESIZE_SOAK is (see `native/appkit_resize_soak.h`):
 * 0 when none is running, 1 while its rounds run, 2 once they have ended and a collection is
 * wanted before its last reading. The heap is only visible from this side, so the renderer
 * prints it while this is not 0.
 */
fun resizeSoakState(): Int = soakState()

internal fun processFootprintMb(): Int = nativeProcessFootprintMb()

internal fun processResidentMb(): Int = nativeProcessResidentMb()

internal fun idleSoakBreakdown(elapsedS: Int, isEnd: Boolean) =
    nativeIdleSoakBreakdown(elapsedS, if (isEnd) 1 else 0)

/**
 * Gives the application the menu bar every application on this platform has.
 *
 * Without one, the shortcuts a reader expects do nothing: command-Q does not quit and
 * command-C does not copy. The items are the system's own actions and are sent to
 * whatever holds focus, so no window is asked to implement them.
 */
fun installApplicationMenu(name: String) {
    val holder = CTypeConversion.toCString(name)
    try {
        installMenu(holder.get())
    } finally {
        holder.close()
    }
}

/** What is on the clipboard, or empty where it holds something that is not text. */
fun readClipboard(): String {
    val buffer = UnmanagedMemory.malloc<Pointer>(CLIPBOARD_BYTES)
    try {
        val length = clipboardRead(buffer, CLIPBOARD_BYTES)
        if (length <= 0) return ""
        val bytes = ByteArray(length)
        for (index in 0 until length) {
            bytes[index] = buffer.readByte(index)
        }
        return String(bytes, Charsets.UTF_8)
    } finally {
        UnmanagedMemory.free(buffer)
    }
}

/** Puts text on the clipboard, replacing what was there. */
fun writeClipboard(text: String) {
    val holder = CTypeConversion.toCString(text)
    try {
        clipboardWrite(holder.get())
    } finally {
        holder.close()
    }
}

/**
 * How much of the clipboard a paste may carry.
 *
 * A paragraph rather than a book. What crosses is stack storage, and a field that is
 * handed a novel has a different problem from the one this is solving.
 */
private const val CLIPBOARD_BYTES = 4 * 1024 * 1024

/** What a pointer can look like, in the small set both sides agree on. */
object PointerShape {
    const val ARROW = 0
    const val HAND = 1
    const val TEXT = 2
    const val CROSSHAIR = 3
    const val RESIZE_LEFT_RIGHT = 4
    const val RESIZE_UP_DOWN = 5
}

/**
 * How many things a screen may say it has.
 *
 * Enough for a screen and not for a document. A list of ten thousand rows is windowed
 * before it reaches the scene, so what is here is what is on screen.
 */

private const val ZERO: Byte = 0
private const val TEXT_OFFSET = 28
private const val TEXT_BYTES = 96
// The int64 after the text, aligned to 8: 28 + 96 is 124, padded to 128.
private const val TIME_OFFSET = 128
private const val EVENT_STRUCT_BYTES = 136

/**
 * Opens a window, or null where this machine has no Metal device.
 *
 * Null rather than an exception: a machine without Metal is not a mistake in this code,
 * and the caller has an older path it can take instead.
 */
fun openNativeWindow(title: String, width: Int, height: Int): NativeWindow? {
    val holder = CTypeConversion.toCString(title)
    try {
        // Four pointers, in the order the C struct declares them.
        val out = StackValue.get<Pointer>(WINDOW_STRUCT_BYTES)
        val status = openWindow(holder.get(), width, height, out)
        if (status == 1 || status == 2) {
            return null
        }
        check(status == 0) { "AppKit could not register the process for mouse input ($status)" }
        val opened = NativeWindow(
            window = out.readWord<Pointer>(0).rawValue(),
            view = out.readWord<Pointer>(8).rawValue(),
            device = out.readWord<Pointer>(16).rawValue(),
            queue = out.readWord<Pointer>(24).rawValue(),
            layer = out.readWord<Pointer>(32).rawValue(),
        )
        NativeWindow.openWindow = opened
        return opened
    } finally {
        holder.close()
    }
}

private const val WINDOW_STRUCT_BYTES = 40

/**
 * Gives the window an address to ask for a frame at, and takes it away again.
 *
 * The thread goes with the address because an entry point of this image cannot be called
 * without being told which thread of which isolate is calling. Written out at the call
 * because native-image accepts a word value in straight-line code inside one method only.
 * The address is [AppKitUpcalls.DRAW_FRAME], resolved while the image is built.
 */
fun registerFrameCallback() =
    setAppKitDrawCallback(AppKitUpcalls.DRAW_FRAME.functionPointer, org.graalvm.nativeimage.CurrentIsolate.getCurrentThread())

fun forgetFrameCallback() = setAppKitDrawCallback(
    WordFactory.nullPointer<CFunctionPointer>(),
    WordFactory.nullPointer<IsolateThread>(),
)

@CFunction("dxc_native_set_title")
private external fun nativeSetTitle(window: Pointer?, title: CCharPointer?)

@CFunction("dxc_native_set_min_size")
private external fun nativeSetMinSize(window: Pointer?, width: Int, height: Int)

@CFunction("dxc_native_set_visibility")
private external fun nativeSetVisibility(window: Pointer?, visibility: Int)

@CFunction("dxc_native_set_appearance")
private external fun nativeSetAppearance(window: Pointer?, scheme: Int)

@CFunction("dxc_native_system_dark")
private external fun nativeSystemDark(): Int

@CFunction("dxc_native_double_click_millis")
private external fun nativeDoubleClickMillis(): Long

@CFunction("dxc_native_set_ime_spot")
private external fun nativeSetImeSpot(x: Float, y: Float)

@CFunction("dxc_native_set_field_text")
private external fun nativeSetFieldText(
    text: CCharPointer?,
    length: Int,
    offset: Int,
    selectionStart: Int,
    selectionEnd: Int,
    markedAt: Int,
)

@CFunction("dxc_native_ime_reset")
private external fun nativeImeReset(out: CCharPointer?, capacity: Int): Int

@CFunction("dxc_native_popup_menu")
private external fun nativePopupMenu(
    view: Pointer?,
    lines: CCharPointer?,
    icons: CCharPointer?,
    iconSizes: CIntPointer?,
    iconCount: Int,
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    rtl: Int,
    out: CCharPointer?,
    capacity: Int,
): Int

@CFunction("dxc_native_popup_menu_close")
private external fun nativePopupMenuClose()

@CFunction("dxc_native_context_menu")
private external fun nativeContextMenu(view: Pointer?, items: CCharPointer?): Int

@CFunction("dxc_native_set_text_menu")
private external fun nativeSetTextMenu(spec: CCharPointer?)

@CFunction("dxc_native_set_secure_text_input")
private external fun nativeSetSecureTextInput(on: Int)

/** Puts a title on the window. */
fun NativeWindow.setTitle(title: String) {
    val holder = CTypeConversion.toCString(title)
    try {
        nativeSetTitle(WordFactory.pointer(window), holder.get())
    } finally {
        holder.close()
    }
}

/** Changes the smallest content size, in points. */
fun NativeWindow.setMinimumSize(width: Int, height: Int) =
    nativeSetMinSize(WordFactory.pointer(window), width, height)

/** Zero hides, one shows, two minimizes, three enters full screen. */
fun NativeWindow.setVisibilityCode(code: Int) =
    nativeSetVisibility(WordFactory.pointer(window), code)

/** One is light, two is dark, anything else (zero, three) follows the system. */
fun NativeWindow.setAppearanceCode(code: Int) =
    nativeSetAppearance(WordFactory.pointer(window), code)

/** True when the system is set to dark appearance. */
fun isSystemDark(): Boolean = nativeSystemDark() != 0

/** The system's double-click interval in milliseconds, `NSEvent.doubleClickInterval`. */
fun systemDoubleClickMillis(): Long = nativeDoubleClickMillis()

/** Tells the input method where the caret is, in points from the top left of the view. */
fun setNativeImeSpot(x: Float, y: Float) = nativeSetImeSpot(x, y)

/** Hands the window the focused field's text near its caret, or null for none; see `WindowPlatform.setFieldText`. */
fun setNativeFieldText(field: FieldText?) {
    if (field == null) {
        nativeSetFieldText(WordFactory.nullPointer(), 0, 0, 0, 0, -1)
        return
    }
    val bytes = field.text.toByteArray(Charsets.UTF_8)
    // By length and not by a closing zero: a field may hold one.
    val holder = CTypeConversion.toCBytes(bytes)
    try {
        nativeSetFieldText(
            holder.get(), bytes.size, field.offset, field.selectionStart, field.selectionEnd, field.compositionStart,
        )
    } finally {
        holder.close()
    }
}

/**
 * Makes the input method let go of what it is composing, sending nothing. What it held is
 * not asked for: the caller has kept the text already.
 */
fun endNativeComposition() {
    nativeImeReset(WordFactory.nullPointer(), 0)
}

/**
 * Whether the focused field is masked (#416): secure event input, the input method held to
 * ASCII-capable sources and Edit > Cut and Copy disabled while it is.
 */
fun setNativeSecureTextInput(masked: Boolean) = nativeSetSecureTextInput(if (masked) 1 else 0)

/**
 * Shows a context menu at the pointer and answers with the id chosen, or -1.
 *
 * [packed] is one line per entry: id, enabled, separator after, label, separated by tabs.
 */
fun NativeWindow.showContextMenu(packed: String): Int {
    val holder = CTypeConversion.toCString(packed)
    try {
        return nativeContextMenu(WordFactory.pointer(view), holder.get())
    } finally {
        holder.close()
    }
}

/**
 * Describes the text edit menu the window puts up itself on a right click, in the form
 * [showContextMenu] takes, or removes it when [packed] is null.
 *
 * The entry the reader picks comes back as an event of kind `WindowEvent.MENU_COMMAND`.
 */
fun setTextMenu(packed: String?) {
    if (packed == null) {
        nativeSetTextMenu(WordFactory.nullPointer<CCharPointer>())
        return
    }
    val holder = CTypeConversion.toCString(packed)
    try {
        nativeSetTextMenu(holder.get())
    } finally {
        holder.close()
    }
}

/**
 * Puts an entry menu up as the system's own (compose-rust FR-33.2) under [anchor] and answers
 * when it closes: the chosen item's path, or null for a menu closed with nothing chosen. The
 * same menu the Kotlin/Native window builds (MacosPopupMenu), from common's lines.
 */
fun NativeWindow.showPopupMenu(
    entries: List<org.thisisthepy.compose.window.PopupMenuEntry>,
    anchor: org.thisisthepy.compose.window.PopupMenuAnchor,
): List<Int>? {
    val lines = org.thisisthepy.compose.window.encodePopupMenu(entries)
    val pixels = ByteArray(lines.icons.sumOf { it.rgba.size }.coerceAtLeast(1))
    var at = 0
    for (icon in lines.icons) {
        icon.rgba.copyInto(pixels, at)
        at += icon.rgba.size
    }
    val sizes = UnmanagedMemory.malloc<CIntPointer>(8 * lines.icons.size.coerceAtLeast(1))
    lines.icons.forEachIndexed { index, icon ->
        sizes.write(index * 2, icon.width)
        sizes.write(index * 2 + 1, icon.height)
    }
    val text = CTypeConversion.toCString(lines.text)
    val icons = CTypeConversion.toCBytes(pixels)
    val capacity = 1024
    val out = UnmanagedMemory.malloc<CCharPointer>(capacity)
    try {
        val length = nativePopupMenu(
            WordFactory.pointer(view), text.get(), icons.get(), sizes, lines.icons.size,
            anchor.x, anchor.y, anchor.width, anchor.height, if (anchor.rightToLeft) 1 else 0, out, capacity,
        )
        if (length <= 0) return null
        val bytes = ByteArray(length)
        CTypeConversion.asByteBuffer(out, length).get(bytes)
        return org.thisisthepy.compose.window.decodePopupMenuPath(String(bytes, Charsets.UTF_8))
    } finally {
        UnmanagedMemory.free(out)
        UnmanagedMemory.free(sizes)
        icons.close()
        text.close()
    }
}

/** Takes an open entry menu down from the application's side; [showPopupMenu] then answers null. */
fun closePopupMenu() = nativePopupMenuClose()
