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

package androidx.compose.ui.scene

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.SkikoComposeTestBase
import androidx.compose.ui.graphics.Canvas as GraphicsCanvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.FrameRecomposer
import androidx.compose.ui.unit.IntSize
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(InternalComposeUiApi::class)
class SceneFramePhasesTest : SkikoComposeTestBase() {

    private class Heard : SceneFramePhaseListener {
        val calls = mutableListOf<String>()
        override fun onPhaseStart(phase: SceneFramePhase) { calls += "+$phase" }
        override fun onPhaseEnd(phase: SceneFramePhase) { calls += "-$phase" }
    }

    @AfterTest
    fun stopListening() {
        SceneFramePhases.listener = null
    }

    @Test
    fun aFrameReportsItsPhasesInOrder() = runTest(StandardTestDispatcher()) {
        val recomposer = FrameRecomposer(coroutineContext)
        val heard = Heard()
        CanvasLayersComposeScene(frameRecomposer = recomposer, size = IntSize(100, 100)).use { scene ->
            scene.setContent {
                Canvas(Modifier.fillMaxSize()) { heard.calls += "content drawn" }
            }
            SceneFramePhases.listener = heard

            recomposer.performFrame(0L)
            scene.measureAndLayout()
            scene.draw(GraphicsCanvas(ImageBitmap(100, 100)))

            SceneFramePhases.listener = null
        }
        recomposer.close()
        assertEquals(
            listOf(
                "+Compose", "-Compose",
                "+Layout", "-Layout",
                "+Layout", "-Layout",
                "+Draw", "content drawn", "-Draw",
            ),
            heard.calls,
        )
    }

    @Test
    fun aPhaseThatThrowsEndsForTheListenerItStartedFor() {
        val first = Heard()
        val second = Heard()
        SceneFramePhases.listener = first
        assertFailsWith<IllegalStateException> {
            SceneFramePhases.run(SceneFramePhase.Draw) {
                SceneFramePhases.listener = second
                error("the content threw")
            }
        }
        assertEquals(listOf("+Draw", "-Draw"), first.calls)
        assertEquals(emptyList(), second.calls)
    }
}
