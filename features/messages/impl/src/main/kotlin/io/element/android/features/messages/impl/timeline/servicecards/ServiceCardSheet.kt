/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.servicecards

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.element.android.features.messages.impl.MessagesState
import io.element.android.features.messages.impl.messagecomposer.MessageComposerEvent
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetRenderer

/** What the cards of this conversation open above it. A receipt goes the way of an attachment, so it needs the composer. */
@Composable
internal fun ServiceCardSheet(
    renderer: ServiceCardSheetRenderer,
    state: MessagesState,
    onOpenUrl: (String) -> Unit,
) {
    val hasComposer = state.userEventPermissions.canSendMessage && state.successorRoom == null
    renderer.Render(
        state = state.serviceCardSheetState,
        onOpenUrl = onOpenUrl,
        onSendReceipt = if (hasComposer) {
            { serviceLocale -> state.composerState.eventSink(MessageComposerEvent.AddReceipt(serviceLocale)) }
        } else {
            null
        },
        modifier = Modifier,
    )
}
