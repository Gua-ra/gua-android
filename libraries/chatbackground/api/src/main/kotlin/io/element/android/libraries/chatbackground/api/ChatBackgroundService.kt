/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.api

import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.room.JoinedRoom
import kotlinx.coroutines.flow.Flow

interface ChatBackgroundService {
    val retrySignals: Flow<Unit>

    fun preload()

    fun currentTheme(roomId: RoomId): ChatTheme

    fun themeFlow(room: JoinedRoom): Flow<ChatTheme>

    fun isThemeUnderstoodFlow(room: JoinedRoom): Flow<Boolean>

    fun hasOwnThemeFlow(room: JoinedRoom): Flow<Boolean>

    /** Ignores events older than the current theme, because back pagination also delivers historical events. */
    fun onTimelineEvent(roomId: RoomId, eventId: EventId, timestamp: Long, contentJson: String?)

    /** Partial edits fail if the room state cannot be fetched from the homeserver. Photos must already be uploaded. */
    suspend fun set(room: JoinedRoom, edit: ChatThemeEdit, default: ChatThemeDefaultContent): Result<Unit>
}
