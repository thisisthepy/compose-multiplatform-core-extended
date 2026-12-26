package org.thisisthepy.compose.window.macos

import kotlinx.cinterop.objcPtr
import org.thisisthepy.compose.window.AppKitCursor
import org.thisisthepy.compose.window.CursorShape
import platform.AppKit.NSCursor
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The pointer by CSS cursor keyword on the Kotlin/Native macOS window (#301): every
 * [AppKitCursor] sets the `NSCursor` it names, and [AppKitCursor.Hidden] hides the pointer.
 */
class AppKitCursorTest {
    @AfterTest
    fun back_to_the_arrow() = setAppKitCursor(AppKitCursor.Arrow)

    // Written out by name rather than read from the code under test. Compared by `objcPtr`: every read
    // of an Objective-C property makes a new Kotlin object for the same `NSCursor`, so `assertSame`
    // fails on the right cursor.
    private fun named(cursor: AppKitCursor): NSCursor? = when (cursor) {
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

    @Test
    fun every_appkit_cursor_sets_the_nscursor_it_names() {
        for (cursor in AppKitCursor.entries) {
            if (cursor == AppKitCursor.Hidden) continue
            setAppKitCursor(cursor)
            assertEquals(named(cursor).objcPtr(), NSCursor.currentCursor.objcPtr(), "$cursor")
            assertFalse(appKitCursorHidden, "$cursor shows the pointer")
        }
    }

    @Test
    fun every_css_keyword_sets_the_nscursor_its_appkit_column_names() {
        for (shape in CursorShape.entries) {
            setAppKitCursor(shape.appKit)
            if (shape == CursorShape.None) {
                assertTrue(appKitCursorHidden, "None hides the pointer")
            } else {
                assertEquals(named(shape.appKit).objcPtr(), NSCursor.currentCursor.objcPtr(), "$shape")
                assertFalse(appKitCursorHidden, "$shape shows the pointer")
            }
        }
    }

    @Test
    fun hidden_hides_once_and_the_next_cursor_shows_the_pointer_again() {
        setAppKitCursor(AppKitCursor.Hidden)
        assertTrue(appKitCursorHidden)
        // A second hide is not counted again, so one show undoes it.
        setAppKitCursor(AppKitCursor.Hidden)
        setAppKitCursor(AppKitCursor.DragLink)
        assertFalse(appKitCursorHidden)
        assertEquals(NSCursor.dragLinkCursor, NSCursor.currentCursor)
    }
}
