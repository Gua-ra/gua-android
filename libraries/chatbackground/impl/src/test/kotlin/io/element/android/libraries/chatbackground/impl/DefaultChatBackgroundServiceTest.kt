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
    fun `the cached background comes first, then the server's replaces it`() = runTest {
        val cache = InMemoryChatBackgroundCache(mapOf(A_ROOM_ID to stored("mint", "\$cached", 2_000)))
        val service = createService(roomStateClient = FakeRoomStateClient(RoomStateResult.Found(stored("sky", "\$server", 10))), cache = cache)

        service.themeFlow(FakeJoinedRoom()).test {
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Mint))
            assertThat(awaitItem()).isEqualTo(preset(ChatBackgroundPreset.Sky))
        }
        assertThat(cache.entries[A_ROOM_ID]).isEqualTo(stored("sky", "\$server", 10))
    }

    @Test
    fun `404 means no background`() = runTest {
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
    fun `a failed read keeps the cached background, and returning to the foreground reads again`() = runTest {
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
    fun `a failed read is tried again once after a sync update and once when the connection returns`() = runTest {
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
    fun `returning to the foreground replaces the background with the server's`() = runTest {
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
    fun `a newer timeline event wins and an older one is ignored`() = runTest {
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
    fun `a newer SDK snapshot wins, and empty or incomplete snapshots are ignored`() = runTest {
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
    fun `a sent background applies at once and its own event replaces the local stamp`() = runTest {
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
    fun `the content sent is the encoded background with an empty state key`() = runTest {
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
    fun `a bubble colour is sent with the wallpaper and shows once the server accepts it`() = runTest {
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
    fun `a bubble change keeps an artwork this build does not know`() = runTest {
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
    fun `an edit that keeps part of the theme starts from the server's, and sends nothing when that cannot be read`() = runTest {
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
    fun `a chat without a theme takes the default's bubbles but never its photo`() = runTest {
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
    fun `a photo that is not on the server is never sent`() = runTest {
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
    fun `an older copy of an event does not undo its redaction`() = runTest {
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
    fun `a failed send changes nothing`() = runTest {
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
    fun `a change whose room was closed meanwhile is sent through a room of its own, which is closed again`() = runTest {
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
    fun `an older change seen while the server was being read gives way to the reply`() = runTest {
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
    fun `a newer change seen while the server was being read is kept over the reply`() = runTest {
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
    fun `a stale SDK snapshot on the first open gives way to the server`() = runTest {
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
    fun `a background sent while the server was being read is not undone by the reply`() = runTest {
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
    fun `stored content that shows no theme is still the chat's own, unlike empty content`() = runTest {
        fun cacheOf(content: String) = InMemoryChatBackgroundCache(mapOf(A_ROOM_ID to StoredChatBackground(content, "\$cached", 1_000)))
        val room = FakeJoinedRoom()

        assertThat(createService(cache = cacheOf("""{"kind":"hologram","v":1}""")).hasOwnThemeFlow(room).first()).isTrue()
        assertThat(createService(cache = cacheOf(ChatBackgroundCodec.REMOVED_CONTENT)).hasOwnThemeFlow(room).first()).isFalse()
        assertThat(createService().hasOwnThemeFlow(room).first()).isFalse()
    }

    @Test
    fun `the current background is known without waiting once the cache has loaded`() = runTest {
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
