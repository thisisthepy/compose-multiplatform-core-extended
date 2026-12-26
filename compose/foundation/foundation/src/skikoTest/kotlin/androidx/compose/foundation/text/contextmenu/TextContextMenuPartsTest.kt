/*
 * Copyright 2025 The Android Open Source Project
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

@file:OptIn(ExperimentalFoundationApi::class)

package androidx.compose.foundation.text.contextmenu

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.contextmenu.builder.buildTextContextMenuData
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.builder.textContextMenuLabel
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItemWithComposableLeadingIcon
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** What a caller that opens a text context menu itself needs from Compose. */
class TextContextMenuPartsTest {

    @Test
    fun a_menu_built_by_the_caller_holds_its_entries_in_order() {
        var chosen = 0
        val data = buildTextContextMenuData {
            separator()
            item(TextContextMenuKeys.CopyKey, "Copy", enabled = false) {}
            item(TextContextMenuKeys.SelectAllKey, "Select all") { chosen++ }
            separator()
        }
        // The separators at the ends are dropped, as in every text context menu.
        assertEquals(
            listOf(TextContextMenuKeys.CopyKey, TextContextMenuKeys.SelectAllKey),
            data.components.map { it.key },
        )
        val items = data.components.map { it as TextContextMenuItemWithComposableLeadingIcon }
        assertEquals(listOf(false, true), items.map { it.enabled })
        val session = object : TextContextMenuSession {
            override fun close() {}
        }
        items.last().onClick(session)
        assertEquals(1, chosen)
    }

    @Test
    fun the_standard_entries_have_a_label_and_another_key_has_none() {
        val keys = listOf(
            TextContextMenuKeys.CutKey,
            TextContextMenuKeys.CopyKey,
            TextContextMenuKeys.PasteKey,
            TextContextMenuKeys.SelectAllKey,
        )
        assertEquals(4, keys.map { assertNotNull(textContextMenuLabel(it)) }.toSet().size)
        assertNull(textContextMenuLabel("another"))
    }
}
