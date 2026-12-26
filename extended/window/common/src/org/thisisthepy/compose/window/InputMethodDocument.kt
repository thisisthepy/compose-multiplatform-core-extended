package org.thisisthepy.compose.window

/**
 * The part of the focused field's text an input method may ask a window for: [text], which
 * starts at [offset] in the field, and what is selected (a caret where the ends are equal), in
 * the UTF-16 units both Kotlin and AppKit count in. [compositionStart] is where the marked text
 * starts, or -1 with nothing marked.
 *
 * Only what is near the caret: a field may hold a whole file, and an input method reads the
 * syllable it is working on.
 */
data class FieldText(
    val text: String,
    val offset: Int,
    val selectionStart: Int,
    val selectionEnd: Int,
    val compositionStart: Int = -1,
)

/**
 * The text an input method replaces with what it sends, instead of the selection: [length]
 * units starting [start] units after the selection's start, so a negative [start] is before the
 * caret. Counted from the caret and not from the field's start, so it still names the same
 * letters if the window's copy of the field was a frame behind.
 */
data class TextReplacement(val start: Int, val length: Int)

/**
 * The focused field as an input method sees it through a macOS window (`NSTextInputClient`).
 *
 * The Korean input method composes in a client by inserting the first letter, asking where the
 * caret went, reading the letter back and replacing it with the longer syllable. It asks inside
 * the same key press, before the field has drawn or even been composed again. So this applies
 * each edit the input method makes to its own copy at once, and [show] puts the field's own
 * text back in place after the frame that shows it.
 *
 * With no field told of (nothing focused, or a password, which is not handed out), there is no
 * text to answer with, and only what is marked is known.
 */
class InputMethodDocument {

    private var field: FieldText? = null

    /** What the input method is composing, as it last said, or empty. */
    var marked: String = ""
        private set
    private var markedAt = 0

    /** Where the marked text starts: in the field, or 0 where the field is not known. */
    val markedStart: Int get() = markedAt

    /** The selection's start and end in the field, or null where the field is not known. */
    val selection: Pair<Int, Int>? get() = field?.let { it.selectionStart to it.selectionEnd }

    /** What the field holds near its caret, as the scene drew it, or null for no field. */
    fun show(shown: FieldText?) {
        field = shown
        if (marked.isEmpty()) return
        markedAt = when {
            shown == null -> 0
            shown.compositionStart >= 0 -> shown.compositionStart
            else -> maxOf(0, shown.selectionStart - marked.length)
        }
    }

    /** The marked text became ordinary text where it stands. */
    fun finishMarked() {
        marked = ""
    }

    /**
     * What text sent for the range of [length] at [start] in the field replaces, or null where
     * that is what it replaces anyway: the marked text, or else the selection. A negative
     * [start] is no range. A range outside what is known here is not followed.
     */
    fun replacement(start: Int, length: Int): TextReplacement? {
        val known = field ?: return null
        if (start < 0 || length < 0 || marked.isNotEmpty()) return null
        if (start < known.offset || length > known.offset + known.text.length - start) return null
        if (start == known.selectionStart && start + length == known.selectionEnd) return null
        return TextReplacement(start - known.selectionStart, length)
    }

    /** The input method put [text] in, in place of [replacing], the marked text or the selection. */
    fun insert(text: String, replacing: TextReplacement?) {
        put(text, replacing)
        marked = ""
    }

    /** The input method composes [text], in place of [replacing], the marked text or the selection. */
    fun mark(text: String, replacing: TextReplacement?) {
        markedAt = put(text, replacing)
        marked = text
    }

    private fun put(text: String, replacing: TextReplacement?): Int {
        val known = field ?: return 0
        val from: Int
        val to: Int
        when {
            marked.isNotEmpty() -> {
                from = markedAt
                to = markedAt + marked.length
            }
            replacing != null -> {
                from = known.selectionStart + replacing.start
                to = from + replacing.length
            }
            else -> {
                from = known.selectionStart
                to = known.selectionEnd
            }
        }
        val first = (from - known.offset).coerceIn(0, known.text.length)
        val last = (to - known.offset).coerceIn(first, known.text.length)
        val caret = from + text.length
        field = FieldText(known.text.replaceRange(first, last, text), known.offset, caret, caret)
        return from
    }

    /**
     * The text of the range of [length] at [start], cut to what is known here, and where it
     * starts; null where none of it is known.
     */
    fun substring(start: Int, length: Int): Pair<Int, String>? {
        val known = field ?: return null
        if (start < 0 || length <= 0) return null
        val end = start.toLong() + length
        val first = maxOf(start, known.offset)
        val last = minOf(end, (known.offset + known.text.length).toLong()).toInt()
        if (first >= last) return null
        return first to known.text.substring(first - known.offset, last - known.offset)
    }
}
