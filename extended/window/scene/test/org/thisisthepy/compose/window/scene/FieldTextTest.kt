package org.thisisthepy.compose.window.scene

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalCursorBlinkEnabled
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.thisisthepy.compose.window.FieldText
import org.thisisthepy.compose.window.TextReplacement
import org.thisisthepy.compose.window.WindowConfig
import org.thisisthepy.compose.window.WindowEvent
import org.thisisthepy.compose.window.textEvent

/**
 * What a window is told of the focused field, and text an input method sends in place of letters
 * already in it (compose-rust#1291): a Korean syllable grows by replacing the letter before the
 * caret, with nothing marked.
 */
class FieldTextTest {
    private val platform = FakePlatform()
    private var value by mutableStateOf(TextFieldValue("echo ", TextRange(5)))
    private lateinit var host: ComposeWindowHost

    private fun open(content: @Composable () -> Unit = {
        BasicTextField(value = value, onValueChange = { value = it }, modifier = Modifier.size(180.dp, 80.dp))
    }) {
        host = ComposeWindowHost(platform, WindowConfig("test", 200, 100), { FakeSurface() }) {
            CompositionLocalProvider(LocalCursorBlinkEnabled provides false) { content() }
        }
        assertTrue(host.open())
        host.turn(0)
        send(
            WindowEvent(WindowEvent.POINTER_DOWN, 170f, 70f, 1, 0, 0, 0, ""),
            WindowEvent(WindowEvent.POINTER_UP, 170f, 70f, 0, 0, 0, 0, ""),
        )
    }

    private fun send(vararg events: WindowEvent) {
        platform.queued.addAll(events)
        repeat(4) { host.turn(0) }
    }

    private fun commit(text: String, replacing: TextReplacement? = null) =
        textEvent(WindowEvent.TEXT_COMMIT, text, replacing)

    private fun compose(text: String, replacing: TextReplacement? = null) =
        textEvent(WindowEvent.TEXT_COMPOSE, text, replacing)

    private val word = arrayOf(
        commit("ㅎ"), commit("하", TextReplacement(-1, 1)), commit("한", TextReplacement(-1, 1)),
        commit("ㄱ"), commit("그", TextReplacement(-1, 1)), commit("글", TextReplacement(-1, 1)),
    )

    @Test
    fun a_word_composed_by_replacing_letters_is_whole() {
        open()
        for (edit in word) send(edit)
        assertEquals(TextFieldValue("echo 한글", TextRange(7)), value)
        assertEquals(FieldText("echo 한글", 0, 7, 7), platform.fieldTexts.last())
        host.close()
    }

    @Test
    fun the_same_word_read_in_one_go_is_the_same() {
        open()
        send(*word)
        assertEquals(TextFieldValue("echo 한글", TextRange(7)), value)
        host.close()
    }

    @Test
    fun a_field_holding_its_own_state_takes_the_same_edits() {
        val state = TextFieldState("echo ")
        open { BasicTextField(state = state, modifier = Modifier.size(180.dp, 80.dp)) }
        for (edit in word) send(edit)
        assertEquals("echo 한글", state.text.toString())
        assertEquals(FieldText("echo 한글", 0, 7, 7), platform.fieldTexts.last())
        send(commit("", TextReplacement(-1, 1)))
        assertEquals("echo 한", state.text.toString(), "nothing in place of a letter deletes it")
        host.close()
    }

    @Test
    fun a_range_away_from_the_caret_is_replaced_where_it_is() {
        open()
        send(commit("E", TextReplacement(-5, 1)))
        assertEquals("Echo ", value.text)
        host.close()
    }

    @Test
    fun finished_letters_can_be_taken_back_into_a_composition() {
        open()
        send(commit("하"))
        send(compose("한", TextReplacement(-1, 1)))
        assertEquals(TextFieldValue("echo 한", TextRange(6), TextRange(5, 6)), value)
        assertEquals(FieldText("echo 한", 0, 6, 6, compositionStart = 5), platform.fieldTexts.last())
        host.close()
    }

    @Test
    fun a_field_that_refuses_the_text_is_told_again_as_it_is() {
        open { BasicTextField(value = value, onValueChange = {}, modifier = Modifier.size(180.dp, 80.dp)) }
        val before = platform.fieldTexts.size
        send(commit("ㅎ"))
        assertEquals("echo ", value.text)
        assertTrue(platform.fieldTexts.size > before, "the window counted the letter in, and has to hear it is not there")
        assertEquals(FieldText("echo ", 0, 5, 5), platform.fieldTexts.last())
        host.close()
    }

    @Test
    fun a_field_that_keeps_nothing_of_what_is_typed_has_no_text_to_answer_with() {
        value = TextFieldValue("")
        // A terminal: what is typed is passed on, and the field stays empty.
        open { BasicTextField(value = value, onValueChange = {}, modifier = Modifier.size(180.dp, 80.dp)) }
        assertEquals(FieldText("", 0, 0, 0), platform.fieldTexts.last(), "empty, and nothing known against it")
        send(commit("ㅎ"))
        assertEquals(null, platform.fieldTexts.last())
        send(commit("ㅏ"))
        assertEquals(null, platform.fieldTexts.last(), "and it stays so")
        value = TextFieldValue("text", TextRange(4))
        host.requestFrame()
        repeat(4) { host.turn(0) }
        assertEquals(FieldText("text", 0, 4, 4), platform.fieldTexts.last(), "until it holds text")
        host.close()
    }

    @Test
    fun an_unchanged_field_is_told_once_and_a_long_one_only_near_the_caret() {
        value = TextFieldValue("a".repeat(10_000), TextRange(5_000))
        open()
        val told = platform.fieldTexts.last()!!
        assertTrue(told.text.length <= 256, "${told.text.length} units")
        assertEquals(value.selection.min, told.selectionStart)
        assertTrue(told.selectionStart in told.offset..told.offset + told.text.length)
        val count = platform.fieldTexts.size
        repeat(5) {
            host.requestFrame()
            host.turn(0)
        }
        assertEquals(count, platform.fieldTexts.size)
        host.close()
        assertEquals(null, platform.fieldTexts.last(), "a field that is gone is forgotten")
    }
}
