@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package org.thisisthepy.compose.window.windows

import androidx.compose.runtime.Composable
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.staticCFunction
import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.PixelGeometry
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import org.jetbrains.skia.SurfaceProps
import org.thisisthepy.compose.window.WindowConfig
import org.thisisthepy.compose.window.WindowPlatform
import org.thisisthepy.compose.window.scene.FrameTarget
import org.thisisthepy.compose.window.scene.WindowSurface
import org.thisisthepy.compose.window.scene.runComposeWindow

/** DXGI_FORMAT_B8G8R8A8_UNORM, the swapchain's format (DXC_SWAPCHAIN_FORMAT in c/win32_window.c). */
internal const val SWAPCHAIN_DXGI_FORMAT: Int = 87

/** Where one frame is drawn. */
internal enum class Win32FrameRoute {
    /** Over the swapchain buffer, with Direct3D 12. */
    GPU,

    /** Into the window's bitmap, on the CPU, from inside a resize. */
    RASTER,

    /** Not at all: the host skips the frame. */
    NONE;

    companion object {
        /**
         * The route for a frame [width] by [height]. [rasterWidth] and [rasterHeight] are the
         * bitmap the window handed out while it wants the CPU ([rasterWanted]), -1 when it handed
         * out none. A bitmap smaller than the frame gives no frame rather than one at the wrong
         * size, which the host's present log would count as mismatched.
         */
        fun choose(width: Int, height: Int, rasterWanted: Boolean, rasterWidth: Int, rasterHeight: Int): Win32FrameRoute = when {
            width <= 0 || height <= 0 -> NONE
            !rasterWanted -> GPU
            rasterWidth < width || rasterHeight < height -> NONE
            else -> RASTER
        }
    }
}

/**
 * Where a scene hosted by `ComposeWindowHost` draws on the Kotlin/Native Windows window: Skia
 * over the Direct3D 12 swapchain of the window `windows-shared` opened.
 *
 * Pass it as `surfaceFor` to `runComposeWindow` or `ComposeWindowHost`, as `macosWindowSurface`
 * and `x11WindowSurface` are passed. Null for a platform that is not an opened
 * [Win32WindowPlatform].
 */
fun windowsWindowSurface(platform: WindowPlatform): WindowSurface? {
    val window = (platform as? Win32WindowPlatform)?.nativeWindow ?: return null
    return Win32D3DWindowSurface(window)
}

/**
 * Opens a Windows window, hosts [content] via `ComposeWindowHost`, and runs it until it closes,
 * as `runMacosWindow` does on macOS. False where the window could not be opened (no Direct3D 12
 * adapter).
 */
fun runWindowsWindow(
    config: WindowConfig,
    padContentForCaption: Boolean = false,
    content: @Composable () -> Unit,
): Boolean = runComposeWindow(
    Win32System.windows.newPlatform(),
    config,
    ::windowsWindowSurface,
    padContentForCaption,
    content,
)

/**
 * Skia over [window]'s swapchain, and over the window's bitmap for a frame drawn from inside a
 * resize ([Win32Loop.rasterFrameWanted]).
 */
class Win32D3DWindowSurface(private val window: Win32NativeWindow) : WindowSurface {
    private val context = DirectContext.makeDirect3D(window.adapter.rawValue, window.device.rawValue, window.queue.rawValue)

    /** What the window's draw callback reaches, as it cannot capture: this surface's painter. */
    private var painter: (() -> Boolean)? = null
    private var self: StableRef<Win32D3DWindowSurface>? = null

    override fun begin(width: Int, height: Int): FrameTarget? {
        if (Win32Loop.rasterFrameWanted) {
            val raster = Win32Loop.beginRasterFrame()
            return when (Win32FrameRoute.choose(width, height, true, raster?.width ?: -1, raster?.height ?: -1)) {
                Win32FrameRoute.RASTER -> rasterFrame(raster!!, width, height)
                else -> null
            }
        }
        if (Win32FrameRoute.choose(width, height, false, -1, -1) != Win32FrameRoute.GPU) return null
        val buffer = window.beginFrame() ?: return null
        val target = BackendRenderTarget.makeDirect3D(width, height, buffer.rawValue, SWAPCHAIN_DXGI_FORMAT, 1, 1)
        val surface = Surface.makeFromBackendRenderTarget(
            context,
            target,
            SurfaceOrigin.TOP_LEFT,
            SurfaceColorFormat.BGRA_8888,
            ColorSpace.sRGB,
            SurfaceProps(PixelGeometry.RGB_H),
        )
        if (surface == null) {
            target.close()
            return null
        }
        return object : FrameTarget {
            override val surface: Surface = surface
            override fun close() {
                surface.close()
                target.close()
                // The host has flushed and submitted the frame; this hands it to the swapchain.
                window.endFrame()
            }
        }
    }

    private fun rasterFrame(raster: RasterTarget, width: Int, height: Int): FrameTarget? {
        val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL, ColorSpace.sRGB)
        val surface = Surface.makeRasterDirect(info, raster.pixels.rawValue, raster.rowBytes) ?: return null
        return object : FrameTarget {
            override val surface: Surface = surface
            override fun close() {
                surface.close()
                Win32Loop.endRasterFrame()
            }
        }
    }

    override fun setResizePainter(paint: (() -> Boolean)?) {
        painter = paint
        if (paint == null) {
            Win32Loop.setDrawCallback(null)
            self?.dispose()
            self = null
            return
        }
        val ref = self ?: StableRef.create(this).also { self = it }
        Win32Loop.setDrawCallback(staticCFunction(::drawFromResize), ref.asCPointer())
    }

    internal fun paintFromResize() {
        painter?.invoke()
    }

    override fun close() {
        setResizePainter(null)
        context.close()
    }
}

/** The window's draw callback: the surface given as its context draws the resize frame. */
private fun drawFromResize(context: COpaquePointer?) {
    context?.asStableRef<Win32D3DWindowSurface>()?.get()?.paintFromResize()
}
