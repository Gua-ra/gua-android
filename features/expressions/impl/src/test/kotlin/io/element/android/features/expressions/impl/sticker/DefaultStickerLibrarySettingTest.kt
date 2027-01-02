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
    fun `exposes the cached library when the account data read fails`() = runTest {
        val cache = InMemoryAccountDataCache(mapOf(StickerLibraryCodec.EVENT_TYPE to catFavourite))
        val setting = createSetting(cache = cache, readResult = { Result.failure(Exception("store")) })

        assertThat(setting.library.value.favourites).isEmpty()
        setting.preload()
        runCurrent()

        assertThat(setting.library.value.favourites).containsExactly(cat)
    }

    @Test
    fun `replaces the cached library with the stored account data on preload`() = runTest {
        val cache = InMemoryAccountDataCache(mapOf(StickerLibraryCodec.EVENT_TYPE to catFavourite))
        val setting = createSetting(cache = cache, stored = { dogFavourite })

        setting.preload()
        runCurrent()

        assertThat(setting.library.value.favourites).containsExactly(dog)
        assertThat(parseJsonObject(cache.entries[StickerLibraryCodec.EVENT_TYPE])).isEqualTo(parseJsonObject(dogFavourite))
    }

    @Test
    fun `discards the cached library only when the store is still empty after a sync`() = runTest {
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
    fun `limits sync-triggered reads to one every five seconds without dropping the last update`() = runTest {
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
    fun `applies an edit optimistically before storing and caching it`() = runTest {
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
    fun `applies consecutive edits cumulatively and preserves unknown keys`() = runTest {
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
    fun `rejects a new sticker without a write when the library is full`() = runTest {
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
    fun `ignores stale reads until the local edit is echoed`() = runTest {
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
    fun `accepts the stored library after a room list restart if the edit has not been echoed`() = runTest {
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
    fun `accepts a library from another device after the echo timeout`() = runTest {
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
    fun `applies an edit on top of an unechoed write when no sync has occurred since`() = runTest {
        val setting = createSetting(stored = { """{"v":1}""" })
        setting.preload()
        runCurrent()
        setting.favourite(cat)
        advanceTimeBy(ACCOUNT_DATA_ECHO_TIMEOUT * 2)

        setting.favourite(dog)

        assertThat(setting.library.value.favourites).containsExactly(dog, cat).inOrder()
    }

    @Test
    fun `preserves changes stored by another device since the last refresh when applying an edit`() = runTest {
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
    fun `applies an edit to the stored library when preload has not run`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(stored = { dogFavourite }, writes = writes)

        setting.favourite(cat)

        assertThat(StickerLibraryCodec.decode(parseJsonObject(writes.single().second)).favourites).containsExactly(cat, dog).inOrder()
    }

    @Test
    fun `rejects an edit when the stored library cannot be read`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(readResult = { Result.failure(Exception("store")) }, writes = writes)

        assertThat(setting.favourite(cat).isFailure).isTrue()
        assertThat(setting.library.value.favourites).isEmpty()
        assertThat(writes).isEmpty()
    }

    @Test
    fun `rolls back to the stored library when the write fails`() = runTest {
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
    fun `does not roll back a newer edit when an earlier write fails`() = runTest {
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
    fun `ignores the result of a read that completes after a newer read`() = runTest {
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
    fun `rolls back a failed edit to the latest library stored by another device`() = runTest {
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
    fun `accepts an echo received before the write request completes`() = runTest {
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
    fun `ignores a late echo of a reverted edit`() = runTest {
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
    fun `does not treat an identical library from another device as an echo`() = runTest {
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
    fun `accepts a revert made on another device after the last write is echoed`() = runTest {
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
    fun `rereads the store before applying an edit when a failed write follows a skipped read`() = runTest {
        val roomListService = FakeRoomListService()
        val writes = mutableListOf<Pair<String, String>>()
        val firstWrite = CompletableDeferred<Result<Unit>>()
        val slowRead = CompletableDeferred<Unit>()
        var stored = noFavourites
        var reads = 0
        val setting = createSetting(
            roomListService = roomListService,
            readResult = {
                // Read 4 is for the second edit. Read 6 follows the failure of the first write.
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
    fun `evaluates the echo timeout when a sync is received, even if the refresh is delayed`() = runTest {
        val roomListService = FakeRoomListService()
        val setting = createSetting(roomListService = roomListService, stored = { noFavourites })
        setting.preload()
        runCurrent()
        setting.favourite(cat)

        advanceTimeBy(ACCOUNT_DATA_ECHO_TIMEOUT - 2.seconds)
        roomListService.emitSyncUpdate()
        advanceTimeBy(1.seconds)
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
    fun `adds a sticker once when it is saved twice concurrently`() = runTest {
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
    fun `retries the write for a concurrent duplicate save when the first write fails`() = runTest {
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
    fun `fails a concurrent duplicate save without another write when the connection is lost and not restored`() = runTest {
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
    fun `does not add a sticker that another device has already saved`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(stored = { """{"images":{"a":{"body":"Cat","url":"mxc://gua.global/cat"}},"v":1}""" }, writes = writes)

        assertThat(setting.add(cat).isSuccess).isTrue()

        assertThat(setting.library.value.stickers.map { it.shortcode }).containsExactly("a")
        assertThat(writes).isEmpty()
    }

    @Test
    fun `sends edits in call order regardless of coroutine scheduling`() = runTest {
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
    fun `delays an edit until the room list is synced and applies it to the synced library`() = runTest {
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
    fun `applies edits waiting for the same sync in call order`() = runTest {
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
    fun `completes an edit waiting for a sync after the caller is cancelled`() = runTest {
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
    fun `rejects an edit when the room list does not sync before the timeout`() = runTest {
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
    fun `removes a deleted sticker from the favourites`() = runTest {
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

    /** Simulates a thread pool that runs concurrently started coroutines in reverse order. */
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
