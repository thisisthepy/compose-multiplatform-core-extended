package org.thisisthepy.compose.window.macos

/** What a double click on a title bar does, which the user chooses in System Settings. */
internal enum class TitleBarDoubleClick { Zoom, Minimize, Nothing }

/**
 * The answer for [setting], the value of `AppleActionOnDoubleClick` in the user's defaults.
 *
 * The system writes `Minimize` and `None` for those two choices. It writes nothing until the
 * user changes the setting, and its other values all name a way of making the window larger,
 * so everything else is the zoom, which is also what the system does with no value.
 */
internal fun titleBarDoubleClick(setting: String?): TitleBarDoubleClick = when (setting) {
    "Minimize" -> TitleBarDoubleClick.Minimize
    "None" -> TitleBarDoubleClick.Nothing
    else -> TitleBarDoubleClick.Zoom
}

/**
 * Where a window whose frame starts at [origin] starts once it has followed the pointer from
 * [press] to [pointer]. All three are screen points in AppKit's numbering, so the same
 * distance is added on both axes.
 */
internal fun originAfterTravel(
    origin: Pair<Double, Double>,
    press: Pair<Double, Double>,
    pointer: Pair<Double, Double>,
): Pair<Double, Double> = (origin.first + pointer.first - press.first) to (origin.second + pointer.second - press.second)
