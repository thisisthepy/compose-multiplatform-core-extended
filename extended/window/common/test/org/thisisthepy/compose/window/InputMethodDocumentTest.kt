package org.thisisthepy.compose.window

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What a macOS window answers an input method, and the edits the Korean one makes (compose-rust#1291). */
class InputMethodDocumentTest {
    private val document = InputMethodDocument()

    private fun caretAfter(text: String) = document.show(FieldText(text, 0, text.length, text.length))

    /** One `insertText:replacementRange:`, answered with the replacement the scene is sent. */
    private fun insert(text: String, start: Int = -1, length: Int = 0): TextReplacement? =
        document.replacement(start, length).also { document.insert(text, it) }

    @Test
    fun the_caret_has_moved_as_soon_as_a_letter_is_inserted() {
        caretAfter("echo ")
        assertNull(insert("ㅎ"))
        assertEquals(6 to 6, document.selection, "the input method asks inside the same key press")
        assertEquals(5 to "ㅎ", document.substring(5, 1))
    }

    @Test
    fun a_syllable_grows_by_replacing_the_letters_before_the_caret() {
        // The edits macOS logged for the word, g k s r m f on Korean 2-Set.
        caretAfter("echo ")
        assertNull(insert("ㅎ"))
        assertEquals(TextReplacement(-1, 1), insert("하", 5, 1))
        assertEquals(TextReplacement(-1, 1), insert("한", 5, 1))
        assertNull(insert("ㄱ"))
        assertEquals(TextReplacement(-1, 1), insert("그", 6, 1))
        assertEquals(TextReplacement(-1, 1), insert("글", 6, 1))
        assertEquals(0 to "echo 한글", document.substring(0, 100))
        assertEquals(7 to 7, document.selection)
    }

    @Test
    fun marked_text_is_where_the_field_has_it() {
        caretAfter("abc")
        document.mark("ㅎ", null)
        document.mark("하", null)
        assertEquals(3, document.markedStart)
        assertEquals(4 to 4, document.selection)
        assertEquals(3 to "하", document.substring(3, 1))
        assertNull(document.replacement(0, 1), "while something is marked, that is what is replaced")
        document.show(FieldText("xabc하", 0, 5, 5, compositionStart = 4))
        assertEquals(4, document.markedStart, "the scene's own place for it wins")
        document.insert("하", null)
        assertEquals("", document.marked)
        assertEquals(0 to "xabc하", document.substring(0, 9))
    }

    @Test
    fun a_selection_is_replaced_and_naming_it_adds_nothing() {
        document.show(FieldText("hello", 0, 1, 3))
        assertNull(document.replacement(1, 2))
        insert("a")
        assertEquals(0 to "halo", document.substring(0, 9))
        assertEquals(2 to 2, document.selection)
    }

    @Test
    fun positions_count_from_the_start_of_the_field_and_not_of_the_part_known() {
        document.show(FieldText("wxyz", 1000, 1004, 1004))
        assertEquals(1002 to "yz", document.substring(1002, 50))
        assertEquals(1000 to "w", document.substring(900, 101))
        assertNull(document.substring(0, 5))
        assertNull(document.replacement(10, 1), "a range nobody can check is not followed")
        assertNull(document.replacement(1003, Int.MAX_VALUE))
        assertEquals(TextReplacement(-2, 1), document.replacement(1002, 1))
    }

    @Test
    fun with_no_field_nothing_is_answered_and_marking_still_works() {
        assertNull(document.selection)
        assertNull(document.substring(0, 1))
        assertNull(document.replacement(0, 1))
        document.mark("ㅎ", null)
        assertEquals("ㅎ", document.marked)
        assertEquals(0, document.markedStart)
        document.finishMarked()
        assertEquals("", document.marked)
        caretAfter("secret")
        document.show(null)
        assertNull(document.substring(0, 6), "a field that is gone, or masked, is forgotten")
    }

    @Test
    fun a_replacement_travels_in_a_text_event_and_nowhere_else() {
        val sent = textEvent(WindowEvent.TEXT_COMMIT, "하", TextReplacement(-1, 1))
        assertEquals(TextReplacement(-1, 1), sent.replacement)
        assertEquals("하", sent.text)
        assertNull(textEvent(WindowEvent.TEXT_COMMIT, "하", null).replacement)
        assertNull(imeEvent(WindowEvent.TEXT_COMPOSE, "하").replacement)
        assertNull(sent.copy(kind = WindowEvent.KEY_DOWN).replacement, "a key's fields mean the key")
    }
}
