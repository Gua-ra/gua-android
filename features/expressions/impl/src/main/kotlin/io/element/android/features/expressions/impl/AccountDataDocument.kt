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

    /** Writes accepted by the homeserver but not yet returned by the local store, oldest first. */
    private var recentWrites = emptyList<JsonObject>()
    private var isNewestWriteEchoed = false

    /**
     * Store contents observed before the latest write was echoed.
     * If the latest write equals one of them, a matching read does not confirm the echo.
     */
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
        // The SDK cannot observe custom account data types. Read the local store again after each sync.
        val refreshRequests = Channel<Unit>(Channel.CONFLATED)
        merge(
            roomListService.syncUpdates,
            roomListService.state
                .onEach { if (it != RoomListService.State.Running) synchronized(lock) { restartedSinceWrite = true } }
                .filter { it == RoomListService.State.Running }
                .map { },
        )
            .onEach {
                // Record the sync on receipt. The refresh is throttled and may run after the echo timeout even if the sync preceded it.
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
     * Applies [edit] to synced content. An account data write replaces the whole event, including changes from other devices.
     * [edit] may throw to abort, or return its argument to skip the write.
     */
    suspend fun update(edit: (JsonObject) -> JsonObject): Result<Unit> {
        // Chain the edit before suspending. Edits waiting for the same sync would otherwise resume in an undefined order.
        // Use the session scope, because the screen may close while waiting.
        val startedWrite = synchronized(lock) {
            val previousEdit = lastEdit
            sessionCoroutineScope.async {
                val isSynced = waitForSync()
                previousEdit?.join()
                // Recheck, because sync may stop while the previous edit is pending.
                if (isSynced && isRoomListSynced()) startWrite(edit) else Result.failure(notSynced())
            }.also { lastEdit = it }
        }
        return startedWrite.await().fold(onSuccess = { it.await() }, onFailure = { Result.failure(it) })
    }

    private fun isRoomListSynced() = matrixClient.roomListService.state.value == RoomListService.State.Running

    private fun notSynced() = IllegalStateException("The room list is not synced; $eventType may be outdated")

    private suspend fun waitForSync(): Boolean = withTimeoutOrNull(ACCOUNT_DATA_SYNC_TIMEOUT) {
        matrixClient.roomListService.state.first { it == RoomListService.State.Running }
    } != null

    private suspend fun startWrite(edit: (JsonObject) -> JsonObject): Result<Deferred<Result<Unit>>> {
        while (true) {
            refresh(isAfterSync = false).onFailure { return Result.failure(it) }
            val pendingWrite = synchronized(lock) {
                // After a skipped read and a failed write, the content may be outdated. Refresh it before applying the edit.
                if (hasSkippedRead && writesInFlight == 0) return@synchronized null
                val content = runCatchingExceptions { edit(state.value) }.getOrElse { return Result.failure(it) }
                if (content !== state.value) return Result.success(enqueueWrite(content))
                if (writesInFlight == 0) return Result.success(CompletableDeferred(Result.success(Unit)))
                lastWrite
            }
            // The edit is a no-op on the optimistic content. Re-evaluate it after the pending write, which may fail.
            if (pendingWrite != null) {
                pendingWrite.join()
                if (!waitForSync()) return Result.failure(notSynced())
            }
        }
    }

    /** Callers must hold [lock]. Writes are serialized to ensure that the newest edit reaches the homeserver last. */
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
        // MSC3391 account data deletion is disabled on Gua servers. `{}` clears the content.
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
        // Capture the sync and write state before the read. The result may not include a sync or write that completes during the read.
        val (read, settledWrites) = synchronized(lock) {
            val hasRestarted = restartedSinceWrite && isRoomListSynced()
            ++readCount to recentWrites.takeIf { hasSyncedSinceOverdue || hasRestarted }
        }
        val json = matrixClient.getAccountData(eventType).getOrElse { return Result.failure(it) }
        // Without a preceding sync, a missing value may be caused by a cleared store. Keep the cached value.
        val stored = if (json == null && !isAfterSync) null else parseJsonObject(json)
        if (applyStored(stored, read, settledWrites)) cache.save(eventType, stored.toString())
        return Result.success(Unit)
    }

    /**
     * Ignores reads until the store returns the writes of this device.
     * If a write from another device replaces the echo, a sync restart or a sync after the echo timeout ends the wait.
     */
    private fun applyStored(value: JsonObject?, read: Long, settledWrites: List<JsonObject>?): Boolean = synchronized(lock) {
        // Reads run concurrently and may complete out of order.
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
            // If the edit restored earlier content, the store may still hold the old copy. A match does not confirm the echo in that case.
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
