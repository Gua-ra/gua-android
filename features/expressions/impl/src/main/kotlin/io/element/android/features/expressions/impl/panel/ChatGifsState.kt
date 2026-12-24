/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.compose.runtime.Immutable
import io.element.android.features.expressions.impl.gif.ChatGif
import io.element.android.libraries.matrix.api.core.RoomId
import kotlinx.collections.immutable.ImmutableList

data class ChatGifsState(
    val content: ChatGifsContent,
    val hasEntries: Boolean,
    val hiddenChatCount: Int,
    val eventSink: (ChatGifsEvent) -> Unit,
)

@Immutable
sealed interface ChatGifsContent {
    data object Loading : ChatGifsContent

    data object Error : ChatGifsContent

    data class Loaded(
        val items: ImmutableList<ChatGif>,
        val hasNext: Boolean,
        val isLoadingMore: Boolean,
    ) : ChatGifsContent
}

sealed interface ChatGifsEvent {
    data object LoadMore : ChatGifsEvent

    data object Retry : ChatGifsEvent

    data class HideChat(val roomId: RoomId) : ChatGifsEvent

    data object ShowHiddenChats : ChatGifsEvent

    data object Clear : ChatGifsEvent
}
