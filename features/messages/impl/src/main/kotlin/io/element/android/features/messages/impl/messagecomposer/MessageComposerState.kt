/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2022-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.messagecomposer

import android.os.Parcelable
import androidx.compose.runtime.Stable
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.textcomposer.mentions.ResolvedSuggestion
import io.element.android.libraries.textcomposer.model.MessageComposerMode
import io.element.android.libraries.textcomposer.model.TextEditorState
import io.element.android.wysiwyg.display.TextDisplay
import kotlinx.collections.immutable.ImmutableList
import kotlinx.parcelize.Parcelize

@Stable
data class MessageComposerState(
    val textEditorState: TextEditorState,
    val isFullScreen: Boolean,
    val mode: MessageComposerMode,
    val isInThreadTimeline: Boolean,
    val showAttachmentSourcePicker: Boolean,
    /** GUA FORK: set while the attachment sheet and its pickers are for a receipt. */
    val receipt: ComposerReceipt?,
    val showTextFormatting: Boolean,
    val canShareLocation: Boolean,
    val suggestions: ImmutableList<ResolvedSuggestion>,
    val resolveMentionDisplay: (String, String) -> TextDisplay,
    val resolveAtRoomMentionDisplay: () -> TextDisplay,
    val slashCommandAction: AsyncAction<Unit>,
    val eventSink: (MessageComposerEvent) -> Unit,
)

/** GUA FORK: a receipt for a service's card, which is picked and previewed in [serviceLocale], or in the app language without one. */
@Parcelize
data class ComposerReceipt(val serviceLocale: ServiceLocale?) : Parcelable
