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

import androidx.compose.ui.InternalComposeUiApi
import kotlin.jvm.JvmField

/** The parts of a frame that run one after the other. */
@InternalComposeUiApi
enum class SceneFramePhase {
    /** Recomposition, with the frame callbacks and the work waiting to run before it. */
    Compose,

    /** Measuring and placing. A frame has it twice: drawing settles the layout before it starts. */
    Layout,

    /** Drawing, and handing what was drawn to the GPU where the window reports it. */
    Draw,

    /** Handing the drawn buffer to the display, where the window reports it. */
    Present,
}

/** Told where each phase of a frame starts and ends, on the thread that draws. */
@InternalComposeUiApi
interface SceneFramePhaseListener {
    fun onPhaseStart(phase: SceneFramePhase)
    fun onPhaseEnd(phase: SceneFramePhase)
}

/**
 * Where a frame's phases are reported. There is one listener for every scene, because whoever
 * measures a window the toolkit draws has no reference to its scene. With no listener, a phase
 * costs the read of one field.
 */
@InternalComposeUiApi
object SceneFramePhases {
    /** Set and called on the thread that draws. */
    @JvmField
    var listener: SceneFramePhaseListener? = null

    /** Runs [block] as [phase]. The end is reported to the listener the start was, even when [block] throws. */
    inline fun <T> run(phase: SceneFramePhase, block: () -> T): T {
        val told = listener
        told?.onPhaseStart(phase)
        try {
            return block()
        } finally {
            told?.onPhaseEnd(phase)
        }
    }
}
