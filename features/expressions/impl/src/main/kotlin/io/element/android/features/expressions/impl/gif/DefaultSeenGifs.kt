/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.features.expressions.api.gif.GifProviders
import io.element.android.features.expressions.api.gif.GifsOnScreen
import io.element.android.features.expressions.api.gif.SeenGif
import io.element.android.features.expressions.api.gif.SeenGifs
import io.element.android.libraries.core.bool.orFalse
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.media.isPreviewEnabled
import io.element.android.libraries.matrix.api.room.BaseRoom
import io.element.android.libraries.matrix.api.roomlist.RoomList
import io.element.android.libraries.matrix.api.timeline.item.event.ImageMessageType
import io.element.android.libraries.matrix.api.timeline.item.event.MessageType
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.absoluteValue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

data class ChatGifsPage(
    val gifs: List<ChatGif>,
    /** The entries that are still to be read. */
    val rest: List<ChatGifEntry>,
    /** Nothing was found because messages could not be read now, which says nothing about them. */
    val isUnavailable: Boolean,
)

/** The GIFs the user has seen in their own chats. No GIF provider takes part in it. */
@SingleIn(SessionScope::class)
@ContributesBinding(SessionScope::class)
class DefaultSeenGifs(
    private val matrixClient: MatrixClient,
    private val store: ChatGifsStore,
    private val gifProviders: GifProviders,
    private val featureFlagService: FeatureFlagService,
    private val systemClock: SystemClock,
) : SeenGifs {
    @Volatile
    private var providersAskedAt: Long? = null

    val content: Flow<RememberedGifs> = store.content

    override fun openChat(roomId: RoomId): GifsOnScreen = OpenChat(roomId)

    suspend fun hideRoom(roomId: RoomId): Result<Unit> = store.hideRoom(roomId)

    suspend fun showHiddenRooms(): Result<Unit> = store.showHiddenRooms()

    suspend fun clear(): Result<Unit> = store.clear()

    /** Reads messages again until there is something to show, and forgets the ones that are gone. */
    suspend fun page(entries: List<ChatGifEntry>, shown: List<ChatGif>): ChatGifsPage {
        val pictures = shown.flatMapTo(mutableSetOf()) { it.pictures }
        val gifs = mutableListOf<ChatGif>()
        var rest = entries
        while (gifs.isEmpty() && rest.isNotEmpty()) {
            val readings = read(rest.take(PAGE_SIZE))
            rest = rest.drop(PAGE_SIZE)
            val gone = readings.filterIsInstance<Reading.Gone>().map { it.entry }
            if (gone.isNotEmpty()) store.remove(gone)
            // The chat may have been hidden, or the list cleared, while the messages were being read.
            val kept = store.content.first().entries
            readings.filterIsInstance<Reading.Gif>().map { it.gif }.forEach { gif ->
                val isNew = gif.pictures.none { it in pictures }
                if (isNew && kept.any(gif.entry::isSameMessage)) {
                    gifs.add(gif)
                    pictures.addAll(gif.pictures)
                }
            }
            if (gifs.isEmpty() && readings.any { it is Reading.Unavailable }) return ChatGifsPage(gifs, rest, isUnavailable = true)
        }
        return ChatGifsPage(gifs, rest, isUnavailable = false)
    }

    /** Its message may have been deleted, or its chat left, since it was shown. */
    suspend fun isStillThere(gif: ChatGif): Boolean = page(listOf(gif.entry), shown = emptyList()).gifs.isNotEmpty()

    private inner class OpenChat(private val roomId: RoomId) : GifsOnScreen {
        /** The remembered ones among them. They must not come back when the list is cleared while they stay on screen. */
        private val remembered = AtomicReference(emptySet<EventId>())

        override suspend fun update(gifs: List<SeenGif>) {
            // Forgotten here too, so that they count as new once the chat is shown again.
            val isHidden = roomId in store.content.first().hiddenRooms
            val eventIds = if (isHidden) emptySet() else gifs.map { it.eventId }.toSet()
            val before = remembered.getAndSet(eventIds)
            val newGifs = gifs.filter { it.eventId in eventIds - before }
            if (newGifs.isNotEmpty() && !remember(newGifs)) remembered.updateAndGet { it - (eventIds - before) }
        }

        private suspend fun remember(gifs: List<SeenGif>): Boolean {
            if (!hasGifTab()) return false
            val now = systemClock.epochMillis()
            val entries = gifs.map { ChatGifEntry(roomId = roomId, eventId = it.eventId, lastSeen = now, width = it.width, height = it.height) }
            return store.remember(entries).isSuccess
        }
    }

    /** Without a GIF tab there is no place to see or clear the list, so nothing is remembered either. */
    private suspend fun hasGifTab(): Boolean {
        if (!featureFlagService.isFeatureEnabled(FeatureFlags.StickersAndGifs) || !featureFlagService.isFeatureEnabled(FeatureFlags.GifSearch)) return false
        // After a failure each call is a new request, and this runs for every GIF that is scrolled past.
        val now = systemClock.epochMillis()
        val hasJustAsked = providersAskedAt?.let { (now - it).absoluteValue < PROVIDERS_INTERVAL.inWholeMilliseconds }.orFalse()
        if (!hasJustAsked) {
            providersAskedAt = now
            gifProviders.preload()
        }
        return withTimeoutOrNull(PROVIDERS_TIMEOUT) { gifProviders.providers.first { it.isNotEmpty() } } != null
    }

    private suspend fun read(entries: List<ChatGifEntry>): List<Reading> = coroutineScope {
        // Asked before the rooms, so that a room that loads in between does not count as left.
        val knowsAllRooms = matrixClient.roomListService.allRooms.loadingState.value is RoomList.LoadingState.Loaded
        val joinedRooms = matrixClient.getJoinedRoomIds().getOrNull()
        entries.groupBy { it.roomId }
            .map { (roomId, roomEntries) ->
                async {
                    when {
                        joinedRooms == null -> roomEntries.map(Reading::Unavailable)
                        // Not looked up when it is unknown, because the client would log its id.
                        roomId !in joinedRooms -> roomEntries.map { if (knowsAllRooms) Reading.Gone(it) else Reading.Unavailable(it) }
                        else -> matrixClient.getRoom(roomId)?.use { it.read(roomEntries) } ?: roomEntries.map(Reading::Unavailable)
                    }
                }
            }
            .awaitAll()
            .flatten()
            .sortedBy { reading -> entries.indexOf(reading.entry) }
    }

    private suspend fun BaseRoom.read(entries: List<ChatGifEntry>): List<Reading> = coroutineScope {
        val roomInfo = info()
        val showsMedia = matrixClient.mediaPreviewService.mediaPreviewConfigFlow.value.mediaPreviewValue.isPreviewEnabled(roomInfo.joinRule)
        if (!showsMedia) return@coroutineScope entries.map(Reading::Hidden)
        entries
            .map { entry ->
                async {
                    messageForEvent(entry.eventId).fold(
                        onSuccess = { message ->
                            if (message?.senderId in matrixClient.ignoredUsersFlow.value) {
                                Reading.Hidden(entry)
                            } else {
                                message?.type.toChatGif(entry, roomInfo.name)?.let(Reading::Gif) ?: Reading.Gone(entry)
                            }
                        },
                        onFailure = { Reading.Unavailable(entry) },
                    )
                }
            }
            .awaitAll()
    }

    private fun MessageType?.toChatGif(entry: ChatGifEntry, roomName: String?): ChatGif? {
        val image = this as? ImageMessageType ?: return null
        val isGif = image.info?.isAnimated.orFalse() || image.info?.mimetype == MimeTypes.Gif
        if (!isGif) return null
        return ChatGif(entry = entry, roomName = roomName, source = image.source, mimeType = image.info?.mimetype, fileSize = image.info?.size)
    }

    private sealed interface Reading {
        val entry: ChatGifEntry

        data class Gif(val gif: ChatGif) : Reading {
            override val entry = gif.entry
        }

        /** Deleted, unreadable, no longer a GIF, or in a chat the user has left. */
        data class Gone(override val entry: ChatGifEntry) : Reading

        /** The media previews setting hides the media of its chat, or the user ignores its sender. */
        data class Hidden(override val entry: ChatGifEntry) : Reading

        data class Unavailable(override val entry: ChatGifEntry) : Reading
    }

    companion object {
        const val PAGE_SIZE = 30
        private val PROVIDERS_TIMEOUT = 10.seconds
        private val PROVIDERS_INTERVAL = 1.minutes
    }
}
