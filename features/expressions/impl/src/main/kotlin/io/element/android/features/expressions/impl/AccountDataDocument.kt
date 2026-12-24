/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl

import io.element.android.features.expressions.api.parseJsonObject
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.roomlist.RoomListService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds

internal val ACCOUNT_DATA_REFRESH_INTERVAL = 5.seconds
internal val ACCOUNT_DATA_ECHO_TIMEOUT = 30.seconds
internal val ACCOUNT_DATA_SYNC_TIMEOUT = 10.seconds

/**
 * One global account data event, kept as its raw JSON so edits keep what this version does not know.
 * It is read like `global.gua.chat_theme`: from the cache, then the store at start and after syncs,
 * with optimistic edits that roll back when the write fails.
 */
internal class AccountDataDocument(
    private val eventType: String,
    private val matrixClient: MatrixClient,
    private val cache: AccountDataCache,
    private val sessionCoroutineScope: CoroutineScope,
) {
    private val state = MutableStateFlow(EMPTY)
    val content: StateFlow<JsonObject> = state.asStateFlow()

    private val started = AtomicBoolean(false)
    private val lock = Any()

    // Guarded by lock.
    private var requestCount = 0L
    private var writesInFlight = 0
    private var lastEdit: Job? = null
    private var lastWrite: Job? = null
    private var readCount = 0L
    private var latestRead = 0L
    private var hasSkippedRead = false

    /** The contents the server accepted, oldest first, until the store has caught up with them. */
    private var recentWrites = emptyList<JsonObject>()
    private var isNewestWriteEchoed = false

    /** What the store held besides this device's writes while they were pending. */
    private var otherContents = emptyList<JsonObject>()
    private var restartedSinceWrite = false
    private var isEchoOverdue = false
    private var hasSyncedSinceOverdue = false
    private var lastStored = EMPTY
    private var isKnown = false

    fun preload() {
        if (!started.compareAndSet(false, true)) return
        sessionCoroutineScope.launch {
            val cached = cache.load(eventType)?.let(::parseJsonObject)
            synchronized(lock) {
                if (!isKnown && cached != null) {
                    lastStored = cached
                    state.value = cached
                }
            }
            refresh(isAfterSync = false)
        }
        val roomListService = matrixClient.roomListService
        // The SDK cannot observe a custom account data type, so the local store is read again after syncs.
        val refreshRequests = Channel<Unit>(Channel.CONFLATED)
        merge(
            roomListService.syncUpdates,
            roomListService.state
                .onEach { if (it != RoomListService.State.Running) synchronized(lock) { restartedSinceWrite = true } }
                .filter { it == RoomListService.State.Running }
                .map { },
        )
            .onEach {
                // Noted here because the refresh can run seconds later, when an older sync would pass for a newer one.
                synchronized(lock) { if (isEchoOverdue) hasSyncedSinceOverdue = true }
                refreshRequests.trySend(Unit)
            }
            .launchIn(sessionCoroutineScope)
        sessionCoroutineScope.launch {
            refreshRequests.consumeEach {
                refresh(isAfterSync = true)
                delay(ACCOUNT_DATA_REFRESH_INTERVAL)
            }
        }
    }

    /**
     * Shows the edit at once; a failed write puts the stored content back. [edit] may throw to refuse,
     * or return the content it was given to leave it as it is.
     * A write replaces the whole event, so the edit starts from the store and not from the last refresh,
     * and waits for the store to hold what other devices changed while this one was offline.
     */
    suspend fun update(edit: (JsonObject) -> JsonObject): Result<Unit> {
        // Takes its place in line before anything suspends: edits that wait for the same sync resume together.
        // In the session's scope, because the screen that asked can close during the wait.
        val startedWrite = synchronized(lock) {
            val previousEdit = lastEdit
            sessionCoroutineScope.async {
                val isSynced = waitForSync()
                previousEdit?.join()
                // The connection can have been lost while the previous edit waited for a write.
                if (isSynced && isRoomListSynced()) startWrite(edit) else Result.failure(notSynced())
            }.also { lastEdit = it }
        }
        return startedWrite.await().fold(onSuccess = { it.await() }, onFailure = { Result.failure(it) })
    }

    private fun isRoomListSynced() = matrixClient.roomListService.state.value == RoomListService.State.Running

    private fun notSynced() = IllegalStateException("Not synced, so $eventType may be out of date")

    private suspend fun waitForSync(): Boolean = withTimeoutOrNull(ACCOUNT_DATA_SYNC_TIMEOUT) {
        matrixClient.roomListService.state.first { it == RoomListService.State.Running }
    } != null

    private suspend fun startWrite(edit: (JsonObject) -> JsonObject): Result<Deferred<Result<Unit>>> {
        while (true) {
            refresh(isAfterSync = false).onFailure { return Result.failure(it) }
            val pendingWrite = synchronized(lock) {
                // A write that failed since the read was skipped leaves older content behind, so the store is read again.
                if (hasSkippedRead && writesInFlight == 0) return@synchronized null
                val content = runCatchingExceptions { edit(state.value) }.getOrElse { return Result.failure(it) }
                if (content !== state.value) return Result.success(enqueueWrite(content))
                if (writesInFlight == 0) return Result.success(CompletableDeferred(Result.success(Unit)))
                lastWrite
            }
            // What makes the edit unnecessary is only shown so far, and goes away if its write fails.
            if (pendingWrite != null) {
                pendingWrite.join()
                // That write can have failed because the connection was lost.
                if (!waitForSync()) return Result.failure(notSynced())
            }
        }
    }

    /** Called with the lock held: the last write to reach the server must be the newest edit. */
    private fun enqueueWrite(content: JsonObject): Deferred<Result<Unit>> {
        val request = ++requestCount
        writesInFlight++
        isKnown = true
        state.value = content
        val previousWrite = lastWrite
        return sessionCoroutineScope.async {
            previousWrite?.join()
            write(content, request)
        }.also { lastWrite = it }
    }

    private suspend fun write(content: JsonObject, request: Long): Result<Unit> {
        val json = content.toString()
        // Clearing writes {}: MSC3391 deletion is off on Gua's servers.
        val result = matrixClient.setAccountData(eventType, json)
        val mustReadAgain = synchronized(lock) {
            writesInFlight--
            result
                .onSuccess {
                    if (recentWrites.isEmpty()) otherContents = otherContents + lastStored
                    recentWrites = recentWrites + content
                    isNewestWriteEchoed = false
                    restartedSinceWrite = false
                    isEchoOverdue = false
                    hasSyncedSinceOverdue = false
                    lastStored = content
                }
                .onFailure {
                    Timber.e(it, "Failed to store $eventType")
                    if (request == requestCount) state.value = lastStored
                }
            hasSkippedRead && writesInFlight == 0
        }
        if (result.isSuccess) {
            cache.save(eventType, json)
            sessionCoroutineScope.launch {
                delay(ACCOUNT_DATA_ECHO_TIMEOUT)
                synchronized(lock) { if (recentWrites.lastOrNull() === content) isEchoOverdue = true }
            }
        }
        if (mustReadAgain) refresh(isAfterSync = false)
        return result
    }

    private suspend fun refresh(isAfterSync: Boolean): Result<Unit> {
        // Both taken before the read: a sync or a write that lands during it may not be in what it returns.
        val (read, settledWrites) = synchronized(lock) {
            val hasRestarted = restartedSinceWrite && isRoomListSynced()
            ++readCount to recentWrites.takeIf { hasSyncedSinceOverdue || hasRestarted }
        }
        val json = matrixClient.getAccountData(eventType).getOrElse { return Result.failure(it) }
        // Before a sync the store may have been cleared, so only a stored value replaces the cached one.
        val stored = if (json == null && !isAfterSync) null else parseJsonObject(json)
        if (applyStored(stored, read, settledWrites)) cache.save(eventType, stored.toString())
        return Result.success(Unit)
    }

    /**
     * Reads can be stale until this device's writes are echoed back or the room list restarts.
     * The echo never shows when another device writes before the next read, so a sync settles it after a while.
     */
    private fun applyStored(value: JsonObject?, read: Long, settledWrites: List<JsonObject>?): Boolean = synchronized(lock) {
        // Edits and refreshes read on their own, so an older read can finish last.
        if (read <= latestRead) return false
        latestRead = read
        if (value != null && value != state.value) otherContents = otherContents + value
        if (writesInFlight > 0) {
            hasSkippedRead = true
            return false
        }
        hasSkippedRead = false
        if (value == null) return false
        val hasCaughtUp = when {
            recentWrites.isEmpty() || settledWrites === recentWrites -> true
            // Undoing an edit writes earlier content again, so this may not be the echo yet, and the edit itself may still follow.
            value == recentWrites.last() -> value !in otherContents && value !in recentWrites.dropLast(1)
            isNewestWriteEchoed && value !in recentWrites -> true
            else -> return false
        }
        if (hasCaughtUp) {
            recentWrites = emptyList()
            otherContents = emptyList()
        } else {
            isNewestWriteEchoed = true
        }
        isKnown = true
        val changed = value != lastStored
        lastStored = value
        state.value = value
        changed
    }

    private companion object {
        val EMPTY = JsonObject(emptyMap())
    }
}
