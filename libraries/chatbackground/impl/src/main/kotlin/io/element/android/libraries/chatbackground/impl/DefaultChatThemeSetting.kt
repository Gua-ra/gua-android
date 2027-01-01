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

/** Shared by all session graphs, because graphs of the same client use the same photo directory. */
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

    /** Also identifies the latest write, because the content of consecutive writes can be identical. */
    private var successfulWrites = 0L
    private var restartedSinceWrite = false
    private var isEchoOverdue = false
    private var hasSyncedSinceOverdue = false
    private var hasSynced = false
    private var lastStored: String? = null

    private var shownContent: String? = null
    private var localPhoto: LocalDefaultPhoto? = null

    /** File names of photos being replaced. Each in-flight write that replaces a photo adds one entry. */
    private val photosBeingReplaced = mutableListOf<String>()

    /** True after the stored default has been read or written successfully. Loading the cached content does not set it. */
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
        // The SDK cannot observe custom account data types. Read the local store again after each sync.
        val refreshRequests = Channel<Unit>(Channel.CONFLATED)
        merge(
            roomListService.syncUpdates.onEach { synchronized(lock) { hasSynced = true } },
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
        // The basis must be the identity of the stored wallpaper. Otherwise the first refresh after a sync deletes the photo.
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

    /** Requires photoMutex. The record must be saved first, because the next session deletes photo files that have no record. */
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
            // Write `{}` instead of deleting the account data, because MSC3391 is disabled on Gua homeservers.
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
            // A concurrent update may have stored a newer photo. Delete only the photo replaced by this write.
            val dropped = replacedPhoto?.takeIf { result.isSuccess && localPhoto?.fileName == it.fileName }
            if (dropped != null) localPhoto = null
            showLocked()
            dropped
        }
        if (result.isSuccess) cache.saveDefaultTheme(content)
        droppedPhoto?.let { forgetPhoto(it) }
        result
    }

    /** Returns false if the stored default is still unknown after a refresh. An edit would then overwrite it. */
    private suspend fun hasContentToEdit(): Boolean {
        if (synchronized(lock) { isKnown || writesInFlight > 0 }) return true
        refresh(isAfterSync = synchronized(lock) { hasSynced })
        return synchronized(lock) { isKnown || writesInFlight > 0 }
    }

    private suspend fun refresh(isAfterSync: Boolean) {
        loadedPhoto.await()
        // Capture the sync and write state before the read. The result may not include a sync or write that completes during the read.
        val settledWrite = synchronized(lock) { successfulWrites.takeIf { unechoedWrite != null && hasSyncedSinceOverdue } }
        val content = matrixClient.getAccountData(CHAT_THEME_ACCOUNT_DATA_TYPE).getOrElse { return }
        // Before a sync, the SDK store may be empty because its cache was cleared. Keep the cached theme in that case.
        if (content == null && !isAfterSync) return
        val applied = applyStored(content, isAfterSync, settledWrite) ?: return
        if (applied.isChanged) cache.saveDefaultTheme(content ?: ChatBackgroundCodec.REMOVED_CONTENT)
        applied.droppedPhoto?.let { forgetPhoto(it) }
    }

    /**
     * Ignores stale reads until the store returns this device's last write.
     * That echo is never received if another device overwrites the value first. A room list restart, or a sync after
     * [CHAT_THEME_ECHO_TIMEOUT], therefore also ends the wait.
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
        // Only a read after a sync is authoritative. A different identity then means that another device changed the wallpaper.
        val droppedPhoto = localPhoto?.takeIf { isAfterSync && hasSynced && it.basis != ChatThemeContent.identity(content) }
        if (droppedPhoto != null) localPhoto = null
        showLocked()
        AppliedRead(isChanged, droppedPhoto)
    }

    private suspend fun loadPhoto() {
        val photo = photoMutex.withLock {
            runCatchingExceptions {
                // Do not delete any files if the record is unreadable, because it may refer to a photo in use.
                val stored = cache.loadDefaultPhoto().getOrThrow()
                val kept = withContext(dispatchers.io) {
                    val kept = stored?.takeIf { photoFiles.file(it.fileName).isFile }
                    // Delete files left by a change that was interrupted before its record was saved.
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

    /** Deletes by file name, because the record may already refer to a newer photo, possibly from another session graph. */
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

    /** For in-memory use only. The local file URL must not be written to room state or account data. */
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
