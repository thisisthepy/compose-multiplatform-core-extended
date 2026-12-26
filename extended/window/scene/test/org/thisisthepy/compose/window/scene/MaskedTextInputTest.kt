package org.thisisthepy.compose.window.scene

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalCursorBlinkEnabled
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.thisisthepy.compose.window.WindowConfig
import org.thisisthepy.compose.window.WindowEvent

/**
 * A masked field tells the window (#416): `setMaskedTextInput(true)` while it has focus, so a
 * macOS window turns secure input on and the input method off, and `false` once it loses it.
 */
class MaskedTextInputTest {
    private val platform = FakePlatform()
    private var password by mutableStateOf(TextFieldValue("secret"))
    private var plain by mutableStateOf(TextFieldValue("plain"))
    private lateinit var host: ComposeWindowHost

    private fun open() {
        host = ComposeWindowHost(platform, WindowConfig("test", 200, 100), { FakeSurface() }) {
            CompositionLocalProvider(LocalCursorBlinkEnabled provides false) {
                Column {
                    BasicTextField(
                        value = password,
                        onValueChange = { password = it },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.size(180.dp, 40.dp),
                    )
                    BasicTextField(
                        value = plain,
                        onValueChange = { plain = it },
                        visualTransformation = VisualTransformation.None,
                        modifier = Modifier.size(180.dp, 40.dp),
                    )
                }
            }
        }
        assertTrue(host.open())
        host.turn(0)
    }

    private fun click(y: Float) {
        platform.queued.addAll(
            listOf(
                WindowEvent(WindowEvent.POINTER_DOWN, 100f, y, 1, 0, 0, 0, ""),
                WindowEvent(WindowEvent.POINTER_UP, 100f, y, 0, 0, 0, 0, ""),
            ),
        )
        repeat(4) { host.turn(0) }
    }

    @Test
    fun a_focused_password_field_masks_the_input_and_blur_restores_it() {
        open()
        click(20f)
        assertEquals(listOf(true), platform.maskedInput, "focus on the password field")
        assertEquals(emptyList(), platform.fieldTexts.filterNotNull(), "a password's text is not handed out")
        click(60f)
        assertEquals(listOf(true, false), platform.maskedInput, "focus moved to the plain field")
        assertEquals("plain", platform.fieldTexts.last()?.text)
        host.close()
    }

    @Test
    fun a_plain_field_says_nothing() {
        open()
        click(60f)
        assertEquals(emptyList(), platform.maskedInput)
        host.close()
    }

    @Test
    fun password_keyboards_are_masked_and_others_are_not() {
        assertTrue(isMaskedKeyboard(KeyboardType.Password))
        assertTrue(isMaskedKeyboard(KeyboardType.NumberPassword))
        assertFalse(isMaskedKeyboard(KeyboardType.Text))
        assertFalse(isMaskedKeyboard(KeyboardType.Number))
        assertFalse(isMaskedKeyboard(KeyboardType.Email))
    }
}
