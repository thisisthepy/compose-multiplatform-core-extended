@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package org.thisisthepy.compose.window.scene

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.Surface
import org.thisisthepy.compose.window.ModifierKeys
import org.thisisthepy.compose.window.WindowEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Alt pressed and let go with no pointer move and no focused field reaches what reads
 * `LocalWindowInfo.current.keyboardModifiers` (fork #337, compose-rust #1089): a code editor
 * that is not focused shows its Alt hover and column selection.
 */
class SceneModifiersTest {
    private fun key(kind: Int, keyCode: Int, modifiers: Int) = WindowEvent(kind, 0f, 0f, 0, modifiers, keyCode, 0, "")

    @Test
    fun the_modifier_keys_are_keys_of_their_own() {
        assertEquals(Key.AltLeft, composeKey(ModifierKeys.OPTION))
        assertEquals(Key.AltRight, composeKey(ModifierKeys.RIGHT_OPTION))
        assertEquals(Key.ShiftLeft, composeKey(ModifierKeys.SHIFT))
        assertEquals(Key.ShiftRight, composeKey(ModifierKeys.RIGHT_SHIFT))
        assertEquals(Key.CtrlLeft, composeKey(ModifierKeys.CONTROL))
        assertEquals(Key.CtrlRight, composeKey(ModifierKeys.RIGHT_CONTROL))
        assertEquals(Key.MetaLeft, composeKey(ModifierKeys.COMMAND))
        assertEquals(Key.MetaRight, composeKey(ModifierKeys.RIGHT_COMMAND))
    }

    @Test
    fun alt_alone_reaches_the_window_info_of_a_scene_with_nothing_focused() {
        val modifiers = SceneModifiers()
        val seen = ArrayList<PointerKeyboardModifiers>()
        val scene = CanvasLayersComposeScene(
            density = Density(1f),
            size = IntSize(100, 100),
            coroutineContext = Dispatchers.Unconfined,
            platformContext = ScenePlatformContext(
                size = { IntSize(100, 100) },
                textInput = SceneTextInput(),
                keyboardModifiers = { modifiers.value },
            ),
        )
        val canvas = Surface.makeRasterN32Premul(100, 100).canvas.asComposeCanvas()
        var time = 0L
        val frame = { scene.render(canvas, time); time += 16_000_000L }
        try {
            scene.setContent {
                val held = LocalWindowInfo.current.keyboardModifiers
                SideEffect { seen += held }
                Box(Modifier.fillMaxSize())
            }
            frame()
            // X11's state word: before the key, so the press carries no Alt.
            val down = key(WindowEvent.KEY_DOWN, ModifierKeys.OPTION, 0)
            modifiers.heard(down)
            scene.receive(down, ScenePointer())
            frame()
            assertTrue(seen.last().isAltPressed, "Alt held: ${seen.last()}")
            val up = key(WindowEvent.KEY_UP, ModifierKeys.OPTION, ModifierKeys.OPTION_BIT)
            modifiers.heard(up)
            scene.receive(up, ScenePointer())
            frame()
            assertEquals(PointerKeyboardModifiers(), seen.last(), "Alt let go")
        } finally {
            scene.close()
        }
    }

    @Test
    fun losing_the_keyboard_lets_go_of_every_modifier() {
        val modifiers = SceneModifiers()
        modifiers.heard(key(WindowEvent.KEY_DOWN, ModifierKeys.COMMAND, ModifierKeys.COMMAND_BIT))
        modifiers.heard(key(WindowEvent.KEY_DOWN, ModifierKeys.SHIFT, ModifierKeys.COMMAND_BIT or ModifierKeys.SHIFT_BIT))
        assertTrue(modifiers.value.isMetaPressed && modifiers.value.isShiftPressed)
        modifiers.clear()
        assertEquals(PointerKeyboardModifiers(), modifiers.value)
    }
}
