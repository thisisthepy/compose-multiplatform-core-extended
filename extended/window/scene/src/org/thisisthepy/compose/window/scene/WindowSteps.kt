package org.thisisthepy.compose.window.scene

import kotlin.jvm.JvmField

/**
 * What a window goes through until its first frame is on the screen, in the order it happens.
 * From [DrawableTaken] on, every later frame goes through the same steps again.
 *
 * The first three and [WindowMade], [WindowShown], [DrawableTaken] and [Scheduled] are reported by
 * the Kotlin/Native macOS window; the others by [ComposeWindowHost], so on every platform.
 */
enum class WindowStep {
    /** The system's GPU device was found. */
    GpuDevice,

    /** The device gave a command queue. */
    GpuQueue,

    /** Skia made its context on the device. */
    GpuContext,

    /** The system's window object was made. */
    WindowMade,

    /** The window was set up and ordered onto the screen. */
    WindowShown,

    /** The platform opened, with the window's size, scale, theme and caption read. */
    PlatformOpened,

    /** The scene was made, with nothing in it. */
    SceneMade,

    /** The scene was given its content. */
    ContentSet,

    /** The layer gave the frame a drawable. */
    DrawableTaken,

    /** The scene composed, laid out and recorded its drawing. */
    SceneDrawn,

    /** Skia turned the recorded drawing into GPU commands, making the pipelines it lacked. */
    Flushed,

    /** The commands were submitted and the GPU finished them. */
    GpuFinished,

    /** The command buffer that orders the present was scheduled. */
    Scheduled,

    /** The frame was handed to the display. */
    Presented,
}

/**
 * Where a window reports the [WindowStep] it has just finished. One listener for every window: the
 * first steps happen while the window is being constructed, before anyone has a reference to it.
 * With no listener, a step costs the read of one field.
 */
object WindowSteps {
    /** Set and called on the thread that owns the windows. */
    @JvmField
    var listener: ((WindowStep) -> Unit)? = null

    /** Called by a window when it has finished [step]. */
    fun finished(step: WindowStep) {
        listener?.invoke(step)
    }
}
