/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import io.element.android.features.expressions.api.gif.GifProvider
import io.element.android.features.expressions.api.gif.SeenGif
import io.element.android.features.expressions.impl.ExpressionsPreferences
import io.element.android.features.expressions.test.FakeGifProvider
import io.element.android.features.expressions.test.FakeGifProviders
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.media.ImageInfo
import io.element.android.libraries.matrix.api.media.MediaPreviewConfig
import io.element.android.libraries.matrix.api.media.MediaPreviewValue
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrix.api.paths.SessionPaths
import io.element.android.libraries.matrix.api.room.EventMessage
import io.element.android.libraries.matrix.api.room.join.JoinRule
import io.element.android.libraries.matrix.api.roomlist.RoomList
import io.element.android.libraries.matrix.api.timeline.item.event.ImageMessageType
import io.element.android.libraries.matrix.api.timeline.item.event.MessageType
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.media.FakeMediaPreviewService
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import io.element.android.libraries.matrix.test.room.aRoomInfo
import io.element.android.libraries.matrix.test.roomlist.FakeDynamicRoomList
import io.element.android.libraries.matrix.test.roomlist.FakeRoomListService
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * Two chats whose messages change while a test runs. Account data and the GIF provider fail the test when anything asks for them,
 * as the fakes do without a result.
 */
internal class ChatGifsFixture(
    val sessionDirectory: File,
    sessionScope: CoroutineScope,
    isGifSearchEnabled: Boolean = true,
    providers: List<GifProvider> = listOf(FakeGifProvider()),
) {
    val messages = mutableMapOf<EventId, Result<MessageType?>>()
    val readMessages = mutableListOf<EventId>()
    val joinedRooms = mutableSetOf(FAMILY, OPEN_GROUP)
    val roomListState = MutableStateFlow<RoomList.LoadingState>(RoomList.LoadingState.Loaded(2))
    val mediaPreviewConfig = MutableStateFlow(MediaPreviewConfig.DEFAULT)
    val mediaPreviewService = FakeMediaPreviewService(mediaPreviewConfig)
    val ignoredUsers = MutableStateFlow(persistentListOf<UserId>())
    val clock = FakeSystemClock()
    val gifProviders = MutableStateFlow(providers)
    var providerRequests = 0

    private val matrixClient = FakeMatrixClient(
        sessionPaths = SessionPaths(fileDirectory = sessionDirectory, cacheDirectory = sessionDirectory),
        roomListService = FakeRoomListService(createRoomListLambda = { FakeDynamicRoomList(loadingState = roomListState) }),
        mediaPreviewService = mediaPreviewService,
        ignoredUsersFlow = ignoredUsers,
        getJoinedRoomIdsResult = { Result.success(joinedRooms.toSet()) },
    ).apply {
        givenGetRoomResult(FAMILY, aRoom(FAMILY, "Family", JoinRule.Invite))
        givenGetRoomResult(OPEN_GROUP, aRoom(OPEN_GROUP, "Open group", JoinRule.Public))
    }

    val preferences = ExpressionsPreferences(matrixClient, sessionScope)

    val seenGifs = DefaultSeenGifs(
        matrixClient = matrixClient,
        store = ChatGifsStore(preferences),
        gifProviders = FakeGifProviders(gifProviders, preloadResult = { providerRequests++ }),
        featureFlagService = FakeFeatureFlagService(
            initialState = mapOf(FeatureFlags.StickersAndGifs.key to true, FeatureFlags.GifSearch.key to isGifSearchEnabled)
        ),
        systemClock = clock,
    )

    /** Each name is a message with a GIF of its own. */
    suspend fun see(roomId: RoomId, vararg names: String) {
        show(roomId, *names)
        show(roomId)
    }

    /** These GIFs are on screen in the chat until the next call for it. */
    suspend fun show(roomId: RoomId, vararg names: String) {
        names.forEach { messages.getOrPut(eventId(it)) { Result.success(aGifMessage(it)) } }
        clock.epochMillisResult++
        seenGifs.setOnScreen(roomId, names.map { SeenGif(eventId(it), width = 200, height = 100) })
    }

    fun hideMedia(value: MediaPreviewValue) {
        mediaPreviewConfig.value = MediaPreviewConfig(mediaPreviewValue = value, hideInviteAvatar = false)
    }

    suspend fun rememberedNames(): List<String> = seenGifs.content.first().entries.map { it.eventId.value.drop(1) }

    suspend fun firstPage(): ChatGifsPage = seenGifs.page(seenGifs.content.first().entries, shown = emptyList())

    suspend fun shownNames(): List<String> = firstPage().gifs.map { it.entry.eventId.value.drop(1) }

    private fun aRoom(roomId: RoomId, name: String, joinRule: JoinRule) = FakeBaseRoom(
        roomId = roomId,
        initialRoomInfo = aRoomInfo(id = roomId, name = name, joinRule = joinRule),
        messageForEventResult = { eventId ->
            readMessages += eventId
            messages.getValue(eventId).map { type -> type?.let { EventMessage(SENDER, it) } }
        },
    )

    companion object {
        val FAMILY = RoomId("!family:gua.global")
        val OPEN_GROUP = RoomId("!open:gua.global")
        val SENDER = UserId("@bob:gua.global")

        fun eventId(name: String) = EventId("$$name")

        fun aGifMessage(
            name: String,
            url: String = "mxc://gua.global/$name",
            size: Long? = name.hashCode().toLong() and 0xFFFFFF,
            mimetype: String? = "image/webp",
            isAnimated: Boolean? = true,
        ) = ImageMessageType(
            filename = "holiday-$name.webp",
            caption = "what the sender wrote",
            formattedCaption = null,
            source = MediaSource(url),
            info = ImageInfo(
                height = 100,
                width = 200,
                mimetype = mimetype,
                size = size,
                thumbnailInfo = null,
                thumbnailSource = null,
                blurhash = null,
                isAnimated = isAnimated,
            ),
        )
    }
}
