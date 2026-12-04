package org.thisisthepy.compose.window.windows

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.value
import org.thisisthepy.compose.window.AccessibleAction
import org.thisisthepy.compose.window.AccessibleElement
import org.thisisthepy.compose.window.TextScale
import org.thisisthepy.compose.window.Win32Chrome
import org.thisisthepy.compose.window.CursorShape
import org.thisisthepy.compose.window.InternalWindowApi
import org.thisisthepy.compose.window.NativeViewSlots
import org.thisisthepy.compose.window.NativeViews
import org.thisisthepy.compose.window.WindowConfig
import org.thisisthepy.compose.window.WindowEvent
import org.thisisthepy.compose.window.WindowMeasurement
import org.thisisthepy.compose.window.windows.c.dxc_element
import org.thisisthepy.compose.window.windows.c.dxc_event
import org.thisisthepy.compose.window.windows.c.dxc_native_debug_hit_test
import org.thisisthepy.compose.window.windows.c.dxc_native_dropped_paths
import org.thisisthepy.compose.window.windows.c.dxc_native_debug_resize
import org.thisisthepy.compose.window.windows.c.dxc_native_frame_begin
import org.thisisthepy.compose.window.windows.c.dxc_native_frame_end
import org.thisisthepy.compose.window.windows.c.dxc_native_frame_mode
import org.thisisthepy.compose.window.windows.c.dxc_native_poll_event
import org.thisisthepy.compose.window.windows.c.dxc_native_pump
import org.thisisthepy.compose.window.windows.c.dxc_native_raster_begin
import org.thisisthepy.compose.window.windows.c.dxc_native_raster_end
import org.thisisthepy.compose.window.windows.c.dxc_native_report_metrics
import org.thisisthepy.compose.window.windows.c.dxc_native_set_accessibility
import org.thisisthepy.compose.window.windows.c.dxc_native_set_cursor
import org.thisisthepy.compose.window.windows.c.dxc_native_set_cursor_id
import org.thisisthepy.compose.window.windows.c.dxc_native_set_draw_callback
import org.thisisthepy.compose.window.windows.c.dxc_native_set_raster_resize
import org.thisisthepy.compose.window.windows.c.dxc_native_take_accessibility_argument
import org.thisisthepy.compose.window.windows.c.dxc_native_text_scale_percent
import org.thisisthepy.compose.window.windows.c.dxc_native_window
import org.thisisthepy.compose.window.windows.c.dxc_native_window_action
import org.thisisthepy.compose.window.windows.c.dxc_native_window_begin_drag
import org.thisisthepy.compose.window.windows.c.dxc_native_window_configure_app_caption
import org.thisisthepy.compose.window.windows.c.dxc_native_window_configure_caption_height
import org.thisisthepy.compose.window.windows.c.dxc_native_window_is_zoomed
import org.thisisthepy.compose.window.windows.c.dxc_native_window_closed
import org.thisisthepy.compose.window.windows.c.dxc_native_window_configure
import org.thisisthepy.compose.window.windows.c.dxc_native_window_configure_position
import org.thisisthepy.compose.window.windows.c.dxc_native_window_set_close_deferred
import org.thisisthepy.compose.window.windows.c.dxc_native_window_open
import org.thisisthepy.compose.window.windows.c.dxc_native_window_size

/**
 * A Win32 window with a Direct3D 12 swapchain in it and no toolkit in between, opened by the
 * shared C (`c/win32_window.c`).
 *
 * The C side owns the window, the device, the queue and the swapchain; translates messages
 * into [WindowEvent]s; composes text through IMM32; and answers UI Automation from the tree
 * handed to [setAccessibility]. What draws is the application's: it takes a frame from
 * [beginFrame] and gives it back with [endFrame].
 *
 * While the reader drags an edge, Windows runs a loop of its own and the application's loop
 * gets no turn until the drag ends. The C side then calls the function given to
 * [Win32Loop.setDrawCallback] from inside the resize, and asks for that frame on the CPU
 * ([Win32Loop.rasterFrameWanted], [Win32Loop.beginRasterFrame]): it copies those pixels into
 * the window before the resize returns, with the swapchain's child window hidden and nothing
 * presented while the size changes.
 */
