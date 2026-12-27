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
    /** Emits when a failed read is worth another try: after each sync update, and when the server can be reached again. */
    val retrySignals: Flow<Unit>

    fun preload()

    /** The chat's own theme last known for [roomId], without waiting: no theme until the cache has loaded. */
    fun currentTheme(roomId: RoomId): ChatTheme

    /** The cached theme first, then the server's, then every newer local change; the server is read again on each return to the foreground. */
    fun themeFlow(room: JoinedRoom): Flow<ChatTheme>

    fun isThemeUnderstoodFlow(room: JoinedRoom): Flow<Boolean>

    fun hasOwnThemeFlow(room: JoinedRoom): Flow<Boolean>

    /** Applies only if newer than the current theme, so old events reached by scrolling back are ignored. */
    fun onTimelineEvent(roomId: RoomId, eventId: EventId, timestamp: Long, contentJson: String?)

    /**
     * Edits the chat's stored content, or [default] when it has none, and applies it locally once the server accepts.
     * An edit that keeps part of the stored content reads it from the server first, and fails without it.
     * A photo must be uploaded first.
     */
    suspend fun set(room: JoinedRoom, edit: ChatThemeEdit, default: ChatThemeDefaultContent): Result<Unit>
}
