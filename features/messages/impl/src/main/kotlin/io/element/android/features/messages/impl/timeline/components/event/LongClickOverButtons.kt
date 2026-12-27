/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components.event

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Runs [onLongClick] when a button inside a message is held. A button takes the press from the bubble, whose own long click then never runs, and counts
 * the release as a click.
 */
internal fun Modifier.longClickOverButtons(onLongClick: (() -> Unit)?): Modifier =
    if (onLongClick == null) this else this then LongClickOverButtonsElement(onLongClick)

private data class LongClickOverButtonsElement(
    val onLongClick: () -> Unit,
) : ModifierNodeElement<LongClickOverButtonsNode>() {
    override fun create() = LongClickOverButtonsNode(onLongClick)

    override fun update(node: LongClickOverButtonsNode) {
        node.onLongClick = onLongClick
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "longClickOverButtons"
    }
}

private class LongClickOverButtonsNode(
    var onLongClick: () -> Unit,
) : DelegatingNode(), CompositionLocalConsumerModifierNode {
    init {
        delegate(
            SuspendingPointerInputModifierNode {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Only a button consumes the press. Anywhere else the bubble still gets it and runs its own long click.
                    if (down.isConsumed && awaitLongPressOrCancellation(down.id) != null) {
                        currentValueOf(LocalHapticFeedback).performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                        consumeUntilUp()
                    }
                }
            }
        )
    }

    /** The initial pass comes before the button, which drops its click once the pointer is consumed. */
    private suspend fun AwaitPointerEventScope.consumeUntilUp() {
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}
