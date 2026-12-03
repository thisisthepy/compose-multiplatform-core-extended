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

import androidx.compose.ui.InternalComposeUiApi

/**
 * The semantics nodes a layout change can have moved, for a platform that keeps what it told
 * the system about each node and wants to update only those
 * ([androidx.compose.ui.platform.PlatformContext.SemanticsOwnerListener.onLayoutChange] names a
 * layout node, which often carries no semantics of its own).
 *
 * Walks down from the layout node with [layoutNodeId]. Each node whose id [known] accepts is
 * passed to [block], and the walk goes no deeper below it: its descendants moved with it, and
 * the caller describes them from it. Nodes [known] does not accept, such as nodes without
 * semantics or nodes merged into a parent, are passed through. Nothing is called when no layout
 * node has that id any more.
 */
@InternalComposeUiApi
public fun SemanticsOwner.forEachSemanticsNodeMovedBy(
    layoutNodeId: Int,
    known: (Int) -> Boolean,
    block: (Int) -> Unit,
) {
    val start = this[layoutNodeId] ?: return
    val pending = ArrayList<SemanticsInfo>()
    pending.add(start)
    while (pending.isNotEmpty()) {
        val info = pending.removeAt(pending.lastIndex)
        if (known(info.semanticsId)) {
            block(info.semanticsId)
        } else {
            val children = info.childrenInfo
            for (i in children.indices.reversed()) pending.add(children[i])
        }
    }
}
