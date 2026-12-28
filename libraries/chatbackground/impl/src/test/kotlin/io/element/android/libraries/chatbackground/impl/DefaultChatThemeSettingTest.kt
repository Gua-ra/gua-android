/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundCodec
import io.element.android.libraries.chatbackground.api.ChatBackgroundPhotoUpload
import io.element.android.libraries.chatbackground.api.ChatBackgroundPreset
import io.element.android.libraries.chatbackground.api.ChatBubbleColor
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.chatbackground.api.ChatThemeDefaultContent
import io.element.android.libraries.chatbackground.api.ChatThemeEdit
import io.element.android.libraries.matrix.api.paths.SessionPaths
import io.element.android.libraries.matrix.api.roomlist.RoomListService
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.roomlist.FakeRoomListService
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultChatThemeSettingTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val oceanTeal = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Ocean), ChatBubbleColor.Teal)
    private val oceanTealContent = """{"bubble":"teal","kind":"preset","preset":"ocean","v":1}"""
    private val dawnBlue = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Dawn), ChatBubbleColor.Blue)
    private val dawnBlueContent = """{"bubble":"blue","kind":"preset","preset":"dawn","v":1}"""
    private val dawnGreen = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Dawn), ChatBubbleColor.Green)
    private val dawnGreenContent = """{"bubble":"green","kind":"preset","preset":"dawn","v":1}"""
    private val oceanPurple = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Ocean), ChatBubbleColor.Purple)

    @Test
    fun `the cached default shows before the store is read`() = runTest {
        val setting = createSetting(cache = InMemoryChatBackgroundCache(defaultTheme = oceanTealContent), readResult = { Result.failure(Exception("store")) })

        assertThat(setting.theme.value).isEqualTo(ChatTheme.STOCK)
        setting.preload()
        runCurrent()

        assertThat(setting.theme.value).isEqualTo(oceanTeal)
    }

    @Test
    fun `a cached default with a retired artwork shows the one that replaced it before the store is read`() = runTest {
        val retired = """{"art":"currents-live","bubble":"purple","fallback_preset":"lavender","kind":"art","v":1}"""
        val cache = InMemoryChatBackgroundCache(defaultTheme = retired)
        val setting = createSetting(cache = cache, readResult = { Result.failure(Exception("store")) })

        setting.preload()
        runCurrent()

        assertThat(setting.theme.value).isEqualTo(ChatArtwork.Currents.theme)
        assertThat(setting.isContentUnderstood.value).isTrue()
        assertThat(cache.defaultTheme).isEqualTo(retired)
    }

    @Test
    fun `the stored default replaces the cached one at session start and is cached`() = runTest {
        val cache = InMemoryChatBackgroundCache(defaultTheme = oceanTealContent)
        val setting = createSetting(cache = cache, stored = { dawnBlueContent })

        setting.preload()
        runCurrent()

        assertThat(setting.theme.value).isEqualTo(dawnBlue)
        assertThat(cache.defaultTheme).isEqualTo(dawnBlueContent)
    }

    @Test
    fun `an empty store keeps the cached default until a sync confirms there is none`() = runTest {
        val roomListService = FakeRoomListService()
        val setting = createSetting(cache = InMemoryChatBackgroundCache(defaultTheme = oceanTealContent), roomListService = roomListService)

        setting.preload()
        runCurrent()
        assertThat(setting.theme.value).isEqualTo(oceanTeal)

        roomListService.emitSyncUpdate()
        runCurrent()
        assertThat(setting.theme.value).isEqualTo(ChatTheme.STOCK)
    }

    @Test
    fun `a default changed on another device is read after a sync`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = oceanTealContent
        val setting = createSetting(roomListService = roomListService, stored = { stored })
        setting.preload()
        runCurrent()
        assertThat(setting.theme.value).isEqualTo(oceanTeal)

        stored = "{}"
        roomListService.emitSyncUpdate()
        runCurrent()

        assertThat(setting.theme.value).isEqualTo(ChatTheme.STOCK)
    }

    @Test
    fun `the room list running again reads the store`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = null
        val setting = createSetting(roomListService = roomListService, stored = { stored })
        setting.preload()
        runCurrent()

        stored = dawnBlueContent
        roomListService.postState(RoomListService.State.Running)
        runCurrent()

        assertThat(setting.theme.value).isEqualTo(dawnBlue)
    }

    @Test
    fun `sync updates are read at most once every five seconds, and the last one is not lost`() = runTest {
        val roomListService = FakeRoomListService()
        var reads = 0
        var stored: String? = null
        val setting = createSetting(
            roomListService = roomListService,
            readResult = {
                reads++
                Result.success(stored)
            },
        )
        setting.preload()
        runCurrent()
        assertThat(reads).isEqualTo(1)

        roomListService.emitSyncUpdate()
        runCurrent()
        assertThat(reads).isEqualTo(2)

        stored = oceanTealContent
        repeat(3) {
            roomListService.emitSyncUpdate()
            advanceTimeBy(1.seconds)
            runCurrent()
        }
        assertThat(reads).isEqualTo(2)
        assertThat(setting.theme.value).isEqualTo(ChatTheme.STOCK)

        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        runCurrent()
        assertThat(reads).isEqualTo(3)
        assertThat(setting.theme.value).isEqualTo(oceanTeal)
    }

    @Test
    fun `setting a default shows it at once, then stores and caches it`() = runTest {
        val cache = InMemoryChatBackgroundCache()
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(cache = cache, writes = writes)
        setting.preload()
        runCurrent()

        launch { setting.set(ChatThemeEdit.Theme(dawnBlue)) }
        runCurrent()
        assertThat(setting.theme.value).isEqualTo(dawnBlue)
        assertThat(writes).isEmpty()

        settle()
        assertThat(writes).containsExactly("global.gua.chat_theme" to dawnBlueContent)
        assertThat(cache.defaultTheme).isEqualTo(dawnBlueContent)
    }

    @Test
    fun `clearing the default writes an empty theme`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(stored = { oceanTealContent }, writes = writes)
        setting.preload()
        runCurrent()

        assertThat(setting.set(ChatThemeEdit.Remove).isSuccess).isTrue()

        assertThat(writes).containsExactly("global.gua.chat_theme" to "{}")
        assertThat(setting.theme.value).isEqualTo(ChatTheme.STOCK)
    }

    @Test
    fun `a stale read does not undo a write until its echo arrives`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = oceanTealContent
        val setting = createSetting(roomListService = roomListService, stored = { stored })
        roomListService.postState(RoomListService.State.Running)
        setting.preload()
        runCurrent()

        launch { setting.set(ChatThemeEdit.Theme(dawnBlue)) }
        runCurrent()
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.theme.value).isEqualTo(dawnBlue)

        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.theme.value).isEqualTo(dawnBlue)

        stored = dawnBlueContent
        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.theme.value).isEqualTo(dawnBlue)

        stored = oceanTealContent
        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.theme.value).isEqualTo(oceanTeal)
    }

    @Test
    fun `a restarted room list accepts a value other than the unechoed write`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = oceanTealContent
        val setting = createSetting(roomListService = roomListService, stored = { stored })
        roomListService.postState(RoomListService.State.Running)
        setting.preload()
        runCurrent()
        setting.set(ChatThemeEdit.Theme(dawnBlue))
        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)

        roomListService.postState(RoomListService.State.Idle)
        runCurrent()
        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        roomListService.postState(RoomListService.State.Running)
        settle()

        assertThat(setting.theme.value).isEqualTo(oceanTeal)
    }

    @Test
    fun `a default stored on another device before the echo is read is taken at the first sync after the echo wait`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = oceanTealContent
        val cache = InMemoryChatBackgroundCache()
        val setting = createSetting(cache = cache, roomListService = roomListService, stored = { stored })
        roomListService.postState(RoomListService.State.Running)
        setting.preload()
        runCurrent()
        launch { setting.set(ChatThemeEdit.Theme(dawnBlue)) }
        runCurrent()

        stored = dawnGreenContent
        advanceTimeBy(CHAT_THEME_ECHO_TIMEOUT)
        settle()
        assertThat(setting.theme.value).isEqualTo(dawnBlue)

        roomListService.emitSyncUpdate()
        settle()

        assertThat(setting.theme.value).isEqualTo(dawnGreen)
        assertThat(cache.defaultTheme).isEqualTo(dawnGreenContent)
    }

    @Test
    fun `a sync noticed before the echo wait ends does not settle it, even when its read comes after`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = oceanTealContent
        val setting = createSetting(roomListService = roomListService, stored = { stored })
        roomListService.postState(RoomListService.State.Running)
        setting.preload()
        runCurrent()
        launch { setting.set(ChatThemeEdit.Theme(dawnBlue)) }
        runCurrent()

        stored = dawnGreenContent
        advanceTimeBy(26.seconds)
        roomListService.emitSyncUpdate()
        runCurrent()
        assertThat(setting.theme.value).isEqualTo(dawnBlue)

        advanceTimeBy(3.seconds)
        roomListService.emitSyncUpdate()
        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        settle()
        assertThat(setting.theme.value).isEqualTo(dawnBlue)

        roomListService.emitSyncUpdate()
        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        settle()
        assertThat(setting.theme.value).isEqualTo(dawnGreen)
    }

    @Test
    fun `a newer write starts the echo wait again`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = oceanTealContent
        val setting = createSetting(roomListService = roomListService, stored = { stored })
        roomListService.postState(RoomListService.State.Running)
        setting.preload()
        runCurrent()
        launch { setting.set(ChatThemeEdit.Theme(dawnBlue)) }
        runCurrent()
        advanceTimeBy(20.seconds)
        launch { setting.set(ChatThemeEdit.Theme(oceanPurple)) }
        runCurrent()

        stored = dawnGreenContent
        advanceTimeBy(CHAT_THEME_ECHO_TIMEOUT - 1.seconds)
        roomListService.emitSyncUpdate()
        runCurrent()
        assertThat(setting.theme.value).isEqualTo(oceanPurple)

        advanceTimeBy(1.seconds)
        settle()
        roomListService.emitSyncUpdate()
        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        settle()
        assertThat(setting.theme.value).isEqualTo(dawnGreen)
    }

    @Test
    fun `a newer write of the same content starts the echo wait again`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = oceanTealContent
        val setting = createSetting(roomListService = roomListService, stored = { stored })
        roomListService.postState(RoomListService.State.Running)
        setting.preload()
        runCurrent()
        launch { setting.set(ChatThemeEdit.Remove) }
        runCurrent()
        advanceTimeBy(20.seconds)
        launch { setting.set(ChatThemeEdit.Remove) }
        runCurrent()

        stored = dawnGreenContent
        advanceTimeBy(11.seconds)
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.theme.value).isEqualTo(ChatTheme.STOCK)

        advanceTimeBy(20.seconds)
        roomListService.emitSyncUpdate()
        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        settle()
        assertThat(setting.theme.value).isEqualTo(dawnGreen)
    }

    @Test
    fun `a failed write neither ends nor restarts the echo wait of the write before it`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = oceanTealContent
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(
            roomListService = roomListService,
            stored = { stored },
            writes = writes,
            writeResult = { if (writes.size >= 2) Result.failure(Exception("offline")) else Result.success(Unit) },
        )
        roomListService.postState(RoomListService.State.Running)
        setting.preload()
        runCurrent()
        launch { setting.set(ChatThemeEdit.Theme(dawnBlue)) }
        runCurrent()
        advanceTimeBy(10.seconds)
        assertThat(setting.set(ChatThemeEdit.Theme(oceanPurple)).isFailure).isTrue()

        stored = dawnGreenContent
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.theme.value).isEqualTo(dawnBlue)

        advanceTimeBy(21.seconds)
        assertThat(setting.set(ChatThemeEdit.Theme(oceanPurple)).isFailure).isTrue()
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.theme.value).isEqualTo(dawnGreen)
    }

    @Test
    fun `the end of the echo wait deletes the local photo only at a sync, as another device's wallpaper does`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = oceanTealContent
        val cache = InMemoryChatBackgroundCache()
        val sessionPaths = aSessionPaths()
        val setting = createSetting(cache = cache, roomListService = roomListService, stored = { stored }, sessionPaths = sessionPaths)
        roomListService.postState(RoomListService.State.Running)
        setting.preload()
        runCurrent()
        roomListService.emitSyncUpdate()
        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        settle()
        setting.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500)
        launch { setting.set(ChatThemeEdit.Bubbles(ChatBubbleColor.Pink, null)) }
        runCurrent()

        stored = dawnGreenContent
        roomListService.emitSyncUpdate()
        advanceTimeBy(CHAT_THEME_ECHO_TIMEOUT)
        settle()

        val file = photoFiles(sessionPaths).single()
        assertThat(setting.theme.value).isEqualTo(ChatTheme(aLocalPhoto(file), ChatBubbleColor.Pink))
        assertThat(cache.defaultPhoto).isNotNull()

        roomListService.emitSyncUpdate()
        settle()

        assertThat(setting.theme.value).isEqualTo(dawnGreen)
        assertThat(photoFiles(sessionPaths)).isEmpty()
        assertThat(cache.defaultPhoto).isNull()
    }

    @Test
    fun `a failed write puts the stored default back`() = runTest {
        val cache = InMemoryChatBackgroundCache()
        val setting = createSetting(cache = cache, stored = { oceanTealContent }, writeResult = { Result.failure(Exception("offline")) })
        setting.preload()
        runCurrent()

        val result = setting.set(ChatThemeEdit.Theme(dawnBlue))

        assertThat(result.isFailure).isTrue()
        assertThat(setting.theme.value).isEqualTo(oceanTeal)
        assertThat(cache.defaultTheme).isEqualTo(oceanTealContent)
    }

    @Test
    fun `a failed write does not undo a newer request`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(
            writes = writes,
            writeResult = { if (writes.size == 1) Result.failure(Exception("offline")) else Result.success(Unit) },
        )
        setting.preload()
        runCurrent()

        launch { setting.set(ChatThemeEdit.Theme(oceanTeal)) }
        launch { setting.set(ChatThemeEdit.Theme(dawnBlue)) }
        settle()

        assertThat(writes.map { it.second }).containsExactly(oceanTealContent, dawnBlueContent).inOrder()
        assertThat(setting.theme.value).isEqualTo(dawnBlue)
    }

    @Test
    fun `a bubble change keeps an artwork this build does not know, and the raw content is cached`() = runTest {
        val cache = InMemoryChatBackgroundCache()
        val writes = mutableListOf<Pair<String, String>>()
        val unknownArt = """{"art":"future-artwork","bubble":"teal","fallback_preset":"ocean","kind":"art","v":1}"""
        val setting = createSetting(cache = cache, stored = { unknownArt }, writes = writes)
        setting.preload()
        runCurrent()
        assertThat(setting.theme.value).isEqualTo(oceanTeal)
        assertThat(setting.isContentUnderstood.value).isFalse()
        assertThat(cache.defaultTheme).isEqualTo(unknownArt)

        assertThat(setting.set(ChatThemeEdit.Bubbles(ChatBubbleColor.Pink, null)).isSuccess).isTrue()

        val written = """{"art":"future-artwork","bubble":"pink","fallback_preset":"ocean","kind":"art","v":1}"""
        assertThat(writes).containsExactly("global.gua.chat_theme" to written)
        assertThat(cache.defaultTheme).isEqualTo(written)
    }

    @Test
    fun `an edit that keeps part of the default fails until the default is read, then starts from it`() = runTest {
        var stored: String? = null
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(cache = InMemoryChatBackgroundCache(defaultTheme = dawnBlueContent), stored = { stored }, writes = writes)
        setting.preload()
        runCurrent()

        assertThat(setting.set(ChatThemeEdit.Bubbles(ChatBubbleColor.Pink, null)).isFailure).isTrue()
        assertThat(setting.set(ChatThemeEdit.Wallpaper(ChatBackground.Preset(ChatBackgroundPreset.Dawn))).isFailure).isTrue()
        assertThat(writes).isEmpty()
        assertThat(setting.theme.value).isEqualTo(dawnBlue)

        stored = oceanTealContent
        assertThat(setting.set(ChatThemeEdit.Bubbles(ChatBubbleColor.Pink, null)).isSuccess).isTrue()
        assertThat(writes.single().second).isEqualTo("""{"bubble":"pink","kind":"preset","preset":"ocean","v":1}""")
    }

    @Test
    fun `a failed first write leaves the default unread, so a bubble change still fails`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(writes = writes, writeResult = { Result.failure(Exception("offline")) })
        setting.preload()
        runCurrent()

        assertThat(setting.set(ChatThemeEdit.Theme(oceanTeal)).isFailure).isTrue()
        assertThat(setting.set(ChatThemeEdit.Bubbles(ChatBubbleColor.Pink, null)).isFailure).isTrue()

        assertThat(writes.map { it.second }).containsExactly(oceanTealContent)
    }

    @Test
    fun `a photo that is not on the server is never written`() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val setting = createSetting(stored = { oceanTealContent }, writes = writes)
        setting.preload()
        runCurrent()

        val result = setting.set(ChatThemeEdit.Wallpaper(aPhoto(url = "file:///data/photo.jpg")))

        assertThat(result.isFailure).isTrue()
        assertThat(writes).isEmpty()
        assertThat(setting.theme.value).isEqualTo(oceanTeal)
    }

    @Test
    fun `a local photo is kept on this device only and shows with the stored bubbles`() = runTest {
        val cache = InMemoryChatBackgroundCache()
        val writes = mutableListOf<Pair<String, String>>()
        val sessionPaths = aSessionPaths()
        val setting = createSetting(cache = cache, stored = { oceanTealContent }, writes = writes, sessionPaths = sessionPaths)
        setting.preload()
        runCurrent()

        assertThat(setting.setLocalPhoto(aPhotoUpload, dim = 60, alignX = 0, alignY = 1000).isSuccess).isTrue()

        val file = photoFiles(sessionPaths).single()
        assertThat(file.readBytes()).isEqualTo(aPhotoUpload.data)
        assertThat(writes).isEmpty()
        assertThat(setting.theme.value).isEqualTo(ChatTheme(aLocalPhoto(file, dim = 60, alignX = 0, alignY = 1000), ChatBubbleColor.Teal))
        assertThat(setting.currentContent()).isEqualTo(ChatThemeDefaultContent(oceanTealContent, showsLocalPhoto = true))
        assertThat(cache.defaultPhoto?.fileName).isEqualTo(file.name)
        assertThat(cache.defaultPhoto?.basis).isEqualTo("""{"kind":"preset","preset":"ocean","v":1}""")
    }

    @Test
    fun `a local photo fails until the default is read, then survives the syncs after it`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = null
        val cache = InMemoryChatBackgroundCache()
        val sessionPaths = aSessionPaths()
        val setting = createSetting(cache = cache, roomListService = roomListService, stored = { stored }, sessionPaths = sessionPaths)
        setting.preload()
        runCurrent()

        assertThat(setting.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500).isFailure).isTrue()
        assertThat(photoFiles(sessionPaths)).isEmpty()
        assertThat(cache.defaultPhoto).isNull()

        stored = oceanTealContent
        roomListService.emitSyncUpdate()
        settle()
        assertThat(setting.theme.value).isEqualTo(oceanTeal)

        assertThat(setting.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500).isSuccess).isTrue()
        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()

        val file = photoFiles(sessionPaths).single()
        assertThat(setting.theme.value).isEqualTo(ChatTheme(aLocalPhoto(file), ChatBubbleColor.Teal))
        assertThat(cache.defaultPhoto?.fileName).isEqualTo(file.name)
    }

    @Test
    fun `a local photo is kept once a sync shows that no default is stored`() = runTest {
        val roomListService = FakeRoomListService()
        val sessionPaths = aSessionPaths()
        val setting = createSetting(roomListService = roomListService, sessionPaths = sessionPaths)
        setting.preload()
        runCurrent()
        roomListService.emitSyncUpdate()
        settle()

        assertThat(setting.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500).isSuccess).isTrue()

        assertThat(setting.theme.value.background).isEqualTo(aLocalPhoto(photoFiles(sessionPaths).single()))
    }

    @Test
    fun `a bubble change keeps the local photo`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = oceanTealContent
        val writes = mutableListOf<Pair<String, String>>()
        val sessionPaths = aSessionPaths()
        val setting = createSetting(roomListService = roomListService, stored = { stored }, writes = writes, sessionPaths = sessionPaths)
        setting.preload()
        runCurrent()
        setting.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500)

        assertThat(setting.set(ChatThemeEdit.Bubbles(ChatBubbleColor.Pink, null)).isSuccess).isTrue()
        stored = writes.single().second
        roomListService.emitSyncUpdate()
        settle()

        val file = photoFiles(sessionPaths).single()
        assertThat(stored).isEqualTo("""{"bubble":"pink","kind":"preset","preset":"ocean","v":1}""")
        assertThat(setting.theme.value).isEqualTo(ChatTheme(aLocalPhoto(file), ChatBubbleColor.Pink))
    }

    @Test
    fun `a wallpaper picked on another device deletes the local photo after a sync`() = runTest {
        val roomListService = FakeRoomListService()
        var stored: String? = oceanTealContent
        val cache = InMemoryChatBackgroundCache()
        val sessionPaths = aSessionPaths()
        val setting = createSetting(cache = cache, roomListService = roomListService, stored = { stored }, sessionPaths = sessionPaths)
        setting.preload()
        runCurrent()
        setting.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500)

        stored = dawnBlueContent
        roomListService.emitSyncUpdate()
        settle()

        assertThat(setting.theme.value).isEqualTo(dawnBlue)
        assertThat(photoFiles(sessionPaths)).isEmpty()
        assertThat(cache.defaultPhoto).isNull()
    }

    @Test
    fun `a read before the first sync does not delete the local photo`() = runTest {
        val roomListService = FakeRoomListService()
        val sessionPaths = aSessionPaths()
        val record = aKeptPhoto(sessionPaths)
        val cache = InMemoryChatBackgroundCache(defaultTheme = oceanTealContent, defaultPhoto = record)
        val setting = createSetting(cache = cache, roomListService = roomListService, stored = { dawnBlueContent }, sessionPaths = sessionPaths)

        setting.preload()
        runCurrent()
        roomListService.postState(RoomListService.State.Running)
        settle()

        assertThat(setting.theme.value).isEqualTo(dawnBlue)
        assertThat(photoFiles(sessionPaths).map { it.name }).containsExactly("kept.jpg")
        assertThat(cache.defaultPhoto).isEqualTo(record)

        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()

        assertThat(photoFiles(sessionPaths)).isEmpty()
        assertThat(cache.defaultPhoto).isNull()
    }

    @Test
    fun `a photo record that cannot be read leaves every photo file in place`() = runTest {
        val sessionPaths = aSessionPaths()
        val record = aKeptPhoto(sessionPaths)
        val cache = InMemoryChatBackgroundCache(defaultTheme = oceanTealContent, defaultPhoto = record, defaultPhotoReadError = IOException("disk"))
        val setting = createSetting(cache = cache, stored = { oceanTealContent }, sessionPaths = sessionPaths)

        setting.preload()
        runCurrent()

        assertThat(setting.theme.value).isEqualTo(oceanTeal)
        assertThat(photoFiles(sessionPaths).map { it.name }).containsExactly("kept.jpg")
        assertThat(cache.defaultPhoto).isEqualTo(record)
    }

    @Test
    fun `a photo whose record cannot be saved is not kept, and the previous photo stays`() = runTest {
        val cache = InMemoryChatBackgroundCache()
        val sessionPaths = aSessionPaths()
        val setting = createSetting(cache = cache, stored = { oceanTealContent }, sessionPaths = sessionPaths)
        setting.preload()
        runCurrent()
        setting.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500)
        val kept = photoFiles(sessionPaths).single()
        val record = cache.defaultPhoto

        cache.defaultPhotoWriteError = IOException("disk full")
        val result = setting.setLocalPhoto(aPhotoUpload, dim = 80, alignX = 0, alignY = 0)

        assertThat(result.isFailure).isTrue()
        assertThat(photoFiles(sessionPaths)).containsExactly(kept)
        assertThat(cache.defaultPhoto).isEqualTo(record)
        assertThat(setting.theme.value).isEqualTo(ChatTheme(aLocalPhoto(kept), ChatBubbleColor.Teal))
    }

    @Test
    fun `the chosen wallpaper shows while it is written, and the local photo is deleted once the write succeeds`() = runTest {
        val cache = InMemoryChatBackgroundCache()
        val writes = mutableListOf<Pair<String, String>>()
        val sessionPaths = aSessionPaths()
        val setting = createSetting(cache = cache, stored = { oceanTealContent }, writes = writes, sessionPaths = sessionPaths)
        setting.preload()
        runCurrent()
        setting.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500)

        launch { setting.set(ChatThemeEdit.Wallpaper(ChatBackground.Preset(ChatBackgroundPreset.Ocean))) }
        runCurrent()
        assertThat(writes).isEmpty()
        assertThat(setting.theme.value).isEqualTo(oceanTeal)
        assertThat(setting.currentContent()).isEqualTo(ChatThemeDefaultContent(oceanTealContent, showsLocalPhoto = false))
        assertThat(photoFiles(sessionPaths)).hasSize(1)
        assertThat(cache.defaultPhoto).isNotNull()

        settle()
        assertThat(writes).containsExactly("global.gua.chat_theme" to oceanTealContent)
        assertThat(setting.theme.value).isEqualTo(oceanTeal)
        assertThat(photoFiles(sessionPaths)).isEmpty()
        assertThat(cache.defaultPhoto).isNull()
    }

    @Test
    fun `a failed write keeps the local photo`() = runTest {
        val cache = InMemoryChatBackgroundCache()
        val sessionPaths = aSessionPaths()
        val setting = createSetting(
            cache = cache,
            stored = { oceanTealContent },
            writeResult = { Result.failure(Exception("offline")) },
            sessionPaths = sessionPaths,
        )
        setting.preload()
        runCurrent()
        setting.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500)
        val file = photoFiles(sessionPaths).single()

        val result = setting.set(ChatThemeEdit.Wallpaper(ChatBackground.Preset(ChatBackgroundPreset.Dawn)))

        assertThat(result.isFailure).isTrue()
        assertThat(photoFiles(sessionPaths)).containsExactly(file)
        assertThat(cache.defaultPhoto?.fileName).isEqualTo(file.name)
        assertThat(setting.theme.value).isEqualTo(ChatTheme(aLocalPhoto(file), ChatBubbleColor.Teal))
        assertThat(setting.currentContent().showsLocalPhoto).isTrue()
    }

    @Test
    fun `a preset chosen for the default deletes the local photo and is written`() = runTest {
        val cache = InMemoryChatBackgroundCache()
        val writes = mutableListOf<Pair<String, String>>()
        val sessionPaths = aSessionPaths()
        val setting = createSetting(cache = cache, stored = { oceanTealContent }, writes = writes, sessionPaths = sessionPaths)
        setting.preload()
        runCurrent()
        setting.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500)

        assertThat(setting.set(ChatThemeEdit.Wallpaper(ChatBackground.Preset(ChatBackgroundPreset.Dawn))).isSuccess).isTrue()

        assertThat(writes).containsExactly("global.gua.chat_theme" to """{"bubble":"teal","kind":"preset","preset":"dawn","v":1}""")
        assertThat(setting.theme.value).isEqualTo(ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Dawn), ChatBubbleColor.Teal))
        assertThat(photoFiles(sessionPaths)).isEmpty()
        assertThat(cache.defaultPhoto).isNull()
    }

    @Test
    fun `the setting of an earlier session graph does not forget a photo kept since`() = runTest {
        val roomListService = FakeRoomListService()
        val cache = InMemoryChatBackgroundCache()
        val writes = mutableListOf<Pair<String, String>>()
        val sessionPaths = aSessionPaths()
        val settings = List(2) {
            createSetting(
                cache = cache,
                roomListService = roomListService,
                stored = { writes.lastOrNull()?.second ?: oceanTealContent },
                writes = writes,
                sessionPaths = sessionPaths,
            )
        }
        val (earlier, current) = settings
        earlier.preload()
        runCurrent()
        earlier.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500)
        roomListService.emitSyncUpdate()
        settle()
        current.preload()
        runCurrent()

        current.set(ChatThemeEdit.Wallpaper(ChatBackground.Preset(ChatBackgroundPreset.Dawn)))
        current.setLocalPhoto(aPhotoUpload, dim = 80, alignX = 0, alignY = 0)
        val kept = photoFiles(sessionPaths).single()
        advanceTimeBy(CHAT_THEME_REFRESH_INTERVAL)
        roomListService.emitSyncUpdate()
        settle()

        assertThat(cache.defaultPhoto?.fileName).isEqualTo(kept.name)
        assertThat(photoFiles(sessionPaths)).containsExactly(kept)
        val shown = ChatTheme(aLocalPhoto(kept, dim = 80, alignX = 0, alignY = 0), ChatBubbleColor.Teal)
        assertThat(current.theme.value).isEqualTo(shown)
    }

    @Test
    fun `the setting of a new session graph leaves the file of a photo that is just being kept`() = runTest {
        val isRecordSaved = CompletableDeferred<Unit>()
        val cache = InMemoryChatBackgroundCache(beforeDefaultPhotoWrite = { isRecordSaved.await() })
        val sessionPaths = aSessionPaths()
        val (earlier, current) = List(2) { createSetting(cache = cache, stored = { oceanTealContent }, sessionPaths = sessionPaths) }
        earlier.preload()
        runCurrent()

        launch { earlier.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500) }
        settle()
        val kept = photoFiles(sessionPaths).single()
        current.preload()
        settle()
        isRecordSaved.complete(Unit)
        settle()

        assertThat(cache.defaultPhoto?.fileName).isEqualTo(kept.name)
        assertThat(photoFiles(sessionPaths)).containsExactly(kept)
        assertThat(current.theme.value).isEqualTo(ChatTheme(aLocalPhoto(kept), ChatBubbleColor.Teal))
    }

    @Test
    fun `a default photo on the server still shows and is left alone`() = runTest {
        val roomListService = FakeRoomListService()
        val writes = mutableListOf<Pair<String, String>>()
        val uploaded = ChatTheme(aPhoto(url = "mxc://gua.global/photo"), ChatBubbleColor.Blue)
        val setting = createSetting(roomListService = roomListService, stored = { ChatBackgroundCodec.encode(uploaded) }, writes = writes)
        setting.preload()
        runCurrent()
        roomListService.emitSyncUpdate()
        settle()

        assertThat(setting.theme.value).isEqualTo(uploaded)
        assertThat(writes).isEmpty()

        setting.set(ChatThemeEdit.Bubbles(ChatBubbleColor.Pink, null))

        assertThat(writes.single().second).isEqualTo(ChatBackgroundCodec.encode(uploaded.copy(bubble = ChatBubbleColor.Pink)))
    }

    @Test
    fun `signing out deletes the local photo, and none is kept after it`() = runTest {
        val sessionPaths = aSessionPaths()
        val setting = createSetting(stored = { oceanTealContent }, sessionPaths = sessionPaths)
        setting.preload()
        runCurrent()
        setting.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500)
        assertThat(photoFiles(sessionPaths)).hasSize(1)

        sessionPaths.deleteRecursively()

        assertThat(photoFiles(sessionPaths)).isEmpty()
        assertThat(setting.setLocalPhoto(aPhotoUpload, dim = 35, alignX = 500, alignY = 500).isFailure).isTrue()
        assertThat(sessionPaths.fileDirectory.exists()).isFalse()
    }

    private val aPhotoUpload = ChatBackgroundPhotoUpload(data = ByteArray(100) { it.toByte() }, width = 800, height = 600, blurhash = "LEHV6nWB2yk8")

    private fun aPhoto(url: String) = ChatBackground.Photo(
        url = url,
        mimetype = "image/jpeg",
        width = 800,
        height = 600,
        size = 1_000,
        blurhash = null,
    )

    private fun aLocalPhoto(file: File, dim: Int = 35, alignX: Int = 500, alignY: Int = 500) = ChatBackground.Photo(
        url = "file://${file.absolutePath}",
        mimetype = "image/jpeg",
        width = aPhotoUpload.width,
        height = aPhotoUpload.height,
        size = aPhotoUpload.data.size.toLong(),
        blurhash = aPhotoUpload.blurhash,
        dim = dim,
        alignX = alignX,
        alignY = alignY,
    )

    private fun aKeptPhoto(sessionPaths: SessionPaths): LocalDefaultPhoto {
        val directory = File(sessionPaths.fileDirectory, "chat-theme-default-photo").apply { mkdirs() }
        File(directory, "kept.jpg").writeBytes(aPhotoUpload.data)
        return LocalDefaultPhoto(
            fileName = "kept.jpg",
            width = aPhotoUpload.width,
            height = aPhotoUpload.height,
            size = aPhotoUpload.data.size.toLong(),
            blurhash = aPhotoUpload.blurhash,
            dim = 35,
            alignX = 500,
            alignY = 500,
            basis = """{"kind":"preset","preset":"ocean","v":1}""",
        )
    }

    private fun aSessionPaths() = SessionPaths(fileDirectory = temporaryFolder.newFolder("files"), cacheDirectory = temporaryFolder.newFolder("cache"))

    private fun photoFiles(sessionPaths: SessionPaths) = File(sessionPaths.fileDirectory, "chat-theme-default-photo").listFiles().orEmpty().toList()

    private fun TestScope.settle() {
        advanceTimeBy(10)
        runCurrent()
    }

    private fun TestScope.createSetting(
        cache: InMemoryChatBackgroundCache = InMemoryChatBackgroundCache(),
        roomListService: FakeRoomListService = FakeRoomListService(),
        stored: () -> String? = { null },
        readResult: () -> Result<String?> = { Result.success(stored()) },
        writes: MutableList<Pair<String, String>> = mutableListOf(),
        writeResult: () -> Result<Unit> = { Result.success(Unit) },
        sessionPaths: SessionPaths = SessionPaths(File(temporaryFolder.root, "files"), File(temporaryFolder.root, "cache")),
    ) = DefaultChatThemeSetting(
        matrixClient = FakeMatrixClient(
            sessionPaths = sessionPaths,
            roomListService = roomListService,
            getAccountDataLambda = { type ->
                assertThat(type).isEqualTo("global.gua.chat_theme")
                readResult()
            },
            setAccountDataLambda = { type, content ->
                writes += type to content
                writeResult()
            },
        ),
        cache = cache,
        dispatchers = testCoroutineDispatchers(),
        sessionCoroutineScope = backgroundScope,
    )
}
