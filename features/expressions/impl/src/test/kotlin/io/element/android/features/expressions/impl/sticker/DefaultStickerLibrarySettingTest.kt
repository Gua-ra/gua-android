/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.sticker

import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.parseJsonObject
import io.element.android.features.expressions.api.sticker.StickerImage
import io.element.android.features.expressions.api.sticker.StickerLibraryCodec
import io.element.android.features.expressions.api.sticker.StickerLimitReachedException
import io.element.android.features.expressions.impl.ACCOUNT_DATA_ECHO_TIMEOUT
import io.element.android.features.expressions.impl.ACCOUNT_DATA_REFRESH_INTERVAL
import io.element.android.features.expressions.impl.ACCOUNT_DATA_SYNC_TIMEOUT
import io.element.android.features.expressions.impl.InMemoryAccountDataCache
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.roomlist.RoomListService
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.roomlist.FakeRoomListService
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import io.element.android.tests.testutils.simulateLongTask
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultStickerLibrarySettingTest {
    private val cat = StickerImage(url = "mxc://gua.global/cat", body = "Cat", info = null)
    private val dog = StickerImage(url = "mxc://gua.global/dog", body = "Dog", info = null)
    private val bird = StickerImage(url = "mxc://gua.global/bird", body = "Bird", info = null)
    private val noFavourites = """{"favourites":[],"v":1}"""
    private val catFavourite = """{"favourites":[{"body":"Cat","url":"mxc://gua.global/cat"}],"v":1}"""
    private val dogFavourite = """{"favourites":[{"body":"Dog","url":"mxc://gua.global/dog"}],"v":1}"""
    private val catAndDogFavourites =
        """{"favourites":[{"body":"Cat","url":"mxc://gua.global/cat"},{"body":"Dog","url":"mxc://gua.global/dog"}],"v":1}"""

    @Test
    fun `the cached library shows before the store is read`() = runTest {
        val cache = InMemoryAccountDataCache(mapOf(StickerLibraryCodec.EVENT_TYPE to catFavourite))
        val setting = createSetting(cache = cache, readResult = { Result.failure(Exception("store")) })

        assertThat(setting.library.value.favourites).isEmpty()
        setting.preload()
        runCurrent()

        assertThat(setting.library.value.favourites).containsExactly(cat)
    }

    @Test
    fun `the stored library replaces the cached one at session start and is cached`() = runTest {
        val cache = InMemoryAccountDataCache(mapOf(StickerLibraryCodec.EVENT_TYPE to catFavourite))
        val setting = createSetting(cache = cache, stored = { dogFavourite })

        setting.preload()
        runCurrent()

        assertThat(setting.library.value.favourites).containsExactly(dog)
        assertThat(parseJsonObject(cache.entries[StickerLibraryCodec.EVENT_TYPE])).isEqualTo(parseJsonObject(dogFavourite))
    }

    @Test
    fun `an empty store keeps the cached library until a sync confirms there is none`() = runTest {
        val roomListService = FakeRoomListService()
        val cache = InMemoryAccountDataCache(mapOf(StickerLibraryCodec.EVENT_TYPE to catFavourite))
        val setting = createSetting(cache = cache, roomListService = roomListService, isSynced = false)

        setting.preload()
        runCurrent()
        assertThat(setting.library.value.favourites).containsExactly(cat)

        roomListService.emitSyncUpdate()
        runCurrent()
        assertThat(setting.library.value.favourites).isEmpty()
    }

    @Test
    fun `sync updates are read at most once every five seconds, and the last one is not lost`() = runTest {
        val roomListService = FakeRoomListService()
        var reads = 0
        var stored: String? = null
        val setting = createSetting(
            roomListService = roomListService,
            isSynced = false,
            readResult = {
                reads++
                Result.success(stored)
            },
        )
        setting.preload()
        runCurrent()
        roomListService.emitSyncUpdate()
        runCurrent()
        assertThat(reads).isEqualTo(2)

        stored = catFavourite
        repeat(3) {
            roomListService.emitSyncUpdate()
            advanceTimeBy(1.seconds)
            runCurrent()
        }
        assertThat(reads).isEqualTo(2)

        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        runCurrent()
        assertThat(reads).isEqualTo(3)
        assertThat(setting.library.value.favourites).containsExactly(cat)
    }

    @Test
    fun `an edit shows at once, then is stored and cached`() = runTest {
        val cache = InMemoryAccountDataCache()
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(cache = cache, writes = writes)
        setting.preload()
        runCurrent()

        launch { setting.favourite(cat) }
        runCurrent()
        assertThat(setting.library.value.favourites).containsExactly(cat)
        assertThat(writes).isEmpty()

        settle()
        assertThat(writes.map { it.first }).containsExactly(StickerLibraryCodec.EVENT_TYPE)
        assertThat(parseJsonObject(writes.single().second)).isEqualTo(parseJsonObject(catFavourite))
        assertThat(cache.entries[StickerLibraryCodec.EVENT_TYPE]).isEqualTo(writes.single().second)
    }

    @Test
    fun `edits build on each other and keep unknown keys`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(stored = { """{"future":true,"v":1}""" }, writes = writes, now = 1_762_905_600_000)
        setting.preload()
        runCurrent()

        setting.add(cat)
        setting.favourite(cat)

        val last = parseJsonObject(writes.last().second)
        assertThat(last.keys).containsExactly("future", "favourites", "images", "v")
        assertThat(setting.library.value.stickers.single().shortcode).isEqualTo("smhv8h6o0")
        assertThat(setting.library.value.favourites).containsExactly(cat)
    }

    @Test
    fun `adding to a full library is refused without a write`() = runTest {
        val images = (0 until StickerLibraryCodec.MAX_STICKERS).joinToString(",") { """"s$it":{"url":"mxc://gua.global/s$it"}""" }
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(stored = { """{"images":{$images},"v":1}""" }, writes = writes)
        setting.preload()
        runCurrent()

        val result = setting.add(cat)

        assertThat(result.exceptionOrNull()).isInstanceOf(StickerLimitReachedException::class.java)
        assertThat(writes).isEmpty()
        assertThat(setting.library.value.stickers).hasSize(StickerLibraryCodec.MAX_STICKERS)
    }

    @Test
    fun `a stale read does not undo an edit until its echo arrives`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = catFavourite
        val setting = createSetting(roomListService = roomListService, stored = { stored })
        roomListService.postState(RoomListService.State.Running)
        setting.preload()
        runCurrent()

        launch { setting.unfavourite(cat.url) }
        runCurrent()
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.library.value.favourites).isEmpty()

        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.library.value.favourites).isEmpty()

        stored = """{"favourites":[],"v":1}"""
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.library.value.favourites).isEmpty()

        stored = dogFavourite
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.library.value.favourites).containsExactly(dog)
    }

    @Test
    fun `a restarted room list accepts a value other than the unechoed edit`() = runTest {
        val roomListService = FakeRoomListService()
        val setting = createSetting(roomListService = roomListService, stored = { catFavourite })
        roomListService.postState(RoomListService.State.Running)
        setting.preload()
        runCurrent()
        setting.unfavourite(cat.url)
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)

        roomListService.postState(RoomListService.State.Idle)
        runCurrent()
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        roomListService.postState(RoomListService.State.Running)
        settle()

        assertThat(setting.library.value.favourites).containsExactly(cat)
    }

    @Test
    fun `another device's library is accepted when this device's write never shows in the store`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = null
        val setting = createSetting(roomListService = roomListService, stored = { stored })
        roomListService.postState(RoomListService.State.Running)
        setting.preload()
        runCurrent()
        setting.favourite(cat)

        stored = dogFavourite
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.library.value.favourites).containsExactly(cat)

        advanceTimeBy(ACCOUNT_DATA_ECHO_TIMEOUT)
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.library.value.favourites).containsExactly(dog)
    }

    @Test
    fun `an edit without a sync since the last write builds on that write`() = runTest {
        val setting = createSetting(stored = { """{"v":1}""" })
        setting.preload()
        runCurrent()
        setting.favourite(cat)
        advanceTimeBy(ACCOUNT_DATA_ECHO_TIMEOUT * 2)

        setting.favourite(dog)

        assertThat(setting.library.value.favourites).containsExactly(dog, cat).inOrder()
    }

    @Test
    fun `an edit keeps what another device stored since the last refresh`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        var stored: String? = null
        val setting = createSetting(stored = { stored }, writes = writes)
        setting.preload()
        runCurrent()

        stored = dogFavourite
        setting.favourite(cat)

        assertThat(StickerLibraryCodec.decode(parseJsonObject(writes.single().second)).favourites).containsExactly(cat, dog).inOrder()
    }

    @Test
    fun `an edit before the library is loaded keeps the stored one`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(stored = { dogFavourite }, writes = writes)

        setting.favourite(cat)

        assertThat(StickerLibraryCodec.decode(parseJsonObject(writes.single().second)).favourites).containsExactly(cat, dog).inOrder()
    }

    @Test
    fun `an edit is refused when the stored library cannot be read`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(readResult = { Result.failure(Exception("store")) }, writes = writes)

        assertThat(setting.favourite(cat).isFailure).isTrue()
        assertThat(setting.library.value.favourites).isEmpty()
        assertThat(writes).isEmpty()
    }

    @Test
    fun `a failed write puts the stored library back`() = runTest {
        val cache = InMemoryAccountDataCache()
        val setting = createSetting(cache = cache, stored = { catFavourite }, writeResult = { Result.failure(Exception("offline")) })
        setting.preload()
        runCurrent()

        val result = setting.favourite(dog)

        assertThat(result.isFailure).isTrue()
        assertThat(setting.library.value.favourites).containsExactly(cat)
        assertThat(cache.entries[StickerLibraryCodec.EVENT_TYPE]).isEqualTo(parseJsonObject(catFavourite).toString())
    }

    @Test
    fun `a failed write does not undo a newer edit`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(
            writes = writes,
            writeResult = { if (writes.size == 1) Result.failure(Exception("offline")) else Result.success(Unit) },
        )
        setting.preload()
        runCurrent()

        launch { setting.favourite(cat) }
        launch { setting.favourite(dog) }
        settle()

        assertThat(writes).hasSize(2)
        assertThat(setting.library.value.favourites).containsExactly(dog, cat).inOrder()
    }

    @Test
    fun `a slow read does not replace a newer one`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        var reads = 0
        val setting = createSetting(
            readResult = {
                if (reads++ == 0) {
                    delay(1.seconds)
                    Result.success(noFavourites)
                } else {
                    Result.success(dogFavourite)
                }
            },
            writes = writes,
        )

        launch { setting.favourite(cat) }
        runCurrent()
        setting.preload()
        runCurrent()
        assertThat(setting.library.value.favourites).containsExactly(dog)
        advanceTimeBy(2.seconds)
        settle()

        assertThat(writes.favourites()).containsExactly(listOf(cat, dog))
        assertThat(setting.library.value.favourites).containsExactly(cat, dog).inOrder()
    }

    @Test
    fun `a failed edit shows what another device stored meanwhile`() = runTest {
        val roomListService = FakeRoomListService()
        var stored = noFavourites
        val setting = createSetting(
            roomListService = roomListService,
            stored = { stored },
            writeResult = {
                delay(ACCOUNT_DATA_REFRESH_INTERVAL * 2)
                Result.failure(Exception("offline"))
            },
        )
        setting.preload()
        runCurrent()

        val edit = async { setting.favourite(cat) }
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL + 1.seconds)
        stored = dogFavourite
        roomListService.emitSyncUpdate()
        runCurrent()
        assertThat(setting.library.value.favourites).containsExactly(cat)

        assertThat(edit.await().isFailure).isTrue()
        assertThat(setting.library.value.favourites).containsExactly(dog)
    }

    @Test
    fun `an echo that arrives before the server answers still counts`() = runTest {
        val roomListService = FakeRoomListService()
        var stored = noFavourites
        val setting = createSetting(
            roomListService = roomListService,
            stored = { stored },
            writeResult = {
                delay(ACCOUNT_DATA_REFRESH_INTERVAL * 2)
                Result.success(Unit)
            },
        )
        setting.preload()
        runCurrent()

        val edit = async { setting.favourite(dog) }
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL + 1.seconds)
        stored = dogFavourite
        roomListService.emitSyncUpdate()
        runCurrent()
        assertThat(edit.await().isSuccess).isTrue()

        stored = catAndDogFavourites
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.library.value.favourites).containsExactly(cat, dog).inOrder()
    }

    @Test
    fun `the late echo of an undone edit does not bring it back`() = runTest {
        val roomListService = FakeRoomListService()
        val writes = mutableListOf<Pair<String, String>>()
        var stored = dogFavourite
        val setting = createSetting(roomListService = roomListService, stored = { stored }, writes = writes)
        setting.preload()
        runCurrent()
        setting.favourite(cat)
        setting.unfavourite(cat.url)
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()

        stored = catAndDogFavourites
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.library.value.favourites).containsExactly(dog)

        setting.favourite(bird)
        assertThat(writes.favourites().last()).containsExactly(bird, dog).inOrder()
    }

    @Test
    fun `an undone edit stays undone when another device had stored the same library before`() = runTest {
        val roomListService = FakeRoomListService()
        var stored = dogFavourite
        val setting = createSetting(roomListService = roomListService, stored = { stored })
        setting.preload()
        runCurrent()
        setting.favourite(cat)
        stored = noFavourites
        setting.unfavourite(cat.url)
        setting.unfavourite(dog.url)
        roomListService.emitSyncUpdate()
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        settle()

        stored = catAndDogFavourites
        roomListService.emitSyncUpdate()
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        settle()
        assertThat(setting.library.value.favourites).isEmpty()
    }

    @Test
    fun `undoing an edit on another device is accepted once the store has caught up`() = runTest {
        val roomListService = FakeRoomListService()
        val writes = mutableListOf<Pair<String, String>>()
        var stored = noFavourites
        val setting = createSetting(roomListService = roomListService, stored = { stored }, writes = writes)
        setting.preload()
        runCurrent()
        setting.favourite(dog)
        setting.favourite(cat)
        stored = catAndDogFavourites
        roomListService.emitSyncUpdate()
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        settle()

        stored = dogFavourite
        roomListService.emitSyncUpdate()
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        settle()
        assertThat(setting.library.value.favourites).containsExactly(dog)

        setting.favourite(bird)
        assertThat(writes.favourites().last()).containsExactly(bird, dog).inOrder()
    }

    @Test
    fun `an edit reads the store again when a write failed after its read was overtaken`() = runTest {
        val roomListService = FakeRoomListService()
        val writes = mutableListOf<Pair<String, String>>()
        val firstWrite = CompletableDeferred<Result<Unit>>()
        val slowRead = CompletableDeferred<Unit>()
        var stored = noFavourites
        var reads = 0
        val setting = createSetting(
            roomListService = roomListService,
            readResult = {
                // The second edit's read, and the one made after the first write fails.
                if (++reads == 4 || reads == 6) slowRead.await()
                Result.success(stored)
            },
            writes = writes,
            writeResult = { if (writes.size == 1) firstWrite.await() else Result.success(Unit) },
        )
        setting.preload()
        runCurrent()
        assertThat(reads).isEqualTo(2)
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        launch { setting.favourite(cat) }
        settle()
        stored = dogFavourite
        val edit = async { setting.favourite(bird) }
        runCurrent()
        roomListService.emitSyncUpdate()
        runCurrent()
        assertThat(reads).isEqualTo(5)

        firstWrite.complete(Result.failure(Exception("offline")))
        runCurrent()
        assertThat(reads).isEqualTo(6)
        slowRead.complete(Unit)

        assertThat(edit.await().isSuccess).isTrue()
        assertThat(writes.favourites().last()).containsExactly(bird, dog).inOrder()
    }

    @Test
    fun `a sync handled late counts from when it arrived`() = runTest {
        val roomListService = FakeRoomListService()
        val setting = createSetting(roomListService = roomListService, stored = { noFavourites })
        setting.preload()
        runCurrent()
        setting.favourite(cat)

        advanceTimeBy(ACCOUNT_DATA_ECHO_TIMEOUT - 2.seconds)
        roomListService.emitSyncUpdate()
        advanceTimeBy(1.seconds)
        // Before the echo is overdue, but read only after it is.
        roomListService.emitSyncUpdate()
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        settle()
        assertThat(setting.library.value.favourites).containsExactly(cat)

        roomListService.emitSyncUpdate()
        advanceTimeBy(ACCOUNT_DATA_REFRESH_INTERVAL)
        settle()
        assertThat(setting.library.value.favourites).isEmpty()
    }

    @Test
    fun `saving the same sticker twice adds it once`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(writes = writes)
        setting.preload()
        runCurrent()

        val saves = List(2) { async { setting.add(cat) } }
        settle()

        assertThat(saves.map { it.await().isSuccess }).containsExactly(true, true)
        assertThat(setting.library.value.stickers.map { it.image }).containsExactly(cat)
        assertThat(writes).hasSize(1)
    }

    @Test
    fun `saving a sticker again tries again when the save it relied on fails`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(writes = writes, writeResult = { Result.failure(Exception("offline")) })
        setting.preload()
        runCurrent()

        val saves = List(2) { async { setting.add(cat) } }
        settle()

        assertThat(saves.map { it.await().isSuccess }).containsExactly(false, false)
        assertThat(setting.library.value.stickers).isEmpty()
        assertThat(writes).hasSize(2)
    }

    @Test
    fun `saving a sticker again waits for a sync when the connection was lost meanwhile`() = runTest {
        val roomListService = FakeRoomListService()
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(
            roomListService = roomListService,
            writes = writes,
            writeResult = {
                roomListService.postState(RoomListService.State.Error)
                Result.failure(Exception("offline"))
            },
        )
        setting.preload()
        runCurrent()

        val saves = List(2) { async { setting.add(cat) } }
        advanceTimeBy(ACCOUNT_DATA_SYNC_TIMEOUT)
        settle()

        assertThat(saves.map { it.await().isSuccess }).containsExactly(false, false)
        assertThat(writes).hasSize(1)
    }

    @Test
    fun `a sticker another device already saved is not added again`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(stored = { """{"images":{"a":{"body":"Cat","url":"mxc://gua.global/cat"}},"v":1}""" }, writes = writes)

        assertThat(setting.add(cat).isSuccess).isTrue()

        assertThat(setting.library.value.stickers.map { it.shortcode }).containsExactly("a")
        assertThat(writes).isEmpty()
    }

    @Test
    fun `edits reach the server in order whichever thread runs first`() = runTest {
        val dispatcher = LastInFirstOutDispatcher()
        val sessionScope = CoroutineScope(dispatcher)
        val writes = mutableListOf<Pair<String, String>>()
        val roomListService = FakeRoomListService().apply { postState(RoomListService.State.Running) }
        val setting = DefaultStickerLibrarySetting(
            matrixClient = object : MatrixClient by FakeMatrixClient(roomListService = roomListService) {
                override suspend fun getAccountData(eventType: String) = Result.success(noFavourites)

                override suspend fun setAccountData(eventType: String, content: String): Result<Unit> {
                    writes += eventType to content
                    return Result.success(Unit)
                }
            },
            cache = InMemoryAccountDataCache(),
            sessionCoroutineScope = sessionScope,
            clock = FakeSystemClock(),
        )

        launch { setting.favourite(dog) }
        launch { setting.favourite(cat) }
        runCurrent()
        dispatcher.runAll()
        runCurrent()
        sessionScope.cancel()

        assertThat(writes.favourites()).containsExactly(listOf(dog), listOf(cat, dog)).inOrder()
    }

    @Test
    fun `an edit waits until the room list has synced, then keeps what another device stored`() = runTest {
        val roomListService = FakeRoomListService()
        val writes = mutableListOf<Pair<String, String>>()
        var stored = noFavourites
        val setting = createSetting(roomListService = roomListService, isSynced = false, stored = { stored }, writes = writes)

        val edit = async { setting.favourite(cat) }
        advanceTimeBy(5.seconds)
        assertThat(writes).isEmpty()

        stored = dogFavourite
        roomListService.postState(RoomListService.State.Running)
        assertThat(edit.await().isSuccess).isTrue()
        assertThat(writes.favourites()).containsExactly(listOf(cat, dog))
    }

    @Test
    fun `edits that waited for the same sync are applied in the order they were made`() = runTest {
        val roomListService = FakeRoomListService()
        val writes = mutableListOf<Pair<String, String>>()
        var reads = 0
        val setting = createSetting(
            roomListService = roomListService,
            isSynced = false,
            readResult = {
                if (reads++ == 0) delay(1.seconds)
                Result.success("""{"images":{"a":{"body":"Cat","url":"mxc://gua.global/cat"}},"v":1}""")
            },
            writes = writes,
        )

        launch { setting.favourite(cat) }
        launch { setting.delete("a") }
        runCurrent()
        roomListService.postState(RoomListService.State.Running)
        advanceTimeBy(2.seconds)
        settle()

        assertThat(writes.favourites()).containsExactly(listOf(cat), emptyList<StickerImage>()).inOrder()
        assertThat(setting.library.value.stickers).isEmpty()
    }

    @Test
    fun `an edit that waits for a sync is stored even when the screen that asked has closed`() = runTest {
        val roomListService = FakeRoomListService()
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(roomListService = roomListService, isSynced = false, stored = { noFavourites }, writes = writes)

        val screen = launch { setting.favourite(cat) }
        runCurrent()
        screen.cancel()
        roomListService.postState(RoomListService.State.Running)
        settle()

        assertThat(writes.favourites()).containsExactly(listOf(cat))
    }

    @Test
    fun `an edit is refused when the room list does not sync`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(isSynced = false, stored = { noFavourites }, writes = writes)

        val edit = async { setting.favourite(cat) }
        advanceTimeBy(ACCOUNT_DATA_SYNC_TIMEOUT)
        settle()

        assertThat(edit.await().isFailure).isTrue()
        assertThat(setting.library.value.favourites).isEmpty()
        assertThat(writes).isEmpty()
    }

    @Test
    fun `deleting a sticker writes it out of the favourites too`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val stored = """{"favourites":[{"url":"mxc://gua.global/cat"}],"images":{"a":{"url":"mxc://gua.global/cat"}},"v":1}"""
        val setting = createSetting(stored = { stored }, writes = writes)
        setting.preload()
        runCurrent()

        setting.delete("a")

        assertThat(parseJsonObject(writes.single().second)).isEqualTo(parseJsonObject("""{"favourites":[],"images":{},"v":1}"""))
    }

    private fun TestScope.settle() {
        advanceTimeBy(10)
        runCurrent()
    }

    private fun List<Pair<String, String>>.favourites() = map { StickerLibraryCodec.decode(parseJsonObject(it.second)).favourites }

    private suspend fun TestScope.createSetting(
        cache: InMemoryAccountDataCache = InMemoryAccountDataCache(),
        roomListService: FakeRoomListService = FakeRoomListService(),
        isSynced: Boolean = true,
        stored: () -> String? = { null },
        readResult: suspend () -> Result<String?> = { Result.success(stored()) },
        writes: MutableList<Pair<String, String>> = mutableListOf(),
        writeResult: suspend () -> Result<Unit> = { Result.success(Unit) },
        now: Long = 0,
    ): DefaultStickerLibrarySetting {
        if (isSynced) roomListService.postState(RoomListService.State.Running)
        return DefaultStickerLibrarySetting(
            matrixClient = object : MatrixClient by FakeMatrixClient(roomListService = roomListService) {
                override suspend fun getAccountData(eventType: String): Result<String?> {
                    assertThat(eventType).isEqualTo(StickerLibraryCodec.EVENT_TYPE)
                    return readResult()
                }

                override suspend fun setAccountData(eventType: String, content: String): Result<Unit> = simulateLongTask {
                    writes += eventType to content
                    writeResult()
                }
            },
            cache = cache,
            sessionCoroutineScope = backgroundScope,
            clock = FakeSystemClock(now),
        )
    }

    /** A thread pool gives no order between two coroutines that were just started. */
    private class LastInFirstOutDispatcher : CoroutineDispatcher() {
        private val blocks = ArrayDeque<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            blocks.addLast(block)
        }

        fun runAll() {
            while (blocks.isNotEmpty()) blocks.removeLast().run()
        }
    }
}
