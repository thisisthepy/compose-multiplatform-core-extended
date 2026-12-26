package org.thisisthepy.compose.window.macos

import org.thisisthepy.compose.window.AppKitCursor
import platform.AppKit.NSCursor

/** The `NSCursor` an [AppKitCursor] names, or null for [AppKitCursor.Hidden]. */
internal fun nsCursorOf(cursor: AppKitCursor): NSCursor? = when (cursor) {
    AppKitCursor.Arrow -> NSCursor.arrowCursor
    AppKitCursor.PointingHand -> NSCursor.pointingHandCursor
    AppKitCursor.IBeam -> NSCursor.IBeamCursor
    AppKitCursor.IBeamVertical -> NSCursor.IBeamCursorForVerticalLayout
    AppKitCursor.Crosshair -> NSCursor.crosshairCursor
    AppKitCursor.OpenHand -> NSCursor.openHandCursor
    AppKitCursor.ClosedHand -> NSCursor.closedHandCursor
    AppKitCursor.OperationNotAllowed -> NSCursor.operationNotAllowedCursor
    AppKitCursor.ContextualMenu -> NSCursor.contextualMenuCursor
    AppKitCursor.DragCopy -> NSCursor.dragCopyCursor
    AppKitCursor.DragLink -> NSCursor.dragLinkCursor
    AppKitCursor.ResizeLeftRight -> NSCursor.resizeLeftRightCursor
    AppKitCursor.ResizeUpDown -> NSCursor.resizeUpDownCursor
    AppKitCursor.ResizeLeft -> NSCursor.resizeLeftCursor
    AppKitCursor.ResizeRight -> NSCursor.resizeRightCursor
    AppKitCursor.ResizeUp -> NSCursor.resizeUpCursor
    AppKitCursor.ResizeDown -> NSCursor.resizeDownCursor
    AppKitCursor.Hidden -> null
}

/**
 * Whether this process hid the pointer. `[NSCursor hide]` is counted, so it is called once per
 * hiding and undone once by the next cursor that shows. Main thread only, as the cursor is.
 */
internal var appKitCursorHidden = false
    private set

/** Sets the pointer to the `NSCursor` [cursor] names, or hides it for [AppKitCursor.Hidden]. */
internal fun setAppKitCursor(cursor: AppKitCursor) {
    val named = nsCursorOf(cursor)
    if (named == null) {
        if (!appKitCursorHidden) {
            NSCursor.hide()
            appKitCursorHidden = true
        }
        return
    }
    if (appKitCursorHidden) {
        NSCursor.unhide()
        appKitCursorHidden = false
    }
    named.set()
}