class Win32NativeWindow private constructor(
    /** The HWND. */
    val window: COpaquePointer,
    /** The ID3D12Device. */
    val device: COpaquePointer,
    /** The ID3D12CommandQueue the swapchain presents on. */
    val queue: COpaquePointer,
    /** The IDXGIAdapter1 the device was made on. */
    val adapter: COpaquePointer,
    /** The IDXGISwapChain3. */
    val swapchain: COpaquePointer,
) {

    /** The client area in pixels, and how many pixels a point is on the window's monitor. */
    fun measure(): WindowMeasurement = memScoped {
        val width = alloc<IntVar>()
        val height = alloc<IntVar>()
        val scale = alloc<FloatVar>()
        dxc_native_window_size(window, width.ptr, height.ptr, scale.ptr)
        WindowMeasurement(width.value, height.value, scale.value)
    }

    /**
     * The swapchain buffer to draw the next frame into, as an ID3D12Resource, already moved to
     * the render target state.
     *
     * Null where there is nothing to draw into: a minimised window answers that for as long as
     * it stays down, and a swapchain that could not be made to fit a new size answers it once.
     * Measure after this call, not before it: this is where a swapchain waiting to be refitted
     * is refitted.
     */
    fun beginFrame(): COpaquePointer? = memScoped {
        val out = alloc<COpaquePointerVar>()
        if (dxc_native_frame_begin(swapchain, out.ptr) != 0) return null
        out.value
    }

    /** Presents the frame [beginFrame] handed out. Waits for the screen. */
    fun endFrame() = dxc_native_frame_end(queue)

    /** The accessibility tree UI Automation answers from, at most [Win32Records.MAX_ELEMENTS]. */
    fun setAccessibility(elements: List<AccessibleElement>) {
        val capped = if (elements.size > Win32Records.MAX_ELEMENTS) {
            elements.take(Win32Records.MAX_ELEMENTS)
        } else {
            elements
        }
        memScoped {
            val records = allocArray<dxc_element>(Win32Records.MAX_ELEMENTS)
            for ((index, element) in capped.withIndex()) Win32Records.writeElement(element, records[index])
            dxc_native_set_accessibility(records, capped.size, window)
        }
    }

    /**
     * Resizes the window in [steps] steps through the same messages a drag of its edge sends,
     * for measuring and checking a resize without a person. [pauseMicros] waits between steps.
     */
    fun debugResize(fromWidth: Int, fromHeight: Int, toWidth: Int, toHeight: Int, steps: Int, pauseMicros: Int = 0) =
        dxc_native_debug_resize(window, null, fromWidth, fromHeight, toWidth, toHeight, steps, pauseMicros)

    /** Prints what Windows answers to a hit test where a reader would press, against what this caption should answer. */
    fun debugHitTest() = dxc_native_debug_hit_test(window)

    /**
     * The platform views placed in this window, such as a web view's host window the caller
     * made against [window]. Every call names this window, so none needs it selected.
     */
    @OptIn(InternalWindowApi::class)
    val nativeViews: NativeViews get() = viewSlots

    @OptIn(InternalWindowApi::class)
    private val viewSlots by lazy { NativeViewSlots(Win32CNativeViewsBackend(window)) }

    /** Detaches every native view, as the window is about to be destroyed. */
    @OptIn(InternalWindowApi::class)
    internal fun detachNativeViews() = viewSlots.detachAll()

    companion object {
        /**
         * How the next window opens. Called before [open]. `backdrop` is the system material
         * behind the window, 0 for none.
         */
        fun configure(
            resizable: Boolean = true,
            minWidth: Int = 0,
            minHeight: Int = 0,
            systemChrome: Boolean = true,
            backdrop: Int = 0,
        ) = dxc_native_window_configure(
            if (resizable) 1 else 0,
            minWidth,
            minHeight,
            if (systemChrome) 1 else 0,
            backdrop,
        )

        /**
         * Whether the application owns the caption strip of the next window (`Chrome::FullSize`
         * in compose-rust). Its empty part is then client area: the application's own buttons
         * and fields in it take their presses, and the scene moves the window from it with
         * [beginDrag]. Called after [configure], which sets it back to false for each window.
         */
        fun appCaption(enabled: Boolean) = dxc_native_window_configure_app_caption(if (enabled) 1 else 0)

        /**
         * How tall the next window's caption strip is, in points (FR-19.7): the height the
         * scene draws its caption at, so the system's hit test answers for the same strip.
         * 0 is the platform's 32. Called after [configure], which sets it back to 0.
         */
        fun captionHeight(points: Int) = dxc_native_window_configure_caption_height(points)

        /**
         * Hands the press the scene holds to the system's move loop ([edge] 0), or its resize
         * loop from an edge (1 left, 2 right, 3 top, 4 bottom, 5 to 8 the corners from top
         * left), so the window moves or resizes, snaps and crosses monitors as any window does.
         * Called from a press that is still down: in a strip the application owns, or on a
         * node it made a drag region.
         */
        fun beginDrag(edge: Int = 0) = dxc_native_window_begin_drag(edge)

        /**
         * Opens the window [config] describes, at its position when it names one, and holds
         * the system's requests to close it for [Win32Windows] to put to the application.
         *
         * Under [org.thisisthepy.compose.window.WindowChrome.Modern] the caption strip is the
         * content's and the scene draws the buttons in it; under System the window keeps the
         * system's caption ([Win32Chrome]). Sizes and the position are in points.
         */
        fun open(config: WindowConfig): Win32NativeWindow? {
            configure(
                resizable = config.resizable,
                minWidth = config.minWidth,
                minHeight = config.minHeight,
                systemChrome = Win32Chrome.systemCaption(config),
            )
            captionHeight(Win32Chrome.captionHeightDip(config))
            val x = config.x
            val y = config.y
            if (x != null && y != null) {
                dxc_native_window_configure_position(1, x, y)
            } else {
                dxc_native_window_configure_position(0, 0, 0)
            }
            val opened = open(config.title, config.width, config.height) ?: return null
            // The window just opened is the selected one.
            dxc_native_window_set_close_deferred(1)
            return opened
        }

        /**
         * Opens the window on this thread, which is then the thread its messages arrive on.
         *
         * Null where no Direct3D 12 device can be made, not even on WARP, which the window takes
         * on its own where there is no hardware adapter: that is not a mistake in the caller.
         */
        fun open(title: String, width: Int, height: Int): Win32NativeWindow? = memScoped {
            val out = alloc<dxc_native_window>()
            if (dxc_native_window_open(title, width, height, out.ptr) != 0) return null
            Win32NativeWindow(
                window = out.window ?: return null,
                device = out.device ?: return null,
                queue = out.queue ?: return null,
                adapter = out.adapter ?: return null,
                swapchain = out.swapchain ?: return null,
            )
        }
    }
}

