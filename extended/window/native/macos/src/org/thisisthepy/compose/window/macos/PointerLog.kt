package org.thisisthepy.compose.window.macos

import kotlinx.cinterop.toKString
import org.thisisthepy.compose.window.WindowEvent

/**
 * A line per mouse event on standard error, behind `COMPOSE_WINDOW_POINTER_LOG=1`, so that the
 * event AppKit sent and the one the scene was given can be read side by side on the machine that
 * showed the problem. It holds places, buttons and times, and nothing of what is under them.
 */
internal object PointerLog {
    val enabled: Boolean = platform.posix.getenv("COMPOSE_WINDOW_POINTER_LOG")?.toKString() == "1"

    fun line(text: String) {
        platform.posix.fputs("compose window pointer: $text\n", platform.posix.stderr)
    }
}

/**
 * What the log says of one mouse event: AppKit's own type and button, the buttons the system has
 * down now ([systemPressed], which can be later than the event), and what the scene was given.
 * [given] is null for a move that stayed with a native view.
 */
internal fun pointerLogLine(
    seconds: Double,
    window: Long,
    appKitType: Long,
    appKitButton: Long,
    systemPressed: Long,
    given: WindowEvent?,
): String {
    val heard = "t=${WindowEvent.timeFromSeconds(seconds)} window=$window " +
        "nsevent=${appKitName(appKitType)} button=$appKitButton system=${heldNames(systemPressed.toInt())}"
    if (given == null) return "$heard scene=none (over a native view)"
    val kind = when (given.kind) {
        WindowEvent.POINTER_MOVE -> "move"
        WindowEvent.POINTER_DOWN -> "down"
        WindowEvent.POINTER_UP -> "up"
        WindowEvent.POINTER_ENTER -> "enter"
        WindowEvent.POINTER_EXIT -> "exit"
        else -> "kind ${given.kind}"
    }
    val changed = when (given.kind) {
        WindowEvent.POINTER_DOWN, WindowEvent.POINTER_UP -> " changed=${heldNames(given.changedHeldBit)}"
        else -> ""
    }
    return "$heard scene=$kind at=${given.x.toInt()},${given.y.toInt()} held=${heldNames(given.buttons)}$changed"
}

/** The mouse events a window hears, by their `NSEventType`. */
private fun appKitName(type: Long): String = when (type) {
    1L -> "leftDown"
    2L -> "leftUp"
    3L -> "rightDown"
    4L -> "rightUp"
    5L -> "moved"
    6L -> "leftDragged"
    7L -> "rightDragged"
    22L -> "scroll"
    25L -> "otherDown"
    26L -> "otherUp"
    27L -> "otherDragged"
    else -> type.toString()
}

private fun heldNames(held: Int): String = buildList {
    if (held and WindowEvent.PRIMARY_HELD != 0) add("primary")
    if (held and WindowEvent.SECONDARY_HELD != 0) add("secondary")
    if (held and WindowEvent.MIDDLE_HELD != 0) add("middle")
    if (held and WindowEvent.BACK_HELD != 0) add("back")
    if (held and WindowEvent.FORWARD_HELD != 0) add("forward")
}.joinToString("+").ifEmpty { "none" }
