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

package androidx.compose.ui.semantics

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [forEachSemanticsNodeMovedBy] gives a platform the semantics nodes a layout change can have
 * moved: the topmost ones it knows at or below the layout node that changed.
 */
@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)
class SemanticsNodesMovedByTest {

    @Test
    fun a_layout_node_without_semantics_moves_the_topmost_known_nodes_below_it() = runSkikoComposeUiTest {
        setContent {
            Box(Modifier.testTag("outer")) {
                // No semantics: the layout node a spinner or a plain container is.
                Box {
                    Box(Modifier.size(10.dp).testTag("a"))
                    Box(Modifier.size(10.dp).testTag("b")) {
                        Box(Modifier.size(5.dp).testTag("c"))
                    }
                }
            }
        }
        val a = onNodeWithTag("a").fetchSemanticsNode()
        val b = onNodeWithTag("b").fetchSemanticsNode()
        val c = onNodeWithTag("c").fetchSemanticsNode()
        val outer = onNodeWithTag("outer").fetchSemanticsNode()
        val owner = a.layoutNode.owner!!.semanticsOwner
        val plain = a.layoutNode.parent!!.semanticsId

        fun moved(id: Int, known: Set<Int>): List<Int> =
            ArrayList<Int>().also { found -> owner.forEachSemanticsNodeMovedBy(id, { it in known }, found::add) }

        val all = setOf(outer.id, a.id, b.id, c.id)
        assertEquals(listOf(a.id, b.id), moved(plain, all), "not the topmost known nodes below, in order")
        assertEquals(listOf(outer.id), moved(outer.id, all), "a known node is not its own answer")
        // A node the platform does not know (merged into its parent) is passed through.
        assertEquals(listOf(a.id, c.id), moved(plain, all - b.id))
        assertEquals(emptyList(), moved(c.id, emptySet()), "a leaf with nothing known below moved something")
        assertEquals(emptyList(), moved(Int.MAX_VALUE, all), "an id no layout node has moved something")
    }
}
