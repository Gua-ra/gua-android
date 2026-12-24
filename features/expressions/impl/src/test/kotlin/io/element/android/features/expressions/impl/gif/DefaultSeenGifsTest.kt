/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.gif.GifProvider
import io.element.android.features.expressions.api.parseJsonObject
import io.element.android.features.expressions.impl.gif.ChatGifsFixture.Companion.FAMILY
import io.element.android.features.expressions.impl.gif.ChatGifsFixture.Companion.OPEN_GROUP
import io.element.android.features.expressions.impl.gif.ChatGifsFixture.Companion.aGifMessage
import io.element.android.features.expressions.impl.gif.ChatGifsFixture.Companion.eventId
import io.element.android.features.expressions.test.FakeGifProvider
import io.element.android.libraries.matrix.api.media.MediaPreviewValue
import io.element.android.libraries.matrix.api.roomlist.RoomList
import io.element.android.libraries.matrix.api.timeline.item.event.TextMessageType
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DefaultSeenGifsTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `GIFs come back newest first, with the chat they are from, and one seen again moves to the front`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a")
        fixture.see(OPEN_GROUP, "c", "b")
        fixture.see(FAMILY, "a")

        val gifs = fixture.firstPage().gifs

        assertThat(gifs.map { it.entry.eventId }).containsExactly(eventId("a"), eventId("c"), eventId("b")).inOrder()
        assertThat(gifs.map { it.roomName }).containsExactly("Family", "Open group", "Open group").inOrder()
        assertThat(gifs.first().source.safeUrl).isEqualTo("mxc://gua.global/a")
    }

    @Test
    fun `an entry holds where and when the GIF was seen and its shape, and nothing else`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a")
        fixture.firstPage()

        val stored = fixture.preferences.store.data.first().asMap()

        assertThat(stored.keys).containsExactly(stringPreferencesKey("chat_gifs"))
        val content = parseJsonObject(stored.values.single() as String)
        assertThat(content.keys).containsExactly("entries", "hidden_rooms")
        val entry = (content["entries"] as JsonArray).single() as JsonObject
        assertThat(entry.keys).containsExactly("room_id", "event_id", "last_seen", "w", "h")
    }

    @Test
    fun `a message that is deleted, unreadable or no longer a GIF is removed`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a", "gone", "text", "still", "gif")
        fixture.messages[eventId("gone")] = Result.success(null)
        fixture.messages[eventId("text")] = Result.success(TextMessageType("edited", null))
        fixture.messages[eventId("still")] = Result.success(aGifMessage("still", isAnimated = false))
        fixture.messages[eventId("gif")] = Result.success(aGifMessage("gif", mimetype = "image/gif", isAnimated = null))

        assertThat(fixture.shownNames()).containsExactly("a", "gif").inOrder()
        assertThat(fixture.rememberedNames()).containsExactly("a", "gif").inOrder()
    }

    @Test
    fun `GIFs of a chat the user left are removed without reading them`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a")
        fixture.see(OPEN_GROUP, "b")
        fixture.joinedRooms -= OPEN_GROUP

        assertThat(fixture.shownNames()).containsExactly("a")
        assertThat(fixture.rememberedNames()).containsExactly("a")
        assertThat(fixture.readMessages).containsExactly(eventId("a"))
    }

    @Test
    fun `a chat that is missing while the chats still load does not count as left`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a")
        fixture.joinedRooms.clear()
        fixture.roomListState.value = RoomList.LoadingState.NotLoaded

        val page = fixture.firstPage()

        assertThat(page.gifs).isEmpty()
        assertThat(page.isUnavailable).isTrue()
        assertThat(fixture.rememberedNames()).containsExactly("a")
    }

    @Test
    fun `a message that cannot be fetched now is left out and kept`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a", "b")
        fixture.messages[eventId("a")] = Result.failure(Exception("offline"))
        assertThat(fixture.shownNames()).containsExactly("b")
        assertThat(fixture.firstPage().isUnavailable).isFalse()

        fixture.messages[eventId("b")] = Result.failure(Exception("offline"))
        assertThat(fixture.firstPage().isUnavailable).isTrue()
        assertThat(fixture.rememberedNames()).containsExactly("a", "b").inOrder()

        fixture.messages[eventId("a")] = Result.success(aGifMessage("a"))
        assertThat(fixture.shownNames()).containsExactly("a")
    }

    @Test
    fun `GIFs are not shown while the media previews setting hides them, and come back with it`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a")
        fixture.see(OPEN_GROUP, "b")

        fixture.hideMedia(MediaPreviewValue.Private)
        assertThat(fixture.shownNames()).containsExactly("a")
        fixture.hideMedia(MediaPreviewValue.Off)
        assertThat(fixture.firstPage()).isEqualTo(ChatGifsPage(gifs = emptyList(), rest = emptyList(), isUnavailable = false))
        assertThat(fixture.readMessages).containsExactly(eventId("a"))

        fixture.hideMedia(MediaPreviewValue.On)
        assertThat(fixture.shownNames()).containsExactly("b", "a").inOrder()
    }

    @Test
    fun `GIFs are not shown while the user ignores their sender, and come back after that`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a")

        fixture.ignoredUsers.value = persistentListOf(ChatGifsFixture.SENDER)
        assertThat(fixture.firstPage()).isEqualTo(ChatGifsPage(gifs = emptyList(), rest = emptyList(), isUnavailable = false))

        fixture.ignoredUsers.value = persistentListOf()
        assertThat(fixture.shownNames()).containsExactly("a")
    }

    @Test
    fun `hiding a chat removes its GIFs and remembers no more of them, until it is shown again`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a")
        fixture.see(OPEN_GROUP, "b")

        fixture.seenGifs.hideRoom(FAMILY).getOrThrow()
        fixture.see(FAMILY, "a", "c")
        assertThat(fixture.rememberedNames()).containsExactly("b")
        assertThat(fixture.seenGifs.content.first().hiddenRooms).containsExactly(FAMILY)

        fixture.seenGifs.showHiddenRooms().getOrThrow()
        assertThat(fixture.rememberedNames()).containsExactly("b")
        fixture.see(FAMILY, "c")
        assertThat(fixture.shownNames()).containsExactly("c", "b").inOrder()
    }

    @Test
    fun `clearing removes every GIF and keeps the hidden chats hidden`() = runTest {
        val fixture = aFixture()
        fixture.see(OPEN_GROUP, "b")
        fixture.seenGifs.hideRoom(FAMILY).getOrThrow()

        fixture.seenGifs.clear().getOrThrow()
        fixture.see(FAMILY, "a")

        assertThat(fixture.seenGifs.content.first()).isEqualTo(RememberedGifs(entries = emptyList(), hiddenRooms = setOf(FAMILY)))
    }

    @Test
    fun `clearing holds for the GIFs that stay on screen, until they come back`() = runTest {
        with(aFixture()) {
            val chat = seenGifs.openChat(FAMILY)
            chat.show("a", "b")
            seenGifs.clear().getOrThrow()

            chat.show("a", "b")
            assertThat(rememberedNames()).isEmpty()
            chat.show("c", "a", "b")
            assertThat(rememberedNames()).containsExactly("c")

            chat.show("c")
            chat.show("c", "a")
            assertThat(rememberedNames()).containsExactly("a", "c").inOrder()
        }
    }

    @Test
    fun `clearing holds in a chat while a thread or another chat is on top of it, and not when it is opened again`() = runTest {
        with(aFixture()) {
            val chat = seenGifs.openChat(FAMILY)
            chat.show("a")
            seenGifs.clear().getOrThrow()

            see(FAMILY, "thread")
            see(OPEN_GROUP, "b")
            chat.show("a")
            assertThat(rememberedNames()).containsExactly("b", "thread").inOrder()

            see(FAMILY, "a")
            assertThat(rememberedNames()).containsExactly("a", "b", "thread").inOrder()
        }
    }

    @Test
    fun `a GIF that stays on screen does not move in front of one seen later`() = runTest {
        with(aFixture()) {
            val chat = seenGifs.openChat(FAMILY)
            chat.show("a")
            chat.show("b", "a")
            val entries = seenGifs.content.first().entries

            chat.show("a")

            assertThat(seenGifs.content.first().entries).isEqualTo(entries)
            assertThat(rememberedNames()).containsExactly("b", "a").inOrder()
        }
    }

    @Test
    fun `a GIF that is on screen while its chat is shown again is remembered`() = runTest {
        with(aFixture()) {
            val chat = seenGifs.openChat(FAMILY)
            chat.show("a")
            seenGifs.hideRoom(FAMILY).getOrThrow()
            chat.show("a")
            assertThat(rememberedNames()).isEmpty()

            seenGifs.showHiddenRooms().getOrThrow()
            chat.show("a")

            assertThat(rememberedNames()).containsExactly("a")
        }
    }

    @Test
    fun `a GIF that is on screen before there is a GIF tab is remembered once there is one`() = runTest {
        with(aFixture(providers = emptyList())) {
            val chat = seenGifs.openChat(FAMILY)
            chat.show("a")
            assertThat(rememberedNames()).isEmpty()

            gifProviders.value = listOf(FakeGifProvider())
            chat.show("a")

            assertThat(rememberedNames()).containsExactly("a")
        }
    }

    @Test
    fun `a chat hidden while its messages are read is not shown`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a")
        val entries = fixture.seenGifs.content.first().entries

        fixture.seenGifs.hideRoom(FAMILY).getOrThrow()

        assertThat(fixture.seenGifs.page(entries, shown = emptyList()).gifs).isEmpty()
    }

    @Test
    fun `only the newest three hundred are kept`() = runTest {
        val fixture = aFixture()
        repeat(ChatGifsStore.MAX_ENTRIES + 2) { fixture.see(FAMILY, "g$it") }

        val names = fixture.rememberedNames()

        assertThat(names).hasSize(ChatGifsStore.MAX_ENTRIES)
        assertThat(names.first()).isEqualTo("g301")
        assertThat(names.last()).isEqualTo("g2")
    }

    @Test
    fun `the messages are read in pages`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, *Array(DefaultSeenGifs.PAGE_SIZE + 2) { "g$it" })

        val first = fixture.firstPage()
        assertThat(first.gifs).hasSize(DefaultSeenGifs.PAGE_SIZE)
        assertThat(fixture.readMessages).hasSize(DefaultSeenGifs.PAGE_SIZE)

        val second = fixture.seenGifs.page(first.rest, shown = first.gifs)
        assertThat(second.gifs.map { it.entry.eventId }).containsExactly(eventId("g30"), eventId("g31")).inOrder()
        assertThat(second.rest).isEmpty()
    }

    @Test
    fun `the same picture is shown once, whether it was forwarded or uploaded again`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "first", "forwarded", "again", "other", "unknown")
        fixture.messages[eventId("first")] = Result.success(aGifMessage("first", size = 5000))
        fixture.messages[eventId("forwarded")] = Result.success(aGifMessage("forwarded", url = "mxc://gua.global/first", size = null))
        fixture.messages[eventId("again")] = Result.success(aGifMessage("again", size = 5000))
        fixture.messages[eventId("other")] = Result.success(aGifMessage("other", size = 5001))
        fixture.messages[eventId("unknown")] = Result.success(aGifMessage("unknown", size = null))

        val gifs = fixture.firstPage().gifs

        assertThat(gifs.map { it.entry.eventId }).containsExactly(eventId("first"), eventId("other"), eventId("unknown")).inOrder()
        assertThat(fixture.rememberedNames()).hasSize(5)
        assertThat(fixture.seenGifs.page(fixture.seenGifs.content.first().entries, shown = gifs).gifs).isEmpty()
    }

    @Test
    fun `nothing is remembered without a GIF tab`() = runTest {
        for (fixture in listOf(aFixture(isGifSearchEnabled = false), aFixture(providers = emptyList()))) {
            fixture.see(FAMILY, "a")

            assertThat(fixture.seenGifs.content.first()).isEqualTo(RememberedGifs())
        }
    }

    @Test
    fun `scrolling past many GIFs asks which providers there are at most once a minute`() = runTest {
        val fixture = aFixture()
        repeat(10) { fixture.see(FAMILY, "g$it") }
        assertThat(fixture.providerRequests).isEqualTo(1)

        fixture.clock.epochMillisResult += 60_000
        fixture.see(FAMILY, "later")
        assertThat(fixture.providerRequests).isEqualTo(2)
    }

    @Test
    fun `signing out leaves nothing, as everything is in the folder of the session`() = runTest {
        val directory = temporaryFolder.newFolder()
        val session = CoroutineScope(coroutineContext + SupervisorJob())
        val fixture = ChatGifsFixture(directory, session)
        fixture.see(FAMILY, "a")
        fixture.seenGifs.hideRoom(OPEN_GROUP).getOrThrow()
        assertThat(directory.walk().filter { it.isFile }.toList()).hasSize(1)

        session.coroutineContext.job.cancelAndJoin()
        directory.deleteRecursively()

        assertThat(ChatGifsFixture(directory, backgroundScope).seenGifs.content.first()).isEqualTo(RememberedGifs())
    }

    private fun TestScope.aFixture(
        isGifSearchEnabled: Boolean = true,
        providers: List<GifProvider> = listOf(FakeGifProvider()),
    ) = ChatGifsFixture(
        sessionDirectory = temporaryFolder.newFolder(),
        sessionScope = backgroundScope,
        isGifSearchEnabled = isGifSearchEnabled,
        providers = providers,
    )
}
