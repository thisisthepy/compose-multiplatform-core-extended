// Putting text into a field that an input method is composing into is not something
// Compose offers a settled way to do: the commands that do it are marked as still moving.
// They are used here and nowhere else, and pinned to Compose 1.11.1, so a version that
// changes them fails this file rather than quietly typing nothing.
@file:OptIn(
    androidx.compose.ui.InternalComposeUiApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package org.thisisthepy.compose.window.scene

import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.CommitTextCommand
import androidx.compose.ui.text.input.DeleteSurroundingTextCommand
import androidx.compose.ui.text.input.EditCommand
import androidx.compose.ui.text.input.FinishComposingTextCommand
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.SetComposingRegionCommand
import androidx.compose.ui.text.input.SetComposingTextCommand
import kotlinx.coroutines.awaitCancellation
import org.thisisthepy.compose.window.CaretRect
import org.thisisthepy.compose.window.FieldText
import org.thisisthepy.compose.window.TextReplacement

/**
 * The session a focused field opens to be typed into.
 *
 * Held for as long as the field is focused. `startInputMethod` is suspended for the life
 * of the session and returns when it is cancelled, which is Compose's way of saying the
 * field has gone away; what is kept here is torn down at that moment so that a later
 * keystroke is not delivered into a field nobody is looking at.
 */
class SceneTextInput {

    private var session: PlatformTextInputMethodRequest? = null

    /** True where some field is waiting to be typed into. */
    val isActive: Boolean get() = session != null

    /** True while the focused field holds marked text an input method has not finished. */
    var isComposing: Boolean = false
        private set

    /**
     * Hears a masked field's session start (true) and end (false); `ComposeWindow` passes it
     * to `WindowPlatform.setMaskedTextInput`. Nothing is said for a field that is not masked.
     */
    var onMaskedChanged: ((Boolean) -> Unit)? = null

    /** Hears what an input method may read of the focused field; see `WindowPlatform.setFieldText`. */
    var onFieldText: ((FieldText?) -> Unit)? = null

    // What was last told, and whether an input method's text went in since. A field may refuse
    // that text, and then it is unchanged while the window's copy is not, so it is told again.
    private var told: FieldText? = null
    private var editedSinceTold = false

    // Whether finished text went in since, and whether the field was seen to keep none of it: a
    // terminal, which passes what is typed on and holds only a composition. Its caret would read
    // 0 after every letter, and an input method composing by replacing letters would type each
    // one apart for good. With no text told of, it goes over to marked text instead.
    private var insertedSinceTold = false
    private var keepsNoText = false

    suspend fun run(request: PlatformTextInputMethodRequest): Nothing {
        session = request
        editedSinceTold = true
        val masked = isMaskedKeyboard(request.imeOptions.keyboardType)
        if (masked) onMaskedChanged?.invoke(true)
        try {
            awaitCancellation()
        } finally {
            session = null
            isComposing = false
            told = null
            insertedSinceTold = false
            keepsNoText = false
            onFieldText?.invoke(null)
            if (masked) onMaskedChanged?.invoke(false)
        }
    }

    /**
     * Puts finished text into the focused field, the caret after it, in place of [replacing]
     * where the input method named a range.
     */
    fun commit(text: String, replacing: TextReplacement? = null) {
        val request = session ?: return
        val taken = takeOut(request, replacing)
        isComposing = false
        editedSinceTold = true
        if (text.isNotEmpty()) insertedSinceTold = true
        request.onEditCommand(taken + CommitTextCommand(AnnotatedString(text), 1))
    }

    /**
     * What has to come before text that goes in place of [replacing].
     *
     * The letters just before the caret, which is what the Korean input method replaces, are
     * deleted as an edit counted from the caret: every kind of field takes that one, also one
     * that keeps no text of its own. Any other range is made the marked text, which the text
     * that follows replaces.
     */
    private fun takeOut(request: PlatformTextInputMethodRequest, replacing: TextReplacement?): List<EditCommand> {
        if (replacing == null || isComposing) return emptyList()
        val selected = request.state.selection
        if (selected.collapsed && replacing.start + replacing.length == 0) {
            return listOf(DeleteSurroundingTextCommand(replacing.length, 0))
        }
        val from = selected.min + replacing.start
        return listOf(SetComposingRegionCommand(from, from + replacing.length))
    }

    /**
     * Shows text the reader is still composing. An empty string ends the composition
     * without committing anything, which is what an input method asks for when the reader
     * backs out of it.
     *
     * An empty string with nothing being composed is dropped. The command behind it replaces
     * the selection where there is no marked text, so an input method saying "done" after the
     * composition was already finished would delete whatever the reader had selected.
     *
     * [replacing] is a range the input method takes into the composition: finished text it
     * begins to change again.
     */
    fun compose(text: String, replacing: TextReplacement? = null) {
        val request = session ?: return
        if (text.isEmpty() && !isComposing && replacing == null) return
        val taken = takeOut(request, replacing)
        isComposing = text.isNotEmpty()
        editedSinceTold = true
        request.onEditCommand(taken + SetComposingTextCommand(AnnotatedString(text), 1))
    }

    /**
     * Keeps what is being composed as finished text, where it stands, and answers whether
     * there was anything to keep.
     *
     * For a key that moves the caret while a syllable is still marked. Compose moves the
     * selection and leaves the marked range behind, so the input method's next text would
     * replace that range and pull the caret back to it: typed text landing at the old caret.
     * Finished first, the syllable stays where it was composed and the next text goes in at
     * the caret the key moved to.
     */
    fun finishComposition(): Boolean {
        val request = session ?: return false
        if (!isComposing) return false
        isComposing = false
        request.onEditCommand(listOf(FinishComposingTextCommand()))
        return true
    }

    /** What the focused field has selected (collapsed where only the caret is), or null with no field focused. */
    fun selection(): TextRange? = session?.state?.selection

    /**
     * Tells [onFieldText] what the field holds near its caret, if that changed since the last
     * time or an input method's text went in. Called after a frame: a field given its value by
     * the application has the new one only once it is composed again.
     */
    fun tellFieldText() {
        val say = onFieldText ?: return
        val request = session ?: return
        if (isMaskedKeyboard(request.imeOptions.keyboardType)) return
        val state = request.state
        if (state.length > 0) keepsNoText = false else if (insertedSinceTold) keepsNoText = true
        insertedSinceTold = false
        if (keepsNoText) {
            if (editedSinceTold || told != null) say(null)
            editedSinceTold = false
            told = null
            return
        }
        val selected = state.selection
        val from = maxOf(0, selected.min - FIELD_TEXT_REACH)
        val to = minOf(state.length, selected.min + FIELD_TEXT_REACH)
        val composed = state.composition?.min ?: -1
        val last = told
        if (!editedSinceTold && last != null && last.offset == from && last.text.length == to - from &&
            last.selectionStart == selected.min && last.selectionEnd == selected.max &&
            last.compositionStart == composed && last.text.indices.all { last.text[it] == state[from + it] }
        ) {
            return
        }
        editedSinceTold = false
        val now = FieldText(
            if (from < to) state.subSequence(from, to).toString() else "", from, selected.min, selected.max, composed,
        )
        told = now
        say(now)
    }

    /** Where the focused field's caret is, in window pixels, or null where none is laid out. */
    fun caret(): CaretRect? {
        val rect = session?.focusedRectInRoot?.invoke() ?: return null
        return CaretRect(rect.left, rect.top, rect.right, rect.bottom)
    }
}

/** How much text on each side of the caret an input method can read, in UTF-16 units. */
private const val FIELD_TEXT_REACH = 128

/**
 * Whether a field with [type] masks its text: a password, which the window keeps from other
 * processes and from the input method (#416). The keyboard type is what the input session
 * carries; a field masked by `PasswordVisualTransformation` says `KeyboardType.Password` too.
 */
fun isMaskedKeyboard(type: KeyboardType): Boolean =
    type == KeyboardType.Password || type == KeyboardType.NumberPassword
