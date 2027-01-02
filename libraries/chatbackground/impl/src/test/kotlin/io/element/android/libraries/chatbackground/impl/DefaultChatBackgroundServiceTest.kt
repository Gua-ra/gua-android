/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.impl

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundCodec
import io.element.android.libraries.chatbackground.api.ChatBackgroundPreset
import io.element.android.libraries.chatbackground.api.ChatBubbleColor
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.chatbackground.api.ChatThemeDefaultContent
import io.element.android.libraries.chatbackground.api.ChatThemeEdit
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.room.RoomStateEvent
import io.element.android.libraries.matrix.api.sync.SyncState
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.room.FakeJoinedRoom
import io.element.android.libraries.matrix.test.roomlist.FakeRoomListService
import io.element.android.libraries.matrix.test.sync.FakeSyncService
import io.element.android.services.appnavstate.test.FakeAppForegroundStateService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Test

class DefaultChatBackgroundServiceTest {
    @Test
    fun `emits the cached background first and then the server state`() = runTest {
        val cache = InMemoryChatBackgroundCache(mapOf(A_ROOM_ID to stored("mint", "\$cached", 2_000)))
        val service = createService(roomStateClient = FakeRoomStateClient(RoomStateResult.Found(stored("sky", "\$server", 10))), cache = cache)

        service.themeFlow(FakeJoinedRoom()).test {
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Mint))
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Sky))
        }
        assertThat(cache.entries[A_ROOM_ID]).isEqualTo(stored("sky", "\$server", 10))
    }

    @Test
    fun `clears the cached background when the state event does not exist`() = runTest {
        val service = createService(
            roomStateClient = FakeRoomStateClient(RoomStateResult.NotFound),
            cache = InMemoryChatBackgroundCache(mapOf(A_ROOM_ID to stored("mint", "\$cached", 2_000))),
        )

        service.themeFlow(FakeJoinedRoom()).test {
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Mint))
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
        }
    }

    @Test
    fun `keeps the cached background after a failed fetch and refetches when the app returns to the foreground`() = runTest {
        var reads = 0
        val foreground = FakeAppForegroundStateService()
        val service = createService(
            roomStateClient = FakeRoomStateClient {
                reads++
                RoomStateResult.Failed(IllegalStateException("HTTP 500"))
            },
            cache = InMemoryChatBackgroundCache(mapOf(A_ROOM_ID to stored("mint", "\$cached", 2_000))),
            foreground = foreground,
        )

        service.themeFlow(FakeJoinedRoom()).test {
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Mint))
            yield()
            foreground.givenIsInForeground(false)
            yield()
            foreground.givenIsInForeground(true)
            yield()
            expectNoEvents()
        }
        assertThat(reads).isEqualTo(2)
    }

    @Test
    fun `retries a failed fetch when connectivity is restored and after a sync update`() = runTest {
        var reads = 0
        val roomListService = FakeRoomListService()
        val syncService = FakeSyncService(initialSyncState = SyncState.Offline)
        val replies = ArrayDeque(
            listOf(
                RoomStateResult.Failed(IllegalStateException("offline")),
                RoomStateResult.Failed(IllegalStateException("HTTP 500")),
                RoomStateResult.Found(stored("sky", "\$server", 1_000)),
            )
        )
        val service = createService(
            matrixClient = FakeMatrixClient(roomListService = roomListService, syncService = syncService),
            roomStateClient = FakeRoomStateClient {
                reads++
                replies.removeFirst()
            },
        )

        service.themeFlow(FakeJoinedRoom()).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            testScheduler.runCurrent()
            assertThat(reads).isEqualTo(1)
            syncService.emitSyncState(SyncState.Running)
            testScheduler.runCurrent()
            assertThat(reads).isEqualTo(2)
            roomListService.emitSyncUpdate()
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Sky))
            roomListService.emitSyncUpdate()
            testScheduler.runCurrent()
            expectNoEvents()
        }
        assertThat(reads).isEqualTo(3)
    }

    @Test
    fun `refetches the background when the app returns to the foreground`() = runTest {
        val replies = ArrayDeque(listOf(stored("mint", "\$first", 1), stored("sand", "\$second", 2)))
        val foreground = FakeAppForegroundStateService()
        val service = createService(roomStateClient = FakeRoomStateClient { RoomStateResult.Found(replies.removeFirst()) }, foreground = foreground)

        service.themeFlow(FakeJoinedRoom()).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Mint))
            foreground.givenIsInForeground(false)
            yield()
            foreground.givenIsInForeground(true)
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Sand))
        }
    }

    @Test
    fun `applies newer timeline events and ignores older ones`() = runTest {
        val roomStateClient = FakeRoomStateClient(RoomStateResult.Found(stored("mint", "\$server", 1_000)))
        val service = createService(roomStateClient = roomStateClient)

        service.themeFlow(FakeJoinedRoom()).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Mint))
            service.onTimelineEvent(A_ROOM_ID, EventId("\$old"), 500, contentOf("sand"))
            service.onTimelineEvent(A_ROOM_ID, EventId("\$unreadable"), 3_000, null)
            service.onTimelineEvent(A_ROOM_ID, EventId("\$new"), 2_000, contentOf("ocean"))
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Ocean))
            service.onTimelineEvent(A_ROOM_ID, EventId("\$removed"), 2_500, "{}")
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
        }
    }

    @Test
    fun `applies newer SDK snapshots and ignores empty, incomplete or older ones`() = runTest {
        val room = FakeJoinedRoom()
        val service = createService(roomStateClient = FakeRoomStateClient(RoomStateResult.Found(stored("mint", "\$server", 1_000))))

        service.themeFlow(room).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Mint))
            room.stateEvents.value = emptyList()
            testScheduler.runCurrent()
            room.stateEvents.value = listOf(aStateEvent("sky", eventId = null, timestamp = 5_000))
            testScheduler.runCurrent()
            room.stateEvents.value = listOf(aStateEvent("sand", eventId = "\$older", timestamp = 900))
            testScheduler.runCurrent()
            room.stateEvents.value = listOf(aStateEvent("blush", eventId = "\$newer", timestamp = 1_100))
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Blush))
        }
    }

    @Test
    fun `applies a sent background immediately and adopts the timestamp of its timeline event`() = runTest {
        val cache = InMemoryChatBackgroundCache()
        val room = FakeJoinedRoom(sendStateEventRawResult = { _, _, _ -> Result.success(EventId("\$sent")) })
        val service = createService(roomStateClient = FakeRoomStateClient(RoomStateResult.Found(stored("mint", "\$server", 1_000))), cache = cache)

        service.themeFlow(room).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Mint))

            assertThat(service.set(room, ChatThemeEdit.Theme(preset(ChatBackgroundPreset.Night)), noDefault).isSuccess).isTrue()
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Night))
            assertThat(cache.entries[A_ROOM_ID]).isEqualTo(stored("night", "\$sent", 1_001))

            room.stateEvents.value = listOf(aStateEvent("mint", eventId = "\$server", timestamp = 1_000))
            testScheduler.runCurrent()
            service.onTimelineEvent(A_ROOM_ID, EventId("\$sent"), 5_000, contentOf("night"))
            service.onTimelineEvent(A_ROOM_ID, EventId("\$between"), 3_000, contentOf("sand"))
            testScheduler.runCurrent()
            expectNoEvents()
        }
        assertThat(cache.entries[A_ROOM_ID]).isEqualTo(stored("night", "\$sent", 5_000))
    }

    @Test
    fun `sends the encoded background with an empty state key`() = runTest {
        val sent = mutableListOf<Triple<String, String, String>>()
        val room = FakeJoinedRoom(
            sendStateEventRawResult = { type, key, content ->
                sent += Triple(type, key, content)
                Result.success(EventId("\$sent"))
            },
        )
        val service = createService(roomStateClient = FakeRoomStateClient(RoomStateResult.NotFound))

        service.set(room, ChatThemeEdit.Theme(preset(ChatBackgroundPreset.Aurora)), noDefault)
        service.set(room, ChatThemeEdit.Remove, noDefault)

        assertThat(sent).containsExactly(
            Triple("global.gua.room.background", "", """{"kind":"preset","preset":"aurora","v":1}"""),
            Triple("global.gua.room.background", "", "{}"),
        ).inOrder()
    }

    @Test
    fun `sends and applies the bubble colour with the wallpaper`() = runTest {
        val sent = mutableListOf<String>()
        val room = FakeJoinedRoom(
            sendStateEventRawResult = { _, _, content ->
                sent += content
                Result.success(EventId("\$sent"))
            },
        )
        val service = createService(roomStateClient = FakeRoomStateClient(RoomStateResult.NotFound))
        val theme = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Dusk), ChatBubbleColor.Orange)

        service.themeFlow(room).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            assertThat(service.set(room, ChatThemeEdit.Theme(theme), noDefault).isSuccess).isTrue()
            assertThat(awaitItem()).isEqualTo(theme)
        }
        assertThat(sent).containsExactly("""{"bubble":"orange","kind":"preset","preset":"dusk","v":1}""")
    }

    @Test
    fun `preserves an unknown artwork when the bubble colour changes`() = runTest {
        val sent = mutableListOf<String>()
        val room = FakeJoinedRoom(
            sendStateEventRawResult = { _, _, content ->
                sent += content
                Result.success(EventId("\$sent"))
            },
        )
        val unknownArt = """{"art":"future-artwork","bubble":"teal","fallback_preset":"ocean","kind":"art","v":1}"""
        val service = createService(roomStateClient = FakeRoomStateClient(RoomStateResult.Found(StoredChatBackground(unknownArt, "\$server", 1_000))))

        service.themeFlow(room).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            assertThat(awaitItem()).isEqualTo(ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Ocean), ChatBubbleColor.Teal))
            assertThat(service.isThemeUnderstoodFlow(room).first()).isFalse()
            assertThat(service.set(room, ChatThemeEdit.Bubbles(ChatBubbleColor.Pink, null), noDefault).isSuccess).isTrue()
            assertThat(awaitItem()).isEqualTo(ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Ocean), ChatBubbleColor.Pink))
        }
        assertThat(sent).containsExactly("""{"art":"future-artwork","bubble":"pink","fallback_preset":"ocean","kind":"art","v":1}""")
    }

    @Test
    fun `applies partial edits to the server state and fails when it cannot be fetched`() = runTest {
        val sent = mutableListOf<String>()
        val room = FakeJoinedRoom(
            sendStateEventRawResult = { _, _, content ->
                sent += content
                Result.success(EventId("\$sent"))
            },
        )
        var reply: RoomStateResult = RoomStateResult.Failed(IllegalStateException("offline"))
        val service = createService(
            roomStateClient = FakeRoomStateClient { reply },
            cache = InMemoryChatBackgroundCache(mapOf(A_ROOM_ID to stored("mint", "\$cached", 1_000))),
        )

        assertThat(service.set(room, ChatThemeEdit.Bubbles(ChatBubbleColor.Pink, null), noDefault).isFailure).isTrue()
        assertThat(service.set(room, ChatThemeEdit.Wallpaper(ChatBackground.Preset(ChatBackgroundPreset.Dawn)), noDefault).isFailure).isTrue()
        assertThat(sent).isEmpty()

        reply = RoomStateResult.Found(stored("sky", "\$server", 2_000))
        assertThat(service.set(room, ChatThemeEdit.Bubbles(ChatBubbleColor.Pink, null), noDefault).isSuccess).isTrue()
        assertThat(sent).containsExactly("""{"bubble":"pink","kind":"preset","preset":"sky","v":1}""")
    }

    @Test
    fun `copies the default bubble colour but not the default photo to a room without a theme`() = runTest {
        val sent = mutableListOf<String>()
        val room = FakeJoinedRoom(
            sendStateEventRawResult = { _, _, content ->
                sent += content
                Result.success(EventId("\$sent"))
            },
        )
        val service = createService(roomStateClient = FakeRoomStateClient(RoomStateResult.NotFound))
        val defaultPhoto = ChatBackgroundCodec.encode(ChatTheme(aPhoto("mxc://gua.global/photo"), ChatBubbleColor.Green))

        service.themeFlow(room).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            service.set(room, ChatThemeEdit.Wallpaper(ChatBackground.Preset(ChatBackgroundPreset.Dawn)), ChatThemeDefaultContent(defaultPhoto))
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(sent).containsExactly("""{"bubble":"green","kind":"preset","preset":"dawn","v":1}""")
    }

    @Test
    fun `rejects a photo without an mxc URL`() = runTest {
        val sent = mutableListOf<String>()
        val room = FakeJoinedRoom(
            sendStateEventRawResult = { _, _, content ->
                sent += content
                Result.success(EventId("\$sent"))
            },
        )
        val service = createService(roomStateClient = FakeRoomStateClient(RoomStateResult.NotFound))

        val asTheme = service.set(room, ChatThemeEdit.Theme(ChatTheme(aPhoto("file:///data/photo.jpg"))), noDefault)
        val asWallpaper = service.set(room, ChatThemeEdit.Wallpaper(aPhoto("https://example.org/photo.jpg")), noDefault)

        assertThat(asTheme.isFailure).isTrue()
        assertThat(asWallpaper.isFailure).isTrue()
        assertThat(sent).isEmpty()
    }

    @Test
    fun `a stale copy of an event does not revert its redaction`() = runTest {
        val redacted = StoredChatBackground(ChatBackgroundCodec.REMOVED_CONTENT, "\$event", 1_000)
        val cache = InMemoryChatBackgroundCache(mapOf(A_ROOM_ID to stored("sky", "\$event", 1_000)))
        val service = createService(roomStateClient = FakeRoomStateClient(RoomStateResult.Found(redacted)), cache = cache)

        service.themeFlow(FakeJoinedRoom()).test {
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Sky))
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            service.onTimelineEvent(A_ROOM_ID, EventId("\$event"), 1_000, contentOf("sky"))
            testScheduler.runCurrent()
            expectNoEvents()
        }
        assertThat(cache.entries[A_ROOM_ID]).isEqualTo(redacted)
    }

    @Test
    fun `keeps the current background when sending fails`() = runTest {
        val room = FakeJoinedRoom(sendStateEventRawResult = { _, _, _ -> Result.failure(IllegalStateException("403")) })
        val service = createService(roomStateClient = FakeRoomStateClient(RoomStateResult.Found(stored("mint", "\$server", 1_000))))

        service.themeFlow(room).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Mint))
            assertThat(service.set(room, ChatThemeEdit.Theme(preset(ChatBackgroundPreset.Night)), noDefault).isFailure).isTrue()
            expectNoEvents()
        }
    }

    @Test
    fun `sends the change through a temporary room, then closes it, when the original room is closed`() = runTest {
        val sent = mutableListOf<String>()
        val closedRoom = FakeJoinedRoom(roomCoroutineScope = CoroutineScope(Job().apply { cancel() }))
        val ownRoom = FakeJoinedRoom(
            sendStateEventRawResult = { _, _, content ->
                sent += content
                Result.success(EventId("\$sent"))
            },
        )
        val matrixClient = FakeMatrixClient()
        val service = createService(matrixClient = matrixClient)
        val edit = ChatThemeEdit.Theme(preset(ChatBackgroundPreset.Night))

        assertThat(service.set(closedRoom, edit, noDefault).isFailure).isTrue()
        matrixClient.givenGetRoomResult(A_ROOM_ID, ownRoom)
        assertThat(service.set(closedRoom, edit, noDefault).isSuccess).isTrue()

        assertThat(sent).containsExactly(contentOf("night"))
        assertThat(service.currentTheme(A_ROOM_ID)).isEqualTo(preset(ChatBackgroundPreset.Night))
        ownRoom.baseRoom.assertDestroyed()
    }

    @Test
    fun `the server response overrides an older event received while the request was in flight`() = runTest {
        val reply = CompletableDeferred<RoomStateResult>()
        val service = createService(roomStateClient = FakeRoomStateClient { reply.await() })

        service.themeFlow(FakeJoinedRoom()).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            service.onTimelineEvent(A_ROOM_ID, EventId("\$stale"), 10, contentOf("sky"))
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Sky))
            reply.complete(RoomStateResult.Found(stored("mint", "\$server", 1_000)))
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Mint))
        }
    }

    @Test
    fun `the server response does not override a newer event received while the request was in flight`() = runTest {
        val reply = CompletableDeferred<RoomStateResult>()
        val service = createService(roomStateClient = FakeRoomStateClient { reply.await() })

        service.themeFlow(FakeJoinedRoom()).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            service.onTimelineEvent(A_ROOM_ID, EventId("\$live"), 2_000, contentOf("sky"))
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Sky))
            reply.complete(RoomStateResult.Found(stored("mint", "\$server", 1_000)))
            testScheduler.runCurrent()
            expectNoEvents()
        }
    }

    @Test
    fun `the server response overrides a stale SDK snapshot`() = runTest {
        val reply = CompletableDeferred<RoomStateResult>()
        val room = FakeJoinedRoom().apply { stateEvents.value = listOf(aStateEvent("sand", eventId = "\$old", timestamp = 10)) }
        val service = createService(roomStateClient = FakeRoomStateClient { reply.await() })

        service.themeFlow(room).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Sand))
            reply.complete(RoomStateResult.Found(stored("ocean", "\$server", 1_000)))
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Ocean))
        }
    }

    @Test
    fun `the server response does not override a background sent while the request was in flight`() = runTest {
        val reply = CompletableDeferred<RoomStateResult>()
        val room = FakeJoinedRoom(sendStateEventRawResult = { _, _, _ -> Result.success(EventId("\$sent")) })
        val service = createService(roomStateClient = FakeRoomStateClient { reply.await() })

        service.themeFlow(room).test {
            assertThat(awaitItem()).isEqualTo(ChatTheme.STOCK)
            assertThat(service.set(room, ChatThemeEdit.Theme(preset(ChatBackgroundPreset.Night)), noDefault).isSuccess).isTrue()
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Night))
            reply.complete(RoomStateResult.Found(stored("mint", "\$server", 1_000)))
            testScheduler.runCurrent()
            expectNoEvents()
        }
    }

    @Test
    fun `hasOwnThemeFlow emits true for unsupported content and false for empty content`() = runTest {
        fun cacheOf(content: String) = InMemoryChatBackgroundCache(mapOf(A_ROOM_ID to StoredChatBackground(content, "\$cached", 1_000)))
        val room = FakeJoinedRoom()

        assertThat(createService(cache = cacheOf("""{"kind":"hologram","v":1}""")).hasOwnThemeFlow(room).first()).isTrue()
        assertThat(createService(cache = cacheOf(ChatBackgroundCodec.REMOVED_CONTENT)).hasOwnThemeFlow(room).first()).isFalse()
        assertThat(createService().hasOwnThemeFlow(room).first()).isFalse()
    }

    @Test
    fun `returns the cached background synchronously after preloading`() = runTest {
        val cache = InMemoryChatBackgroundCache(mapOf(A_ROOM_ID to stored("mint", "\$cached", 2_000)))
        val service = createService(roomStateClient = FakeRoomStateClient(RoomStateResult.Found(stored("sky", "\$server", 3_000))), cache = cache)

        assertThat(service.currentTheme(A_ROOM_ID)).isEqualTo(ChatTheme.STOCK)
        service.preload()
        testScheduler.runCurrent()
        assertThat(service.currentTheme(A_ROOM_ID)).isEqualTo(preset(ChatBackgroundPreset.Mint))

        service.themeFlow(FakeJoinedRoom()).test {
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Mint))
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Sky))
        }
        assertThat(service.currentTheme(A_ROOM_ID)).isEqualTo(preset(ChatBackgroundPreset.Sky))
    }

    private fun TestScope.createService(
        matrixClient: MatrixClient = FakeMatrixClient(),
        roomStateClient: RoomStateClient = FakeRoomStateClient(RoomStateResult.NotFound),
        cache: ChatBackgroundCache = InMemoryChatBackgroundCache(),
        foreground: FakeAppForegroundStateService = FakeAppForegroundStateService(),
    ) = DefaultChatBackgroundService(
        matrixClient = matrixClient,
        roomStateClient = roomStateClient,
        cache = cache,
        appForegroundStateService = foreground,
        sessionCoroutineScope = backgroundScope,
    )
}

private class FakeRoomStateClient(private val result: suspend (RoomId) -> RoomStateResult) : RoomStateClient {
    constructor(result: RoomStateResult) : this({ result })

    override suspend fun chatBackground(roomId: RoomId): RoomStateResult = result(roomId)
}

private val noDefault = ChatThemeDefaultContent()

private fun preset(preset: ChatBackgroundPreset) = ChatTheme(ChatBackground.Preset(preset))

private fun aPhoto(url: String) = ChatBackground.Photo(
    url = url,
    mimetype = "image/jpeg",
    width = 800,
    height = 600,
    size = 1_000,
    blurhash = null,
)

private fun contentOf(preset: String) = """{"kind":"preset","preset":"$preset","v":1}"""

private fun stored(preset: String, eventId: String?, timestamp: Long) = StoredChatBackground(contentOf(preset), eventId, timestamp)

private fun aStateEvent(preset: String, eventId: String?, timestamp: Long?) = RoomStateEvent(
    stateKey = "",
    contentJson = contentOf(preset),
    eventId = eventId?.let(::EventId),
    timestamp = timestamp,
)