/** Pixels the C side hands out for a frame drawn on the CPU: BGRA, top row first. */
class RasterTarget(val pixels: COpaquePointer, val rowBytes: Int, val width: Int, val height: Int)

/** What belongs to the thread that opened the window rather than to one window. */
object Win32Loop {

    /**
     * What the C side calls to have a frame drawn from inside a resize. It cannot capture
     * anything, so it is a `staticCFunction` that finds the window itself. Null stops the
     * calls; set it to null before closing what it draws.
     */
    fun setDrawCallback(callback: CPointer<CFunction<(COpaquePointer?) -> Unit>>?, context: COpaquePointer? = null) =
        dxc_native_set_draw_callback(callback, context)

    /** Dispatches the window's messages, waiting up to [seconds] for the first one. */
    fun pump(seconds: Double) = dxc_native_pump(seconds)

    /**
     * Delivers the result of every file dialog that has ended ([WindowsFileDialogs]) on this
     * thread. Call it after [pump], which a dialog that ends wakes.
     */
    fun deliverFileDialogs() = Win32System.windows.fileDialogs.deliver()

    /** True once the window has been closed. */
    val closed: Boolean get() = dxc_native_window_closed() != 0

    /** Everything the window heard since the last call, in order. */
    fun drainEvents(): List<WindowEvent> {
        val events = ArrayList<WindowEvent>()
        memScoped {
            val record = alloc<dxc_event>()
            while (dxc_native_poll_event(record.ptr) != 0) {
                val event = Win32Records.readEvent(record)
                // The record's text field is 96 bytes, too small for a list of paths, so the
                // drop is read from its own buffer. The window reports it like the macOS and
                // Linux windows do: the paths in `text`, NUL between them.
                events.add(
                    when {
                        event.kind == WindowEvent.FILES_DROPPED -> event.copy(text = readDroppedPaths())
                        // A reader's new value is kept beside the event, since it can be longer
                        // than the event's text, and is read here in the same order.
                        event.kind == WindowEvent.ACCESSIBILITY_ACTION &&
                            event.codePoint == AccessibleAction.SET_VALUE -> event.copy(text = takeAccessibilityArgument())
                        else -> event
                    },
                )
            }
        }
        return events
    }

