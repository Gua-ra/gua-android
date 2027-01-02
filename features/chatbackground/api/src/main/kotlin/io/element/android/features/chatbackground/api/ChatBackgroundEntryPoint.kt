/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.chatbackground.api

import com.bumble.appyx.core.modality.BuildContext
import com.bumble.appyx.core.node.Node
import io.element.android.libraries.architecture.FeatureEntryPoint

interface ChatBackgroundEntryPoint : FeatureEntryPoint {
    /** Creates a room-scoped node. [parentNode] must provide the room's dependency graph. */
    fun createNode(
        parentNode: Node,
        buildContext: BuildContext,
    ): Node

    fun createDefaultNode(
        parentNode: Node,
        buildContext: BuildContext,
    ): Node
}
