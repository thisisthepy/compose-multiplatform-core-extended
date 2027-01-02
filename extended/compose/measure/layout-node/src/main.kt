@file:OptIn(
    kotlin.native.runtime.NativeRuntimeApi::class,
    kotlin.ExperimentalStdlibApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package layoutnode

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlin.native.runtime.GC
import kotlin.random.Random
import kotlin.time.TimeSource

// One process measures one executable once. It prints
//   bytes <shape> <screens kept> <live bytes of the Kotlin heap>
//   nodes <shape> <layout nodes in one screen>
//   nanos <step> <median>
// and compare.py puts two executables side by side.

private const val WIDE = 1_000
private const val DEEP = 2_000
private const val TEXT_ROWS = 100
private const val MOVING = 200
private const val REPEATS = 40
private const val WARM_UP = 10

/** One layout node of its own, which places its children on top of each other. */
@Composable
private fun Stack(content: @Composable () -> Unit = {}) {
    Layout(content) { measurables, constraints ->
        var width = 1
        var height = 1
        val placeables = measurables.map { measurable ->
            measurable.measure(constraints).also {
                width = maxOf(width, it.width)
                height = maxOf(height, it.height)
            }
        }
        layout(width, height) { placeables.forEach { it.place(0, 0) } }
    }
}

/** Two texts on one baseline, so the row asks both for the line. */
@Composable
private fun TextRow(row: Int) {
    Layout({
        BasicText("name $row")
        BasicText("value")
    }) { measurables, constraints ->
        val texts = measurables.map { it.measure(constraints) }
        val baseline = texts.maxOf { it[FirstBaseline] }
        layout(texts.sumOf { it.width }, texts.maxOf { it.height } + baseline) {
            var x = 0
            for (text in texts) {
                text.place(x, baseline - text[FirstBaseline])
                x += text.width
            }
        }
    }
}

private class Branch(val children: List<Branch>)

private fun count(branch: Branch): Int = 1 + branch.children.sumOf { count(it) }

/** A tree of [DEEP] nodes whose parents have 1 to 4 children, the same one in every process. */
private val tree: Branch = run {
    val random = Random(502)
    var left = DEEP - 1
    // Level by level, so the last level is what runs out.
    class Open(val children: ArrayList<Open> = ArrayList())
    val root = Open()
    var level = listOf(root)
    while (left > 0) {
        val next = ArrayList<Open>()
        for (parent in level) {
            // Some nodes are leaves on every level; the first of a level always goes on.
            if (next.isNotEmpty() && random.nextInt(100) < 45) continue
            repeat(minOf(left, 1 + random.nextInt(4))) {
                next += Open().also { parent.children += it }
                left -= 1
            }
        }
        level = next
    }
    fun close(open: Open): Branch = Branch(open.children.map { close(it) })
    close(root)
}

@Composable
private fun Nested(branch: Branch) {
    Stack { for (child in branch.children) Nested(child) }
}

private enum class Shape(val nodes: Int, val content: @Composable () -> Unit) {
    Wide(WIDE + 1, { Stack { repeat(WIDE) { Stack() } } }),
    Deep(count(tree), { Nested(tree) }),
    Text(TEXT_ROWS * 3 + 1, { Stack { repeat(TEXT_ROWS) { TextRow(it) } } }),
}

private fun scene(content: @Composable () -> Unit) =
    ImageComposeScene(400, 400, layoutDirection = LayoutDirection.Ltr, content = content)

private fun ImageComposeScene.frame() {
    Snapshot.sendApplyNotifications()
    render().close()
}

private fun liveBytes(): Long {
    // The second collection takes what the first one's cleaners let go of.
    repeat(3) { GC.collect() }
    return GC.lastGCInfo!!.memoryUsageAfter.values.sumOf { it.totalObjectsSizeBytes }
}

private fun bytes(shape: Shape) {
    // What the first screen of a shape makes for the whole process, such as the fonts.
    scene(shape.content).run { frame(); close() }
    val kept = ArrayList<ImageComposeScene>()
    println("bytes $shape 0 ${liveBytes()}")
    for (target in listOf(1, 10)) {
        while (kept.size < target) kept += scene(shape.content).apply { frame() }
        println("bytes $shape $target ${liveBytes()}")
    }
    kept.forEach { it.close() }
}

/** The median of [REPEATS] runs of [step], each on what [prepare] made just before it. */
private fun nanos(name: String, prepare: () -> ImageComposeScene?, step: (ImageComposeScene?) -> ImageComposeScene) {
    val took = ArrayList<Long>()
    repeat(WARM_UP + REPEATS) { round ->
        val before = prepare()
        val begun = TimeSource.Monotonic.markNow()
        val after = step(before)
        val time = begun.elapsedNow().inWholeNanoseconds
        after.close()
        if (round >= WARM_UP) took += time
    }
    took.sort()
    println("nanos $name ${(took[REPEATS / 2 - 1] + took[REPEATS / 2]) / 2}")
}

fun main() {
    for (shape in Shape.entries) println("nodes $shape ${shape.nodes}")
    for (shape in Shape.entries) bytes(shape)

    for (shape in Shape.entries) {
        nanos("build-$shape", { null }) { scene(shape.content).apply { frame() } }
        // Every node is measured again, as the constraints reach all of them.
        nanos("layout-again-$shape", { scene(shape.content).apply { frame() } }) { ready ->
            ready!!.constraints = Constraints(maxWidth = 380, maxHeight = 380)
            ready.apply { frame() }
        }
    }

    // One parent whose children change one at a time, with a frame after each change.
    var items = mutableStateOf(emptyList<Int>())
    fun list(first: List<Int>): ImageComposeScene {
        val state = mutableStateOf(first)
        items = state
        return scene { Stack { for (item in state.value) key(item) { Stack() } } }.apply { frame() }
    }
    val all = List(MOVING) { it }
    nanos("add-one-at-a-time", { list(emptyList()) }) { ready ->
        for (size in 1..MOVING) {
            items.value = all.subList(0, size)
            ready!!.frame()
        }
        ready!!
    }
    nanos("move-one-at-a-time", { list(all) }) { ready ->
        repeat(MOVING) {
            items.value = items.value.drop(1) + items.value.first()
            ready!!.frame()
        }
        ready!!
    }
    nanos("remove-one-at-a-time", { list(all) }) { ready ->
        repeat(MOVING) {
            items.value = items.value.drop(1)
            ready!!.frame()
        }
        ready!!
    }
}
