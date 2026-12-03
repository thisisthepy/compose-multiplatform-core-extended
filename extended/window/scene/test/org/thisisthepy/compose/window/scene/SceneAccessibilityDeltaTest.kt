package org.thisisthepy.compose.window.scene

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.thisisthepy.compose.window.AccessibleElement
import org.thisisthepy.compose.window.WindowConfig

/**
 * NFR-9 (compose-rust #1148, docs/accessibility-deltas.md): what a reader is told is worked out
 * from what changed. A frame where nothing a reader is told about changed describes no node and
 * pushes nothing. A change describes only the nodes it can have changed, and the platform gets
 * only the elements that differ.
 */
class SceneAccessibilityDeltaTest {

    private fun opened(platform: FakePlatform, surface: FakeSurface = FakeSurface(), content: @Composable () -> Unit): ComposeWindowHost {
        val host = ComposeWindowHost(platform, WindowConfig("a11y deltas", 300, 200), { surface }, content = content)
        assertTrue(host.open())
        repeat(SETTLE) { host.turn(0) }
        host.takeDescribedIds()
        return host
    }

    private fun ComposeWindowHost.settle() = repeat(SETTLE) { turn(0) }

    private fun List<AccessibleElement>.labelled(label: String) = single { it.label == label }

    @Composable
    private fun Spinner() {
        val turning = rememberInfiniteTransition().animateFloat(
            0f, 360f, infiniteRepeatable(tween(500), RepeatMode.Restart),
        )
        Box(Modifier.size(20.dp).graphicsLayer { rotationZ = turning.value }.background(Color.Red))
    }

    @Test
    fun nfr9_an_animation_that_changes_nothing_a_reader_is_told_describes_no_node() {
        val platform = FakePlatform().apply { listening = true }
        val surface = FakeSurface()
        val host = opened(platform, surface) {
            Column {
                BasicText("Loading")
                Spinner()
                Box(Modifier.size(40.dp).semantics { contentDescription = "Cancel" }.clickable(role = Role.Button) {})
            }
        }
        val pushes = platform.pushed.size
        val framesBefore = surface.begun
        repeat(FRAMES) { host.turn(0) }

        assertTrue(surface.begun - framesBefore >= FRAMES / 2, "the spinner did not animate: ${surface.begun - framesBefore} frames")
        assertEquals(emptyList(), host.takeDescribedIds(), "frames that changed nothing a reader is told described nodes")
        assertEquals(pushes, platform.pushed.size, "frames that changed nothing a reader is told pushed to the platform")
        host.close()
    }

    @Test
    fun nfr9_a_changed_label_reaches_the_platform_as_that_one_element() {
        val platform = FakePlatform().apply { listening = true }
        val label = mutableStateOf("Send")
        val host = opened(platform) {
            Column {
                BasicText("Title")
                Box(Modifier.size(40.dp).semantics { contentDescription = label.value }.clickable(role = Role.Button) {})
                BasicText("Footer")
            }
        }
        val before = platform.deltas.size

        label.value = "Sent"
        host.settle()

        assertEquals(before + 1, platform.deltas.size, "one change is one update")
        val (changed, removed) = platform.deltas.last()
        assertEquals(listOf("Sent"), changed.map { it.label }, "the update carries more than the changed control")
        assertEquals(emptyList(), removed)
        assertEquals(host.describeWhole(), platform.pushed.last(), "the whole list after the update is not what a full walk gives")
        host.close()
    }

    @Test
    fun nfr9_a_moved_container_describes_itself_and_what_it_holds_and_nothing_beside_it() {
        val platform = FakePlatform().apply { listening = true }
        val x = mutableStateOf(0)
        val host = opened(platform) {
            Column {
                Box(Modifier.offset { IntOffset(x.value, 0) }.semantics { contentDescription = "Panel" }) {
                    BasicText("Inside")
                }
                BasicText("Beside")
            }
        }
        val beside = platform.pushed.last().labelled("Beside").id
        val panel = platform.pushed.last().labelled("Panel").id
        val inside = platform.pushed.last().labelled("Inside").id

        x.value = 50
        host.settle()

        val described = host.takeDescribedIds().toSet()
        assertTrue(beside !in described, "a control beside the one that moved was described again")
        assertTrue(panel in described && inside in described, "the moved container or what it holds was not described again")
        val (changed, _) = platform.deltas.last()
        assertEquals(setOf("Panel", "Inside"), changed.map { it.label }.toSet())
        assertEquals(50f, platform.pushed.last().labelled("Panel").x, 0.5f)
        assertEquals(host.describeWhole(), platform.pushed.last())
        host.close()
    }

    @Test
    fun nfr9_a_control_moved_in_its_layer_reaches_the_platform_at_its_new_place() {
        val platform = FakePlatform().apply { listening = true }
        val shift = mutableStateOf(0f)
        val host = opened(platform) {
            Box(Modifier.graphicsLayer { translationX = shift.value }.size(40.dp).semantics { contentDescription = "Slide" })
        }
        assertEquals(0f, platform.pushed.last().labelled("Slide").x, 0.5f)

        shift.value = 30f
        host.settle()

        assertEquals(30f, platform.pushed.last().labelled("Slide").x, 0.5f, "a reader is told the control is where it was")
        host.close()
    }

    @Test
    fun nfr9_a_control_that_went_away_reaches_the_platform_as_its_id() {
        val platform = FakePlatform().apply { listening = true }
        val shown = mutableStateOf(true)
        val host = opened(platform) {
            Column {
                BasicText("Stays")
                if (shown.value) BasicText("Goes")
            }
        }
        val goes = platform.pushed.last().labelled("Goes").id

        shown.value = false
        host.settle()

        val (changed, removed) = platform.deltas.last()
        assertEquals(listOf(goes), removed)
        assertTrue(changed.none { it.label == "Stays" }, "a control that did not change was sent again")
        assertTrue(platform.pushed.last().none { it.label == "Goes" })
        host.close()
    }

    @Test
    fun nfr9_a_platform_that_takes_whole_lists_gets_what_a_full_walk_gives_after_every_change() {
        val platform = FakePlatform().apply { listening = true }
        val label = mutableStateOf("One")
        val x = mutableStateOf(0)
        val shown = mutableStateOf(true)
        val host = opened(platform) { Script(label, x, shown) }
        val steps = listOf<() -> Unit>(
            { label.value = "Two" },
            { x.value = 20 },
            { shown.value = false },
            { label.value = "Three"; x.value = 5 },
            { shown.value = true },
            { x.value = 0; shown.value = false; label.value = "Four" },
        )
        for ((i, step) in steps.withIndex()) {
            step()
            host.settle()
            assertEquals(host.describeWhole(), platform.pushed.last(), "after step $i the platform's list is not the tree's")
        }
        host.close()
    }

    @Composable
    private fun Script(label: MutableState<String>, x: MutableState<Int>, shown: MutableState<Boolean>) {
        val text by label
        Column {
            BasicText(text)
            Box(Modifier.offset { IntOffset(x.value, 0) }.semantics { contentDescription = "Moves" }) {
                Column {
                    BasicText("Held")
                    if (shown.value) Box(Modifier.size(10.dp).semantics { contentDescription = "Sometimes" }.clickable {})
                }
            }
            Spinner()
        }
    }

    private companion object {
        const val SETTLE = 3
        const val FRAMES = 30
    }
}