    /** The operating system's text size as a multiplier, 1 when unchanged. */
    fun textScale(): Float = TextScale.fromWindowsPercent(dxc_native_text_scale_percent())

    /** The paths of the files last dragged over the window, NUL between them. Empty when none. */
    fun readDroppedPaths(): String = memScoped {
        val buffer = allocArray<ByteVar>(DROPPED_PATHS_BYTES)
        val length = dxc_native_dropped_paths(buffer, DROPPED_PATHS_BYTES)
        if (length <= 0) "" else buffer.readBytes(length).decodeToString()
    }

    private const val DROPPED_PATHS_BYTES = 64 * 1024

    /**
     * The new value of the oldest SET_VALUE request a reader made that has not been read, or
     * empty when there is none. Asked once with room for most values and again with the room
     * the window says a longer one needs.
     */
    fun takeAccessibilityArgument(): String = memScoped {
        val first = allocArray<ByteVar>(ARGUMENT_BYTES)
        val length = dxc_native_take_accessibility_argument(first, ARGUMENT_BYTES)
        when {
            length < 0 -> ""
            length <= ARGUMENT_BYTES -> if (length == 0) "" else first.readBytes(length).decodeToString()
            else -> {
                // Nothing was taken; the window said how much room the value needs.
                val room = allocArray<ByteVar>(length)
                val taken = dxc_native_take_accessibility_argument(room, length)
                if (taken <= 0 || taken > length) "" else room.readBytes(taken).decodeToString()
            }
        }
    }

    private const val ARGUMENT_BYTES = 1024

    /** The pointer's shape: [Win32Cursor.ARROW], [Win32Cursor.HAND], [Win32Cursor.TEXT] or [Win32Cursor.CROSSHAIR]. */
    fun setCursor(shape: Int) = dxc_native_set_cursor(shape)

    /**
     * The pointer's shape by its CSS keyword (FR-47.1): the closest system cursor
     * ([CursorShape.win32Idc]), or hidden for [CursorShape.None].
     */
    fun setCursorShape(shape: CursorShape) = dxc_native_set_cursor_id(shape.win32Idc)

    /** What a caption button asks of the window: 0 minimises, 1 maximises or restores, 2 closes. */
    fun action(which: Int) = dxc_native_window_action(which)

    /** True while the window is maximised, for the caption's maximise or restore glyph. */
    fun isZoomed(): Boolean = dxc_native_window_is_zoomed() != 0

    /** Whether frames during a resize are drawn on the CPU (the default) or on the GPU. */
    fun setRasterResize(enabled: Boolean) = dxc_native_set_raster_resize(if (enabled) 1 else 0)

    /** True while the C side wants the frame on the CPU, from [beginRasterFrame]. */
    val rasterFrameWanted: Boolean get() = dxc_native_frame_mode() != 0

    /** The pixels to draw the resize frame into, at the size the window is becoming. */
    fun beginRasterFrame(): RasterTarget? = memScoped {
        val pixels = alloc<COpaquePointerVar>()
        val rowBytes = alloc<IntVar>()
        val width = alloc<IntVar>()
        val height = alloc<IntVar>()
        if (dxc_native_raster_begin(pixels.ptr, rowBytes.ptr, width.ptr, height.ptr) != 0) return null
        RasterTarget(pixels.value ?: return null, rowBytes.value, width.value, height.value)
    }

    /** Copies the pixels [beginRasterFrame] handed out into the window. */
    fun endRasterFrame() = dxc_native_raster_end()

    /** Prints one line of the process's working set, private bytes and video memory under [label], to standard error. */
    fun reportMetrics(label: String) = dxc_native_report_metrics(label)
}

/** The pointer shapes [Win32Loop.setCursor] takes, numbered as the C side numbers them. */
object Win32Cursor {
    const val ARROW: Int = 0
    const val HAND: Int = 1
    const val TEXT: Int = 2
    const val CROSSHAIR: Int = 3
}
