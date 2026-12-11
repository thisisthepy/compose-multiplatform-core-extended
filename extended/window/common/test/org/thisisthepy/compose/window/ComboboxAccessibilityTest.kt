package org.thisisthepy.compose.window

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A combobox (id 1) pointing at "Banana" in its open list box (id 2) of three options
 * (ids 3, 4, 5). The combobox has focus; the option is only pointed at.
 */
internal fun comboboxElements(
    active: String? = "Banana",
    expanded: Boolean = true,
    selected: Int = -1,
): List<AccessibleElement> {
    fun option(id: Int, label: String) = AccessibleElement(
        ElementRole.LIST_ITEM, 0f, 30f * id, 100f, 30f, label, id = id, parentId = 2,
        states = AccessibleState.ENABLED or (if (id == selected) AccessibleState.SELECTED else 0),
        actions = AccessibleAction.PRESS,
    )
    return listOf(
        AccessibleElement(
            ElementRole.COMBO_BOX, 0f, 0f, 100f, 30f, "Fruit", id = 1, value = active,
            states = AccessibleState.ENABLED or AccessibleState.FOCUSABLE or AccessibleState.FOCUSED or
                AccessibleState.EXPANDABLE or (if (expanded) AccessibleState.EXPANDED else 0),
            actions = AccessibleAction.FOCUS or AccessibleAction.PRESS,
        ),
        AccessibleElement(ElementRole.LIST, 0f, 30f, 100f, 90f, "", id = 2),
        option(3, "Apple"),
        option(4, "Banana"),
        option(5, "Cherry"),
    )
}

class ComboboxAccessibilityTest {

    @Test
    fun issue419_the_state_description_names_the_role_the_open_state_and_the_active_option() {
        assertEquals(
            DeclaredDescription(ElementRole.COMBO_BOX, expanded = true, hasPopup = true, activeOption = "Banana"),
            declaredDescriptionOf("combobox, expanded, has popup, Banana"),
        )
        assertEquals(
            DeclaredDescription(ElementRole.COMBO_BOX, expanded = false, hasPopup = false, activeOption = null),
            declaredDescriptionOf("combobox, collapsed"),
        )
        // An option name with a comma in it is kept whole.
        assertEquals("Salt, coarse", declaredDescriptionOf("combobox, Salt, coarse")?.activeOption)
        assertEquals(ElementRole.LIST, declaredDescriptionOf("listbox")?.role)
        assertEquals(ElementRole.LIST_ITEM, declaredDescriptionOf("option")?.role)
        assertNull(declaredDescriptionOf("40 percent"))
        assertNull(declaredDescriptionOf(null))
    }

    @Test
    fun issue419_the_active_option_is_the_option_named_by_the_combobox_value() {
        val elements = comboboxElements()
        assertEquals(3, activeOptionIndex(elements, 0))
        assertEquals(-1, activeOptionIndex(comboboxElements(active = "Durian"), 0))
        assertEquals(-1, activeOptionIndex(comboboxElements(active = null), 0))
        assertEquals(-1, activeOptionIndex(elements, 2), "only a combobox points at an option")
    }

    @Test
    fun issue419_of_two_options_with_the_same_name_the_selected_one_is_active() {
        val elements = comboboxElements(active = "Apple", selected = 5).let { list ->
            list.map { if (it.id == 5) it.copy(label = "Apple") else it }
        }
        assertEquals(4, activeOptionIndex(elements, 0))
    }

    @Test
    fun issue419_the_list_holding_the_active_option_is_a_list_box() {
        val elements = comboboxElements()
        assertTrue(isListBox(elements, 1))
        assertFalse(isListBox(comboboxElements(active = null), 1))
        assertFalse(isListBox(elements, 0))
    }

    @Test
    fun issue419_macos_the_list_box_selects_the_active_option_and_the_combobox_links_to_it() {
        val elements = comboboxElements()
        assertContentEquals(intArrayOf(3), macosAxSelectedChildren(elements, 1))
        assertContentEquals(intArrayOf(1), macosAxLinked(elements, 0))
        assertContentEquals(intArrayOf(), macosAxSelectedChildren(elements, 0))
        assertContentEquals(intArrayOf(), macosAxLinked(comboboxElements(active = null), 0))
    }
}
