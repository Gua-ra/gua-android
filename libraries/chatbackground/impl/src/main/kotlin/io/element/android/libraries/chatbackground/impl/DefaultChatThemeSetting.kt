/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.impl

import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundCodec
import io.element.android.libraries.chatbackground.api.ChatBackgroundPhotoUpload
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.chatbackground.api.ChatThemeContent
import io.element.android.libraries.chatbackground.api.ChatThemeDefaultContent
import io.element.android.libraries.chatbackground.api.ChatThemeEdit
import io.element.android.libraries.chatbackground.api.ChatThemeEditTarget
import io.element.android.libraries.chatbackground.api.ChatThemeSetting
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.data.tryOrNull
import io.element.android.libraries.core.extensions.flatMap
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.roomlist.RoomListService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds

internal const val CHAT_THEME_ACCOUNT_DATA_TYPE = "global.gua.chat_theme"
internal val CHAT_THEME_REFRESH_INTERVAL = 5.seconds
internal val CHAT_THEME_ECHO_TIMEOUT = 30.seconds

/** One for the settings of all session graphs, as those of one client keep their photos in the same directory. */
private val photoMutex = Mutex()

@SingleIn(SessionScope::class)
@ContributesBinding(SessionScope::class)
class DefaultChatThemeSetting(
    private val matrixClient: MatrixClient,
    private val cache: ChatBackgroundCache,
    private val dispatchers: CoroutineDispatchers,
    @SessionCoroutineScope private val sessionCoroutineScope: CoroutineScope,
) : ChatThemeSetting {
    private val state = MutableStateFlow(ChatTheme.STOCK)
    override val theme: StateFlow<ChatTheme> = state.asStateFlow()
    private val understood = MutableStateFlow(true)
    override val isContentUnderstood: StateFlow<Boolean> = understood.asStateFlow()

    private val started = AtomicBoolean(false)
    private val writeMutex = Mutex()
    private val photoFiles = LocalDefaultPhotoFiles(matrixClient.sessionPaths.fileDirectory)
    private val loadedPhoto = sessionCoroutineScope.async(start = CoroutineStart.LAZY) { loadPhoto() }
    private val lock = Any()

    // Guarded by lock.
    private var requestCount = 0L
    private var writesInFlight = 0
    private var unechoedWrite: String? = null

    // Tells writes apart where the content cannot: every empty theme is the same string.
    private var successfulWrites = 0L
    private var restartedSinceWrite = false
    private var isEchoOverdue = false
    private var hasSyncedSinceOverdue = false
    private var hasSynced = false
    private var lastStored: String? = null

    /** [lastStored] or a write in flight. Edits start from it. */
    private var shownContent: String? = null
    private var localPhoto: LocalDefaultPhoto? = null

    /** One entry per write in flight that replaces the kept photo. */
    private val photosBeingReplaced = mutableListOf<String>()

    /** Set by the first read or stored write. Until then the content shown is only the cached one, or none. */
    private var isKnown = false

    override fun preload() {
        if (!started.compareAndSet(false, true)) return
        sessionCoroutineScope.launch {
            val cached = cache.loadDefaultTheme()
            loadedPhoto.await()
            synchronized(lock) {
                if (!isKnown && writesInFlight == 0 && cached != null) {
                    lastStored = cached
                    shownContent = cached
                }
                showLocked()
            }
            refresh(isAfterSync = false)
        }
        val roomListService = matrixClient.roomListService
        // The SDK cannot observe a custom account data type, so the local store is read again after syncs.
        val refreshRequests = Channel<Unit>(Channel.CONFLATED)
        merge(
            roomListService.syncUpdates.onEach { synchronized(lock) { hasSynced = true } },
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
                delay(CHAT_THEME_REFRESH_INTERVAL)
            }
        }
    }

    override fun currentContent(): ChatThemeDefaultContent = synchronized(lock) {
        ChatThemeDefaultContent(contentJson = shownContent, showsLocalPhoto = shownPhotoLocked() != null)
    }

    override suspend fun set(edit: ChatThemeEdit): Result<Unit> {
        loadedPhoto.await()
        if (edit.keepsStoredContent && !hasContentToEdit()) {
            return Result.failure(IllegalStateException("The stored default chat theme has not been read yet"))
        }
        val (request, content, replacedPhoto) = synchronized(lock) {
            // Any edit but bubbles drops the kept photo once its write succeeds.
            val replacedPhoto = localPhoto.takeIf { edit !is ChatThemeEdit.Bubbles }
            replacedPhoto?.let { photosBeingReplaced += it.fileName }
            val content = ChatThemeContent.applyEdit(shownContent, edit, ChatThemeEditTarget.AccountData)
            requestCount++
            writesInFlight++
            shownContent = content
            showLocked()
            Triple(requestCount, content, replacedPhoto)
        }
        return sessionCoroutineScope.async { write(content, request, replacedPhoto) }.await()
    }

    override suspend fun setLocalPhoto(photo: ChatBackgroundPhotoUpload, dim: Int, alignX: Int, alignY: Int): Result<Unit> {
        loadedPhoto.await()
        // Without the wallpaper the photo replaces, the first read after a sync looks like a newer choice and drops the photo.
        if (!hasContentToEdit()) {
            return Result.failure(IllegalStateException("The stored default chat theme has not been read yet"))
        }
        return sessionCoroutineScope.async {
            photoMutex.withLock {
                runCatchingExceptions { withContext(dispatchers.io) { photoFiles.write(photo.data) } }
                    .map { fileName ->
                        LocalDefaultPhoto(
                            fileName = fileName,
                            width = photo.width,
                            height = photo.height,
                            size = photo.data.size.toLong(),
                            blurhash = photo.blurhash,
                            dim = dim,
                            alignX = alignX,
                            alignY = alignY,
                            basis = synchronized(lock) { ChatThemeContent.identity(shownContent) },
                        )
                    }
                    .flatMap { keep(it) }
                    .onFailure { Timber.e(it, "Failed to keep the default chat theme photo") }
            }
        }.await()
    }

    // Guarded by photoMutex. The record is saved first, so a photo that shows is never one the next session forgets.
    private suspend fun keep(photo: LocalDefaultPhoto): Result<Unit> {
        cache.saveDefaultPhoto(photo).onFailure {
            withContext(dispatchers.io) { photoFiles.delete(photo.fileName) }
            return Result.failure(it)
        }
        val replaced = synchronized(lock) {
            val replaced = localPhoto
            localPhoto = photo
            showLocked()
            replaced
        }
        if (replaced != null) withContext(dispatchers.io) { photoFiles.delete(replaced.fileName) }
        return Result.success(Unit)
    }

    private suspend fun write(content: String, request: Long, replacedPhoto: LocalDefaultPhoto?): Result<Unit> = writeMutex.withLock {
        val result = if (ChatThemeContent.isWritable(content)) {
            // Clearing writes {}: MSC3391 deletion is off on Gua's servers.
            matrixClient.setAccountData(CHAT_THEME_ACCOUNT_DATA_TYPE, content)
        } else {
            Result.failure(IllegalArgumentException("Only an uploaded photo can be stored in the default chat theme"))
        }
        val droppedPhoto = synchronized(lock) {
            writesInFlight--
            replacedPhoto?.let { photosBeingReplaced -= it.fileName }
            result
                .onSuccess {
                    isKnown = true
                    unechoedWrite = content
                    restartedSinceWrite = false
                    isEchoOverdue = false
                    hasSyncedSinceOverdue = false
                    lastStored = content
                    val write = ++successfulWrites
                    sessionCoroutineScope.launch {
                        delay(CHAT_THEME_ECHO_TIMEOUT)
                        synchronized(lock) { if (unechoedWrite != null && successfulWrites == write) isEchoOverdue = true }
                    }
                }
                .onFailure {
                    Timber.e(it, "Failed to store the default chat theme")
                    if (request == requestCount) shownContent = lastStored
                }
            // A photo kept while the write was in flight is not the one it replaces.
            val dropped = replacedPhoto?.takeIf { result.isSuccess && localPhoto?.fileName == it.fileName }
            if (dropped != null) localPhoto = null
            showLocked()
            dropped
        }
        if (result.isSuccess) cache.saveDefaultTheme(content)
        droppedPhoto?.let { forgetPhoto(it) }
        result
    }

    /** Whether an edit or a local photo can start from the content: it was read, or is a whole theme this device is storing. */
    private suspend fun hasContentToEdit(): Boolean {
        if (synchronized(lock) { isKnown || writesInFlight > 0 }) return true
        refresh(isAfterSync = synchronized(lock) { hasSynced })
        return synchronized(lock) { isKnown || writesInFlight > 0 }
    }

    private suspend fun refresh(isAfterSync: Boolean) {
        loadedPhoto.await()
        // Taken before the read: a sync or a write that lands during it may not be in what it returns.
        val settledWrite = synchronized(lock) { successfulWrites.takeIf { unechoedWrite != null && hasSyncedSinceOverdue } }
        val content = matrixClient.getAccountData(CHAT_THEME_ACCOUNT_DATA_TYPE).getOrElse { return }
        // Before a sync the store may have been cleared, so only a stored value replaces the cached one.
        if (content == null && !isAfterSync) return
        val applied = applyStored(content, isAfterSync, settledWrite) ?: return
        if (applied.isChanged) cache.saveDefaultTheme(content ?: ChatBackgroundCodec.REMOVED_CONTENT)
        applied.droppedPhoto?.let { forgetPhoto(it) }
    }

    /**
     * Reads can be stale until this device's write is echoed back or the room list restarts.
     * The echo never shows when another device writes before the next read, so a sync settles it after a while.
     */
    private fun applyStored(content: String?, isAfterSync: Boolean, settledWrite: Long?): AppliedRead? = synchronized(lock) {
        if (writesInFlight > 0) return null
        val expected = unechoedWrite
        val echoMayHaveArrived = restartedSinceWrite && matrixClient.roomListService.state.value == RoomListService.State.Running
        val stopsWaiting = echoMayHaveArrived || settledWrite == successfulWrites
        if (expected != null && canonical(content) != expected && !stopsWaiting) return null
        unechoedWrite = null
        isEchoOverdue = false
        hasSyncedSinceOverdue = false
        isKnown = true
        val isChanged = content != lastStored
        lastStored = content
        shownContent = content
        // Only a read after a sync is authoritative: a different wallpaper there was picked elsewhere.
        val droppedPhoto = localPhoto?.takeIf { isAfterSync && hasSynced && it.basis != ChatThemeContent.identity(content) }
        if (droppedPhoto != null) localPhoto = null
        showLocked()
        AppliedRead(isChanged, droppedPhoto)
    }

    private suspend fun loadPhoto() {
        val photo = photoMutex.withLock {
            runCatchingExceptions {
                // An unreadable record may name the photo in use, so nothing is cleaned up.
                val stored = cache.loadDefaultPhoto().getOrThrow()
                val kept = withContext(dispatchers.io) {
                    val kept = stored?.takeIf { photoFiles.file(it.fileName).isFile }
                    // Files of a change interrupted before its record was saved.
                    tryOrNull { photoFiles.deleteAllExcept(kept?.fileName) }
                    kept
                }
                if (stored != null && kept == null) cache.forgetDefaultPhoto(stored.fileName)
                kept
            }
                .onFailure { Timber.e(it, "Failed to load the default chat theme photo") }
                .getOrNull()
        }
        synchronized(lock) {
            localPhoto = photo
            showLocked()
        }
    }

    /**
     * The record may name another photo by now: one kept while this one was being dropped, or one kept by the setting of a newer session graph.
     * The setting of an earlier graph lives as long as the client.
     */
    private suspend fun forgetPhoto(photo: LocalDefaultPhoto) = photoMutex.withLock {
        cache.forgetDefaultPhoto(photo.fileName)
        withContext(dispatchers.io) { photoFiles.delete(photo.fileName) }
    }

    private fun showLocked() {
        val stored = ChatBackgroundCodec.decode(shownContent)
        val photo = shownPhotoLocked()
        state.value = if (photo != null) stored.copy(background = photo.toBackground()) else stored
        understood.value = ChatBackgroundCodec.isUnderstood(shownContent)
    }

    private fun shownPhotoLocked(): LocalDefaultPhoto? = localPhoto?.takeIf {
        it.fileName !in photosBeingReplaced && it.basis == ChatThemeContent.identity(shownContent)
    }

    // In memory only: a file URL must never reach room state or account data.
    private fun LocalDefaultPhoto.toBackground() = ChatBackground.Photo(
        url = "file://" + photoFiles.file(fileName).absolutePath,
        mimetype = MimeTypes.Jpeg,
        width = width,
        height = height,
        size = size,
        blurhash = blurhash,
        dim = dim,
        alignX = alignX,
        alignY = alignY,
    )

    private data class AppliedRead(val isChanged: Boolean, val droppedPhoto: LocalDefaultPhoto?)
}

private fun canonical(content: String?): String? = content?.let { json -> ChatThemeContent.parse(json)?.let { ChatThemeContent.canonical(it) } ?: json }
