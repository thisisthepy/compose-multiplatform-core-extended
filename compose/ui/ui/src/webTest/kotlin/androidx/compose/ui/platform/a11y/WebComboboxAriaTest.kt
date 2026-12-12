/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package androidx.compose.ui.platform.a11y

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.OnCanvasTests
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.w3c.dom.HTMLElement

// #419: the state description compose-rust writes on a combobox, a list box and an option
// ("combobox, expanded, Banana", "listbox", "option") becomes their ARIA roles, and the option
// it names becomes the combobox's aria-activedescendant.
class WebComboboxAriaTest : OnCanvasTests {

    @Test
    fun comboboxPointsAtTheActiveOptionWithAriaActivedescendant() = runApplicationTest {
        var description by mutableStateOf("combobox, expanded, Banana")

        createComposeWindow {
            Column {
                Box(
                    Modifier.size(48.dp).testTag("fruit").semantics {
                        contentDescription = "Fruit"
                        stateDescription = description
                    }
                )
                Column(Modifier.testTag("fruits").semantics { stateDescription = "listbox" }) {
                    for (name in listOf("Apple", "Banana")) {
                        Box(
                            Modifier.size(24.dp).semantics {
                                contentDescription = name
                                stateDescription = "option"
                            }
                        )
                    }
                }
            }
        }

        awaitA11YChanges()
        val combobox = getShadowRoot().getElementById("fruit") as? HTMLElement
        val listbox = getShadowRoot().getElementById("fruits") as? HTMLElement
        assertNotNull(combobox)
        assertNotNull(listbox)
        assertEquals("combobox", combobox.getAttribute("role"))
        assertEquals("true", combobox.getAttribute("aria-expanded"))
        assertEquals("listbox", listbox.getAttribute("role"))

        val activeId = combobox.getAttribute("aria-activedescendant")
        assertNotNull(activeId)
        val option = getShadowRoot().getElementById(activeId) as? HTMLElement
        assertNotNull(option)
        assertEquals("option", option.getAttribute("role"))
        assertEquals("Banana", option.getAttribute("aria-label"))

        description = "combobox, expanded, Apple"
        awaitA11YChanges()
        val moved = getShadowRoot().getElementById(combobox.getAttribute("aria-activedescendant")!!) as? HTMLElement
        assertEquals("Apple", moved?.getAttribute("aria-label"))

        description = "combobox, collapsed"
        awaitA11YChanges()
        assertEquals("false", combobox.getAttribute("aria-expanded"))
        assertNull(combobox.getAttribute("aria-activedescendant"))
    }
}
