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

package androidx.compose.ui.node

import androidx.compose.runtime.collection.MutableVector
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.SkikoComposeTestBase
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A layout node with no children and no alignment lines holds no room for them, and one that
 * gets them behaves as it did. The private fields are read by reflection: what they hold is the
 * point.
 */
class LayoutNodeEmptyStorageTest : SkikoComposeTestBase() {

    private fun field(owner: Any, type: Class<*>, name: String): Any? =
        type.getDeclaredField(name).apply { isAccessible = true }.get(owner)

    private fun room(vector: Any?): Int =
        (field(vector!!, MutableVector::class.java, "content") as Array<*>).size

    private fun rooms(node: LayoutNode): List<Int> {
        val folded = field(node, LayoutNode::class.java, "_foldedChildren")
        val delegate = node.layoutDelegate.measurePassDelegate
        return listOf(
            room((folded as MutableVectorWithMutationTracking<*>).vector),
            room(field(node, LayoutNode::class.java, "_zSortedChildren")),
            room(field(delegate, MeasurePassDelegate::class.java, "_childDelegates")),
        )
    }

    @Test
    fun aNodeWithoutChildrenHoldsNoRoomForThem() {
        val node = LayoutNode()
        assertEquals(listOf(0, 0, 0), rooms(node))
        // Asked for its children, it still makes none.
        assertEquals(0, node.zSortedChildren.size)
        assertEquals(0, node.layoutDelegate.measurePassDelegate.childDelegates.size)
        assertEquals(listOf(0, 0, 0), rooms(node))
        val lines = node.layoutDelegate.measurePassDelegate.alignmentLines
        assertNull(field(lines, AlignmentLines::class.java, "alignmentLineMap"))
        assertEquals(emptyMap(), lines.getLastCalculation())
    }

    @Test
    fun childrenKeepTheirOrderAsTheListsGrow() {
        val parent = LayoutNode()
        val children = List(40) { LayoutNode() }
        // Each goes in front of the one before it, so every insertion moves the rest.
        for (child in children) parent.insertAt(0, child)
        val expected = children.reversed()
        assertEquals(expected, parent.foldedChildren.toList())
        assertEquals(expected, parent.zSortedChildren.asMutableList().toList())
        assertEquals(
            expected.map { it.layoutDelegate.measurePassDelegate },
            parent.layoutDelegate.measurePassDelegate.childDelegates.toList(),
        )
        parent.move(from = 0, to = 40, count = 1)
        parent.removeAt(0, 38)
        assertEquals(listOf(expected[39], expected[0]), parent.foldedChildren.toList())
        parent.removeAll()
        assertEquals(0, parent.foldedChildren.size)
        assertEquals(0, parent.layoutDelegate.measurePassDelegate.childDelegates.size)
    }

    @Test
    fun anAlignmentLineIsReadThroughANodeThatHasNoneItself() {
        val line = HorizontalAlignmentLine(::min)
        var given by mutableStateOf(true)
        var read = 0
        val scene = ImageComposeScene(100, 100) {
            Layout({
                // Has no line of its own: it hands on its child's, 3 pixels lower.
                Layout({
                    Layout({}) { _, _ ->
                        layout(10, 10, if (given) mapOf(line to 7) else emptyMap()) {}
                    }
                }) { measurables, constraints ->
                    val child = measurables.single().measure(constraints)
                    layout(20, 20) { child.place(0, 3) }
                }
            }) { measurables, constraints ->
                val child = measurables.single().measure(constraints)
                read = child[line]
                layout(50, 50) { child.place(0, 0) }
            }
        }
        try {
            scene.render(0)
            assertEquals(10, read)
            given = false
            scene.render(1)
            assertEquals(AlignmentLine.Unspecified, read)
            given = true
            scene.render(2)
            assertEquals(10, read)
        } finally {
            scene.close()
        }
    }
}
