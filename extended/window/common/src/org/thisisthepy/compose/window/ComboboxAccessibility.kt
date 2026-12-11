package org.thisisthepy.compose.window

// A combobox, its list box and its options, and the option the combobox points at (#419).
// See window/docs/combobox-accessibility.md. Every window decides the active option here, from
// the records the scene pushed, so a reader on any platform is told the same option.

/** What a state description in compose-rust's form says about a combobox, list box or option. */
data class DeclaredDescription(
    /** [ElementRole.COMBO_BOX], [ElementRole.LIST] (a list box) or [ElementRole.LIST_ITEM] (an option). */
    val role: Int,
    /** Open (true) or closed (false); null where it does not say. */
    val expanded: Boolean?,
    val hasPopup: Boolean,
    /** The name of the option a combobox points at, or null for none. */
    val activeOption: String?,
)

/**
 * Reads `"combobox[, expanded|collapsed][, has popup][, <option>]"`, `"listbox"` or `"option"`,
 * the text compose-rust writes for readers that have no native word for the role. Null for any
 * other text. What follows the known words of a combobox is the option's name, commas and all.
 */
fun declaredDescriptionOf(text: String?): DeclaredDescription? {
    if (text == null) return null
    val parts = text.split(", ")
    val role = when (parts[0]) {
        "combobox" -> ElementRole.COMBO_BOX
        "listbox" -> ElementRole.LIST
        "option" -> ElementRole.LIST_ITEM
        else -> return null
    }
    var at = 1
    var expanded: Boolean? = null
    if (at < parts.size && (parts[at] == "expanded" || parts[at] == "collapsed")) {
        expanded = parts[at] == "expanded"
        at++
    }
    var hasPopup = false
    if (at < parts.size && parts[at] == "has popup") {
        hasPopup = true
        at++
    }
    val rest = parts.drop(at).joinToString(", ").takeIf { it.isNotEmpty() }
    return DeclaredDescription(role, expanded, hasPopup, if (role == ElementRole.COMBO_BOX) rest else null)
}

/**
 * The index of the option the combobox at [combobox] points at: the [ElementRole.LIST_ITEM]
 * whose label is the combobox's value, a [AccessibleState.SELECTED] one first where several
 * are, else the first. -1 for none, and for an element that is not a combobox.
 */
fun activeOptionIndex(elements: List<AccessibleElement>, combobox: Int): Int {
    val box = elements.getOrNull(combobox) ?: return -1
    if (box.role != ElementRole.COMBO_BOX) return -1
    val name = box.value?.takeIf { it.isNotEmpty() } ?: return -1
    var first = -1
    for ((index, element) in elements.withIndex()) {
        if (element.role != ElementRole.LIST_ITEM || element.label != name) continue
        if (element.states and AccessibleState.SELECTED != 0) return index
        if (first < 0) first = index
    }
    return first
}

/** For each element, the index of its active option ([activeOptionIndex]), or -1. */
fun activeOptions(elements: List<AccessibleElement>): IntArray =
    IntArray(elements.size) { activeOptionIndex(elements, it) }

/** The index of the element whose id is [element]'s parent, or -1. */
private fun parentIndex(elements: List<AccessibleElement>, element: AccessibleElement): Int =
    if (element.parentId < 0) -1 else elements.indexOfFirst { it.id == element.parentId && it !== element }

/** Whether the [ElementRole.LIST] at [index] is a list box: it holds the active option of a combobox. */
fun isListBox(elements: List<AccessibleElement>, index: Int, active: IntArray = activeOptions(elements)): Boolean {
    if (elements.getOrNull(index)?.role != ElementRole.LIST) return false
    return active.any { it >= 0 && parentIndex(elements, elements[it]) == index }
}

/**
 * What `AXSelectedChildren` of the list box at [index] reports: the active option of a
 * combobox, and any option it holds that is selected, in order. Empty for anything else.
 */
fun macosAxSelectedChildren(elements: List<AccessibleElement>, index: Int): IntArray {
    val list = elements.getOrNull(index) ?: return IntArray(0)
    if (list.role != ElementRole.LIST) return IntArray(0)
    val active = activeOptions(elements).filter { it >= 0 }.toSet()
    return elements.indices.filter { child ->
        val element = elements[child]
        element.role == ElementRole.LIST_ITEM && parentIndex(elements, element) == index &&
            (child in active || element.states and AccessibleState.SELECTED != 0)
    }.toIntArray()
}

/** What `AXLinkedUIElements` of a combobox reports: the list box holding its active option. */
fun macosAxLinked(elements: List<AccessibleElement>, index: Int): IntArray {
    val option = activeOptionIndex(elements, index)
    if (option < 0) return IntArray(0)
    val list = parentIndex(elements, elements[option])
    return if (list >= 0) intArrayOf(list) else IntArray(0)
}
