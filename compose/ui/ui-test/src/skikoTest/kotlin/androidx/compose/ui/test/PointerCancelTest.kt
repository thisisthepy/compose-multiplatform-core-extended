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

package androidx.compose.ui.test

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * extended: cancel() in performTouchInput and performMouseInput reaches the content as a
 * cancellation, as Android's ACTION_CANCEL does (#196).
 */
@OptIn(ExperimentalTestApi::class)
class PointerCancelTest {

    private class Recorder {
        val changes = mutableListOf<PointerInputChange>()
        var pressCount = 0
        var released: Boolean? = null
        var tapped = false
    }

    private fun Modifier.record(recorder: Recorder): Modifier = this
        .pointerInput(recorder) {
            awaitPointerEventScope {
                while (true) {
                    recorder.changes += awaitPointerEvent().changes
                }
            }
        }
        .pointerInput(recorder) {
            detectTapGestures(
                onPress = {
                    recorder.pressCount++
                    recorder.released = tryAwaitRelease()
                },
                onTap = { recorder.tapped = true }
            )
        }

    private fun ComposeUiTest.setRecordedContent(recorder: Recorder) {
        setContent {
            Box(Modifier.testTag("target").size(100.dp).record(recorder))
        }
    }

    private fun Recorder.assertCancelled() {
        val last = assertNotNull(changes.lastOrNull(), "No pointer event was received")
        assertTrue(last.changedToUpIgnoreConsumed(), "The last change is not an up: $last")
        assertTrue(last.isConsumed, "A cancel's up comes consumed: $last")
        assertEquals(1, pressCount, "onPress count")
        assertEquals(false, released, "tryAwaitRelease() must report a cancellation")
        assertFalse(tapped, "A cancelled press must not tap")
    }

    @Test
    fun touchCancelCancelsTheGesture() = runComposeUiTest {
        val recorder = Recorder()
        setRecordedContent(recorder)

        onNodeWithTag("target").performTouchInput {
            down(center)
            cancel()
        }
        waitForIdle()

        recorder.assertCancelled()
    }

    @Test
    fun mouseCancelCancelsTheGesture() = runComposeUiTest {
        val recorder = Recorder()
        setRecordedContent(recorder)

        onNodeWithTag("target").performMouseInput {
            press()
            cancel()
        }
        waitForIdle()

        recorder.assertCancelled()
    }

    @Test
    fun mouseMoveAfterCancelIsNotAPress() = runComposeUiTest {
        val recorder = Recorder()
        setRecordedContent(recorder)

        onNodeWithTag("target").performMouseInput {
            press()
            cancel()
        }
        waitForIdle()
        val cancelled = recorder.changes.size

        onNodeWithTag("target").performMouseInput {
            moveBy(Offset(5f, 5f))
        }
        waitForIdle()

        val after = recorder.changes.drop(cancelled)
        assertTrue(after.isNotEmpty(), "The move after the cancel was not received")
        assertTrue(after.none { it.pressed }, "A move after a cancel must not be pressed: $after")
        assertTrue(after.none { it.changedToDownIgnoreConsumed() }, "A move started a press: $after")
        assertEquals(1, recorder.pressCount, "onPress count")
    }

    @Test
    fun mousePressAfterCancelStartsANewGesture() = runComposeUiTest {
        val recorder = Recorder()
        setRecordedContent(recorder)

        onNodeWithTag("target").performMouseInput {
            press()
            cancel()
            press()
            release()
        }
        waitForIdle()

        assertEquals(2, recorder.pressCount, "onPress count")
        assertEquals(true, recorder.released, "The second press is released, not cancelled")
        assertTrue(recorder.tapped, "The second press taps")
    }
}
