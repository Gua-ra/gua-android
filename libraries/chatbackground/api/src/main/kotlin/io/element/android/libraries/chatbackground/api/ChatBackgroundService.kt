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
    fun preload()

    fun currentBackground(roomId: RoomId): ChatBackground

    fun backgroundFlow(room: JoinedRoom): Flow<ChatBackground>

    /** Ignores events older than the current background, because back pagination also delivers historical events. */
    fun onTimelineEvent(roomId: RoomId, eventId: EventId, timestamp: Long, contentJson: String?)

    /** Photos must already be uploaded. */
    suspend fun set(room: JoinedRoom, background: ChatBackground): Result<Unit>
}
