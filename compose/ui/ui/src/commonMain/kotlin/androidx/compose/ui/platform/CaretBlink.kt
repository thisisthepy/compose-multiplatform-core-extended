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

package androidx.compose.ui.platform

import androidx.compose.ui.InternalComposeUiApi

/**
 * How often a text caret has gone on or off by itself.
 *
 * A window that gives memory back once it has been still for a while reads this to tell a frame
 * that only shows a blink from one that shows something new: without it, a focused text field
 * draws twice a second and its window is never still. A caret shown again because the user typed
 * is not a blink and is not counted.
 *
 * Read and written on the thread the interface runs on. It is one count for the process, so where
 * two windows draw at once, a blink in one can be taken for a blink in the other. That moves the
 * moment memory is given back, never what is drawn.
 */
@InternalComposeUiApi
public object CaretBlink {
    /** The blinks so far. Only a change of it means anything. */
    public var count: Long = 0L
        private set

    /** A caret went on or off by itself; called just before the frame that shows it is asked for. */
    public fun blinked() {
        count++
    }
}
