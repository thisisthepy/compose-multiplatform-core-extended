package org.thisisthepy.compose.window.windows

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * How the Kotlin/Native Windows surface picks where a frame is drawn (#343): on the GPU over the
 * swapchain buffer, on the CPU into the window's bitmap while the window asks for a resize
 * frame, or not at all; and the swapchain format Skia is told it draws into.
 *
 * Pure decisions, so this runs without a window and without the window's C linked. The scene
 * drawn on a real window is the windows job's run of the published module (docs/native-windows.md).
 */
class Win32WindowSurfaceTest {
    @Test
    fun a_frame_is_on_the_gpu_unless_the_window_asks_for_the_cpu() {
        assertEquals(Win32FrameRoute.GPU, Win32FrameRoute.choose(800, 600, rasterWanted = false, rasterWidth = -1, rasterHeight = -1))
    }

    @Test
    fun a_resize_frame_is_on_the_cpu_when_the_bitmap_holds_the_size_asked_for() {
        assertEquals(Win32FrameRoute.RASTER, Win32FrameRoute.choose(800, 600, rasterWanted = true, rasterWidth = 800, rasterHeight = 600))
        assertEquals(Win32FrameRoute.RASTER, Win32FrameRoute.choose(800, 600, rasterWanted = true, rasterWidth = 1024, rasterHeight = 768))
    }

    @Test
    fun no_frame_rather_than_one_at_the_wrong_size() {
        assertEquals(Win32FrameRoute.NONE, Win32FrameRoute.choose(800, 600, rasterWanted = true, rasterWidth = 799, rasterHeight = 600))
        assertEquals(Win32FrameRoute.NONE, Win32FrameRoute.choose(800, 600, rasterWanted = true, rasterWidth = 800, rasterHeight = 599))
        // The window wanted the CPU and handed out no bitmap.
        assertEquals(Win32FrameRoute.NONE, Win32FrameRoute.choose(800, 600, rasterWanted = true, rasterWidth = -1, rasterHeight = -1))
    }

    @Test
    fun no_frame_for_an_empty_size() {
        assertEquals(Win32FrameRoute.NONE, Win32FrameRoute.choose(0, 600, rasterWanted = false, rasterWidth = -1, rasterHeight = -1))
        assertEquals(Win32FrameRoute.NONE, Win32FrameRoute.choose(800, 0, rasterWanted = true, rasterWidth = 800, rasterHeight = 600))
    }

    @Test
    fun skia_is_told_the_swapchain_format() {
        // DXGI_FORMAT_B8G8R8A8_UNORM, DXC_SWAPCHAIN_FORMAT in windows-shared/c/win32_window.c.
        assertEquals(87, SWAPCHAIN_DXGI_FORMAT)
    }
}
