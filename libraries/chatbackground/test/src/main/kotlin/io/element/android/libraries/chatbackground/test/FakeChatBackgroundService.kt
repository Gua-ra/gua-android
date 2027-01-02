/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.test

import io.element.android.libraries.chatbackground.api.ChatBackgroundCodec
import io.element.android.libraries.chatbackground.api.ChatBackgroundService
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.chatbackground.api.ChatThemeContent
import io.element.android.libraries.chatbackground.api.ChatThemeDefaultContent
import io.element.android.libraries.chatbackground.api.ChatThemeEdit
import io.element.android.libraries.chatbackground.api.ChatThemeEditTarget
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.room.JoinedRoom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeChatBackgroundService(
    initialTheme: ChatTheme = ChatTheme.STOCK,
    private val setResult: (ChatTheme) -> Result<Unit> = { Result.success(Unit) },
    initialContent: String? = null,
) : ChatBackgroundService {
    val theme = MutableStateFlow(initialContent?.let(ChatBackgroundCodec::decode) ?: initialTheme)
    val content = MutableStateFlow(initialContent ?: ChatBackgroundCodec.encode(initialTheme))
    val timelineEvents = mutableListOf<TimelineEvent>()
    val sentEdits = mutableListOf<ChatThemeEdit>()
    val sentContents = mutableListOf<String>()
    val sentThemes = mutableListOf<ChatTheme>()

    override val retrySignals = MutableSharedFlow<Unit>()

    data class TimelineEvent(val roomId: RoomId, val eventId: EventId, val timestamp: Long, val contentJson: String?)

    override fun preload() = Unit

    override fun currentTheme(roomId: RoomId): ChatTheme = theme.value

    override fun themeFlow(room: JoinedRoom): Flow<ChatTheme> = theme

    override fun isThemeUnderstoodFlow(room: JoinedRoom): Flow<Boolean> = content.map { ChatBackgroundCodec.isUnderstood(it) }

    override fun hasOwnThemeFlow(room: JoinedRoom): Flow<Boolean> = content.map { ChatThemeContent.hasContent(it) }

    override fun onTimelineEvent(roomId: RoomId, eventId: EventId, timestamp: Long, contentJson: String?) {
        timelineEvents += TimelineEvent(roomId, eventId, timestamp, contentJson)
    }

    override suspend fun set(room: JoinedRoom, edit: ChatThemeEdit, default: ChatThemeDefaultContent): Result<Unit> {
        val written = ChatThemeContent.applyEdit(content.value, edit, ChatThemeEditTarget.Room(default))
        val writtenTheme = ChatBackgroundCodec.decode(written)
        sentEdits += edit
        sentContents += written
        sentThemes += writtenTheme
        return setResult(writtenTheme).onSuccess {
            content.value = written
            theme.value = writtenTheme
        }
    }
}
