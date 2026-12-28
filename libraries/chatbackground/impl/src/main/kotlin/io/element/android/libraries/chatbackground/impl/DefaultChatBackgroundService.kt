/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.impl

import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.chatbackground.api.ChatBackgroundCodec
import io.element.android.libraries.chatbackground.api.ChatBackgroundService
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.chatbackground.api.ChatThemeContent
import io.element.android.libraries.chatbackground.api.ChatThemeDefaultContent
import io.element.android.libraries.chatbackground.api.ChatThemeEdit
import io.element.android.libraries.chatbackground.api.ChatThemeEditTarget
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.room.CHAT_BACKGROUND_EVENT_TYPE
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.StateEventType
import io.element.android.services.appnavstate.api.AppForegroundStateService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap

@SingleIn(SessionScope::class)
@ContributesBinding(SessionScope::class)
class DefaultChatBackgroundService(
    private val matrixClient: MatrixClient,
    private val roomStateClient: RoomStateClient,
    private val cache: ChatBackgroundCache,
    private val appForegroundStateService: AppForegroundStateService,
    @SessionCoroutineScope private val sessionCoroutineScope: CoroutineScope,
) : ChatBackgroundService {
    private data class Slot(
        val stored: StoredChatBackground?,
        /** Bumped by every change from this device, the timeline or the SDK, so a server reply that was in flight can tell it is stale. */
        val localRevision: Long,
        /** The event ID of a change sent from this device that neither the server nor the timeline has confirmed yet. */
        val pendingEventId: String? = null,
    )

    private val mutex = Mutex()
    private val slots = ConcurrentHashMap<RoomId, MutableStateFlow<Slot>>()

    @Volatile
    private var loadedCache: Map<RoomId, StoredChatBackground>? = null
    private val cached = sessionCoroutineScope.async(start = CoroutineStart.LAZY) { cache.load().also { loadedCache = it } }

    // One long subscription without replay: subscribing anew after each failure could emit at once and retry in a loop.
    override val retrySignals: Flow<Unit> = merge(
        matrixClient.roomListService.syncUpdates,
        matrixClient.syncService.isOnline.drop(1).distinctUntilChanged().filter { it }.map { },
    ).shareIn(sessionCoroutineScope, SharingStarted.Eagerly)

    override fun preload() {
        cached.start()
    }

    override fun currentTheme(roomId: RoomId): ChatTheme {
        val stored = slots[roomId]?.value?.stored ?: loadedCache?.get(roomId)
        return ChatBackgroundCodec.decode(stored?.contentJson)
    }

    override fun themeFlow(room: JoinedRoom): Flow<ChatTheme> = channelFlow {
        val slot = slot(room.roomId)
        launch {
            appForegroundStateService.isInForeground.filter { it }.collectLatest {
                while (!refresh(room.roomId)) retrySignals.first()
            }
        }
        launch {
            room.stateEventsFlow(StateEventType.Custom(CHAT_BACKGROUND_EVENT_TYPE)).collect { events ->
                val event = events.firstOrNull { it.stateKey.isEmpty() } ?: return@collect
                val eventId = event.eventId ?: return@collect
                val timestamp = event.timestamp ?: return@collect
                offer(room.roomId, StoredChatBackground(event.contentJson, eventId.value, timestamp))
            }
        }
        slot.map { ChatBackgroundCodec.decode(it.stored?.contentJson) }
            .distinctUntilChanged()
            .collect { send(it) }
    }

    override fun isThemeUnderstoodFlow(room: JoinedRoom): Flow<Boolean> = flow { emitAll(slot(room.roomId)) }
        .map { ChatBackgroundCodec.isUnderstood(it.stored?.contentJson) }
        .distinctUntilChanged()

    override fun hasOwnThemeFlow(room: JoinedRoom): Flow<Boolean> = flow { emitAll(slot(room.roomId)) }
        .map { ChatThemeContent.hasContent(it.stored?.contentJson) }
        .distinctUntilChanged()

    override fun onTimelineEvent(roomId: RoomId, eventId: EventId, timestamp: Long, contentJson: String?) {
        contentJson ?: return
        sessionCoroutineScope.launch {
            offer(roomId, StoredChatBackground(contentJson, eventId.value, timestamp))
        }
    }

    override suspend fun set(room: JoinedRoom, edit: ChatThemeEdit, default: ChatThemeDefaultContent): Result<Unit> {
        if (edit.keepsStoredContent && !refresh(room.roomId)) {
            return Result.failure(IllegalStateException("The chat theme of ${room.roomId} could not be read"))
        }
        val current = slot(room.roomId).value.stored?.contentJson
        val content = ChatThemeContent.applyEdit(current, edit, ChatThemeEditTarget.Room(default))
        if (!ChatThemeContent.isWritable(content)) {
            return Result.failure(IllegalArgumentException("Only an uploaded photo can be a chat theme"))
        }
        return send(room, content)
            .onFailure { Timber.e(it, "Failed to send the chat theme of ${room.roomId}") }
            .map { eventId ->
                update(room.roomId) { current ->
                    // Never the device clock: a clock running ahead would make the next real change look older.
                    val timestamp = (current.stored?.timestamp ?: 0) + 1
                    Slot(StoredChatBackground(content, eventId.value, timestamp), current.localRevision + 1, pendingEventId = eventId.value)
                }
            }
    }

    private suspend fun send(room: JoinedRoom, content: String): Result<EventId> {
        if (room.roomCoroutineScope.isActive) return room.sendStateEventRaw(CHAT_BACKGROUND_EVENT_TYPE, "", content)
        // The screen's room closes with the screen, which can be left while a photo uploads.
        return matrixClient.getJoinedRoom(room.roomId)?.use { it.sendStateEventRaw(CHAT_BACKGROUND_EVENT_TYPE, "", content) }
            ?: Result.failure(IllegalStateException("The room ${room.roomId} could not be opened"))
    }

    /** Whether the server could be read. */
    private suspend fun refresh(roomId: RoomId): Boolean {
        val revisionAtStart = slot(roomId).value.localRevision
        val stored = when (val result = roomStateClient.chatBackground(roomId)) {
            is RoomStateResult.Found -> result.stored
            RoomStateResult.NotFound -> StoredChatBackground(ChatBackgroundCodec.REMOVED_CONTENT, eventId = null, timestamp = 0)
            is RoomStateResult.Failed -> {
                Timber.w(result.cause, "Failed to read the chat background of $roomId")
                return false
            }
        }
        // The server's state wins whatever its timestamp, and is saved even when unchanged to keep the chat recent in the cache.
        update(roomId, saveUnchanged = true) { current ->
            if (current.localRevision != revisionAtStart && current.outlives(stored)) current else current.copy(stored = stored, pendingEventId = null)
        }
        return true
    }

    /** Whether a change seen while [reply] was in flight outlives it: an unconfirmed send from this device, or a newer change. */
    private fun Slot.outlives(reply: StoredChatBackground): Boolean {
        val local = stored ?: return false
        if (local.eventId == reply.eventId) return false
        return pendingEventId != null && local.eventId == pendingEventId || local.timestamp > reply.timestamp
    }

    private suspend fun offer(roomId: RoomId, candidate: StoredChatBackground) {
        update(roomId) { current ->
            val stored = current.stored
            val accepted = when {
                stored == null -> candidate
                // A copy of the same event can predate its redaction, so only its server timestamp is taken.
                candidate.eventId == stored.eventId -> stored.copy(timestamp = candidate.timestamp)
                candidate.timestamp > stored.timestamp -> candidate
                else -> stored
            }
            if (accepted != stored) Slot(accepted, current.localRevision + 1) else current
        }
    }

    private suspend fun update(roomId: RoomId, saveUnchanged: Boolean = false, transform: (Slot) -> Slot) {
        val slot = slot(roomId)
        mutex.withLock {
            val current = slot.value
            val updated = transform(current)
            slot.value = updated
            val stored = updated.stored ?: return
            if (saveUnchanged || stored != current.stored) {
                cache.save(roomId, stored)
            }
        }
    }

    private suspend fun slot(roomId: RoomId): MutableStateFlow<Slot> {
        val cachedBackgrounds = cached.await()
        return mutex.withLock {
            slots.getOrPut(roomId) { MutableStateFlow(Slot(cachedBackgrounds[roomId], localRevision = 0)) }
        }
    }
}
