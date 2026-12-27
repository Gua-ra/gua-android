/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.SnackbarDuration
import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.gif.GifCategory
import io.element.android.features.expressions.api.gif.GifFavourite
import io.element.android.features.expressions.api.gif.GifFile
import io.element.android.features.expressions.api.gif.GifItem
import io.element.android.features.expressions.api.gif.GifLibrary
import io.element.android.features.expressions.api.gif.GifPage
import io.element.android.features.expressions.api.gif.GifProvider
import io.element.android.features.expressions.api.gif.GifRendition
import io.element.android.features.expressions.api.gif.GifSize
import io.element.android.features.expressions.api.panel.ExpressionComposer
import io.element.android.features.expressions.api.panel.ExpressionPanelEvent
import io.element.android.features.expressions.api.panel.ExpressionPanelState
import io.element.android.features.expressions.api.panel.KeyboardContent
import io.element.android.features.expressions.api.sticker.OwnSticker
import io.element.android.features.expressions.api.sticker.PackSticker
import io.element.android.features.expressions.api.sticker.StickerFile
import io.element.android.features.expressions.api.sticker.StickerImage
import io.element.android.features.expressions.api.sticker.StickerLibrary
import io.element.android.features.expressions.api.sticker.StickerPack
import io.element.android.features.expressions.api.sticker.StickerRelation
import io.element.android.features.expressions.impl.R
import io.element.android.features.expressions.impl.editor.EditorFrame
import io.element.android.features.expressions.impl.gif.ChatGifsFixture
import io.element.android.features.expressions.impl.keyboard.FakeImageFiles
import io.element.android.features.expressions.impl.keyboard.KeyboardStickers
import io.element.android.features.expressions.impl.sticker.StickerImageEncoder
import io.element.android.features.expressions.test.FakeGifLibrarySetting
import io.element.android.features.expressions.test.FakeGifProvider
import io.element.android.features.expressions.test.FakeGifProviders
import io.element.android.features.expressions.test.FakeGifSender
import io.element.android.features.expressions.test.FakeRecentGifsStore
import io.element.android.features.expressions.test.FakeRecentStickersStore
import io.element.android.features.expressions.test.FakeStickerLibrarySetting
import io.element.android.features.expressions.test.FakeStickerPackReader
import io.element.android.features.expressions.test.FakeStickerSender
import io.element.android.features.expressions.test.aGifProviderDescription
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarDispatcher
import io.element.android.libraries.emoji.test.fakeEmojiPickerPresenterFactory
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.room.FakeJoinedRoom
import io.element.android.libraries.mediapickers.test.FakePickerProvider
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import io.element.android.tests.testutils.consumeItemsUntilTimeout
import io.element.android.tests.testutils.test
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DefaultExpressionPanelPresenterTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val cat = StickerImage(url = "mxc://gua.global/cat", body = "Cat", info = null)
    private val dog = StickerImage(url = "mxc://gua.global/dog", body = "Dog", info = null)
    private val wave = StickerImage(url = "mxc://gua.global/wave", body = "Waving café", info = null)
    private val pack = StickerPack(
        eventType = "m.room.image_pack",
        stateKey = "cats",
        displayName = "Cats",
        avatarUrl = null,
        stickers = listOf(PackSticker("wave", wave)),
    )

    @Test
    fun `with the flag off the panel never opens and keyboard content keeps its old path`() = runTest {
        var fallbacks = 0
        createPresenter(isEnabled = false).test {
            val state = awaitItem()
            state.eventSink(ExpressionPanelEvent.Open)
            state.eventSink(ExpressionPanelEvent.ReceiveKeyboardContent(aKeyboardContent("image/gif")) { fallbacks++ })
            val last = consumeItemsUntilTimeout().lastOrNull() ?: state
            assertThat(last.isEnabled).isFalse()
            assertThat(last.isOpen).isFalse()
            assertThat(fallbacks).isEqualTo(1)
        }
    }

    @Test
    fun `the first open shows Stickers, and the tab chosen is remembered`() = runTest {
        val store = InMemoryExpressionPanelStore()
        createPresenter(panelStore = store).test {
            val state = awaitEnabled()
            state.eventSink(ExpressionPanelEvent.Open)
            val open = consumeItemsUntilPredicate { it.isOpen }.last().asDefault()
            assertThat(open.tab).isEqualTo(ExpressionTab.Stickers)
            assertThat(open.isShowingOverlay).isFalse()

            open.panelSink(PanelEvent.SelectTab(ExpressionTab.Emoji))
            assertThat(consumeItemsUntilPredicate { it.asDefault().tab == ExpressionTab.Emoji }.last().asDefault().tab).isEqualTo(ExpressionTab.Emoji)
            assertThat(store.tab).isEqualTo(ExpressionTab.Emoji)
        }
    }

    @Test
    fun `the last tab is restored`() = runTest {
        createPresenter(panelStore = InMemoryExpressionPanelStore(tab = ExpressionTab.Emoji)).test {
            assertThat(awaitEnabled().tab).isEqualTo(ExpressionTab.Emoji)
        }
    }

    @Test
    fun `sections come in order, and search matches bodies and shortcodes across every source`() = runTest {
        createPresenter(
            recents = listOf(cat),
            library = StickerLibrary(favourites = emptyList(), stickers = listOf(OwnSticker("sdog", dog, 1))),
            packs = listOf(pack),
        ).test {
            awaitEnabled().eventSink(ExpressionPanelEvent.Open)
            val open = consumeItemsUntilPredicate { state -> state.asDefault().stickerSections.size == 3 }.last().asDefault()
            assertThat(open.stickerSections.map { it.kind }).containsExactly(
                StickerSectionKind.Recent,
                StickerSectionKind.Mine,
                StickerSectionKind.Pack("m.room.image_pack", "cats", "Cats", null),
            ).inOrder()

            open.stickerSearch.setTextAndPlaceCursorAtEnd("CAFE")
            val searched = consumeItemsUntilPredicate { it.asDefault().stickerQuery == "CAFE" }.last().asDefault()
            assertThat(searched.stickerSections.map { it.kind to it.tiles.size }).containsExactly(
                StickerSectionKind.Recent to 0,
                StickerSectionKind.Pack("m.room.image_pack", "cats", "Cats", null) to 1,
            ).inOrder()

            searched.stickerSearch.setTextAndPlaceCursorAtEnd("sdog")
            val byShortcode = consumeItemsUntilPredicate { it.asDefault().stickerQuery == "sdog" }.last().asDefault()
            assertThat(byShortcode.stickerSections.map { it.kind }).contains(StickerSectionKind.Mine)
        }
    }

    @Test
    fun `a sticker is sent with the reply, then goes to recents and ends the reply`() = runTest {
        val composer = RecordingComposer(inReplyToEventId = AN_EVENT_ID)
        val recents = FakeRecentStickersStore()
        val relations = mutableListOf<StickerRelation>()
        createPresenter(
            composer = composer,
            recentStickersStore = recents,
            stickerSender = FakeStickerSender(sendResult = { _, relation ->
                relations += relation
                Result.success(AN_EVENT_ID)
            }),
        ).test {
            awaitEnabled().panelSink(PanelEvent.SendSticker(cat))
            consumeItemsUntilPredicate { cat.url in it.asDefault().sendingStickerUrls }
            consumeItemsUntilPredicate { it.asDefault().sendingStickerUrls.isEmpty() }
            assertThat(relations).containsExactly(StickerRelation.Reply(AN_EVENT_ID))
            assertThat(recents.recents.value).containsExactly(cat)
            assertThat(composer.sentCount).isEqualTo(1)
        }
    }

    @Test
    fun `a sticker that fails to send offers a retry`() = runTest {
        val composer = RecordingComposer()
        val snackbarDispatcher = SnackbarDispatcher()
        val sends = mutableListOf<StickerImage>()
        createPresenter(
            composer = composer,
            snackbarDispatcher = snackbarDispatcher,
            stickerSender = FakeStickerSender(sendResult = { image, _ ->
                sends += image
                Result.failure(Exception("offline"))
            }),
        ).test {
            awaitEnabled().panelSink(PanelEvent.SendSticker(cat))
            consumeItemsUntilPredicate { cat.url in it.asDefault().sendingStickerUrls }
            consumeItemsUntilPredicate { it.asDefault().sendingStickerUrls.isEmpty() }
            val message = snackbarDispatcher.snackbarMessage.first()!!
            assertThat(message.messageResId).isEqualTo(R.string.gua_sticker_send_failed)
            assertThat(message.actionResId).isEqualTo(CommonStrings.action_retry)
            assertThat(message.duration).isEqualTo(SnackbarDuration.Long)
            assertThat(composer.sentCount).isEqualTo(0)

            message.action()
            consumeItemsUntilPredicate { cat.url in it.asDefault().sendingStickerUrls }
            consumeItemsUntilPredicate { it.asDefault().sendingStickerUrls.isEmpty() }
            assertThat(sends).containsExactly(cat, cat)
        }
    }

    @Test
    fun `opening the panel looks for providers, which show the GIF tab as soon as they are there`() = runTest {
        val providers = MutableStateFlow(emptyList<GifProvider>())
        createPresenter(gifProviders = FakeGifProviders(providers, preloadResult = { providers.value = listOf(aRecordingProvider("gua")) })).test {
            val state = awaitEnabled()
            assertThat(state.showsGifs).isFalse()

            state.eventSink(ExpressionPanelEvent.Open)
            assertThat(consumeItemsUntilPredicate { it.asDefault().showsGifs }.last().isOpen).isTrue()
        }
    }

    @Test
    fun `without a provider there is no GIF tab, and nothing of it answers`() = runTest {
        val sentGifs = mutableListOf<String>()
        createPresenter(
            gifProviders = gifProvidersOf(),
            panelStore = InMemoryExpressionPanelStore(tab = ExpressionTab.Gif),
            gifSender = FakeGifSender(sendResult = { item, _, _, _ ->
                sentGifs += item.id
                Result.success(Unit)
            }),
        ).test {
            val state = awaitEnabled()
            state.eventSink(ExpressionPanelEvent.Open)
            val open = consumeItemsUntilPredicate { it.isOpen }.last().asDefault()
            assertThat(open.showsGifs).isFalse()
            assertThat(open.tab).isEqualTo(ExpressionTab.Stickers)

            open.panelSink(PanelEvent.SelectTab(ExpressionTab.Gif))
            open.panelSink(PanelEvent.BrowseGifs(GifBrowse.Recent))
            open.panelSink(PanelEvent.RetryGifs)
            open.panelSink(PanelEvent.OpenGif(aGif("g1")))
            open.panelSink(PanelEvent.SendGif(aGif("g1"), "hi"))
            val last = consumeItemsUntilTimeout().lastOrNull()?.asDefault() ?: open
            assertThat(last.tab).isEqualTo(ExpressionTab.Stickers)
            assertThat(last.overlay).isNull()
            assertThat(sentGifs).isEmpty()
        }
    }

    @Test
    fun `trending loads first, then pages while there is more`() = runTest {
        val pages = mutableListOf<Int>()
        val provider = FakeGifProvider(trendingResult = { page ->
            pages += page
            Result.success(GifPage(items = listOf(aGif("g$page")), page = page, hasNext = page < 2))
        })
        createPresenter(gifProviders = gifProvidersOf(provider)).test {
            openGifTab()
            val loaded = consumeItemsUntilPredicate { it.asDefault().gifContent is GifContent.Loaded }.last().asDefault()
            loaded.panelSink(PanelEvent.LoadMoreGifs)
            val more = consumeItemsUntilPredicate { (it.asDefault().gifContent as? GifContent.Loaded)?.items?.size == 2 }.last().asDefault()
            more.panelSink(PanelEvent.LoadMoreGifs)
            consumeItemsUntilTimeout()
            assertThat(pages).containsExactly(1, 2).inOrder()
            assertThat((more.gifContent as GifContent.Loaded).items.map { it.id }).containsExactly("g1", "g2").inOrder()
        }
    }

    @Test
    fun `a search waits for typing to stop and sends only the last query`() = runTest {
        val queries = mutableListOf<String>()
        val provider = FakeGifProvider(
            trendingResult = { Result.success(GifPage(emptyList(), 1, false)) },
            searchResult = { query, page ->
                queries += query
                Result.success(GifPage(listOf(aGif(query)), page, false))
            },
        )
        createPresenter(gifProviders = gifProvidersOf(provider)).test {
            val state = openGifTab()
            state.gifSearch.setTextAndPlaceCursorAtEnd("c")
            state.gifSearch.setTextAndPlaceCursorAtEnd("ca")
            state.gifSearch.setTextAndPlaceCursorAtEnd("cat")
            val loaded = consumeItemsUntilPredicate { (it.asDefault().gifContent as? GifContent.Loaded)?.items?.firstOrNull()?.id == "cat" }.last()
            assertThat(queries).containsExactly("cat")
            assertThat(loaded.asDefault().gifQuery).isEqualTo("cat")
        }
    }

    @Test
    fun `the search field keeps what is typed while the state catches up, and browsing empties it`() = runTest {
        createPresenter(gifProviders = gifProvidersOf(aRecordingProvider("gua"))).test {
            val state = openGifTab()
            val typed = "neymar"
            for (letters in 1..typed.length) {
                state.gifSearch.setTextAndPlaceCursorAtEnd(typed.take(letters))
                runCurrent()
                assertThat(state.gifSearch.text.toString()).isEqualTo(typed.take(letters))
            }
            val searched = awaitGif("gua-neymar")
            assertThat(searched.gifSearch).isSameInstanceAs(state.gifSearch)
            assertThat(searched.stickerQuery).isEmpty()

            searched.panelSink(PanelEvent.BrowseGifs(GifBrowse.Trending))
            assertThat(awaitGif("gua-trending").gifQuery).isEmpty()
        }
    }

    @Test
    fun `a GIF error can be tried again`() = runTest {
        var attempts = 0
        val provider = FakeGifProvider(trendingResult = {
            attempts++
            if (attempts == 1) Result.failure(Exception("offline")) else Result.success(GifPage(listOf(aGif("g")), 1, false))
        })
        createPresenter(gifProviders = gifProvidersOf(provider)).test {
            openGifTab()
            val failed = consumeItemsUntilPredicate { it.asDefault().gifContent == GifContent.Error }.last().asDefault()
            failed.panelSink(PanelEvent.RetryGifs)
            consumeItemsUntilPredicate { it.asDefault().gifContent is GifContent.Loaded }
            assertThat(attempts).isEqualTo(2)
        }
    }

    @Test
    fun `the first provider is the source until another is picked, which starts over and is remembered`() = runTest {
        val requests = mutableListOf<String>()
        val store = InMemoryExpressionPanelStore()
        createPresenter(gifProviders = gifProvidersOf(aRecordingProvider("gua", requests), aRecordingProvider("klipy", requests)), panelStore = store).test {
            val open = openGifTab()
            assertThat(open.gifProviders.map { it.id }).containsExactly("gua", "klipy").inOrder()
            assertThat(open.gifProvider?.id).isEqualTo("gua")
            open.gifSearch.setTextAndPlaceCursorAtEnd("cat")
            val searched = awaitGif("gua-cat")

            searched.panelSink(PanelEvent.SelectGifSource(searched.gifProviders.last()))
            val switched = awaitGif("klipy-trending")
            assertThat(switched.gifProvider?.id).isEqualTo("klipy")
            assertThat(switched.gifQuery).isEmpty()
            assertThat(store.gifSource).isEqualTo("klipy")
            assertThat(requests).containsExactly("gua trending", "gua search cat", "klipy trending").inOrder()
        }
    }

    @Test
    fun `the last source is restored, unless its provider is gone`() = runTest {
        for ((lastSource, shownSource) in listOf("klipy" to "klipy", "another" to "gua")) {
            createPresenter(
                gifProviders = gifProvidersOf(aRecordingProvider("gua"), aRecordingProvider("klipy")),
                panelStore = InMemoryExpressionPanelStore(gifSource = lastSource),
            ).test {
                assertThat(openGifTab().gifProvider?.id).isEqualTo(shownSource)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun `a provider that cannot be reached is an error, and no other provider is asked`() = runTest {
        val requests = mutableListOf<String>()
        val unreachable = FakeGifProvider(description = aGifProviderDescription(id = "gua"), trendingResult = { Result.failure(Exception("offline")) })
        createPresenter(gifProviders = gifProvidersOf(unreachable, aRecordingProvider("klipy", requests))).test {
            openGifTab()
            consumeItemsUntilPredicate { it.asDefault().gifContent == GifContent.Error }
            consumeItemsUntilTimeout()
            assertThat(requests).isEmpty()
        }
    }

    @Test
    fun `a category of the provider replaces trending, in pages`() = runTest {
        val category = GifCategory("love", "Love", GifFile("https://gifs.example.org/love.jpg", 120, 90, 4000))
        val provider = FakeGifProvider(
            trendingResult = { Result.success(GifPage(listOf(aGif("trending")), 1, false)) },
            categoriesResult = { Result.success(listOf(category)) },
            categoryResult = { id, page -> Result.success(GifPage(listOf(aGif("$id-$page")), page, hasNext = page < 2)) },
        )
        createPresenter(gifProviders = gifProvidersOf(provider)).test {
            openGifTab()
            val open = consumeItemsUntilPredicate { it.asDefault().gifCategories.isNotEmpty() }.last().asDefault()
            assertThat(open.gifCategories).containsExactly(category)

            open.panelSink(PanelEvent.BrowseGifs(GifBrowse.Category("love")))
            awaitGif("love-1").panelSink(PanelEvent.LoadMoreGifs)
            assertThat(awaitGif("love-2").gifBrowse).isEqualTo(GifBrowse.Category("love"))
        }
    }

    @Test
    fun `categories that cannot be loaded leave the GIFs usable, and are asked for again with them`() = runTest {
        var isOnline = false
        val category = GifCategory("love", "Love", GifFile("https://gifs.example.org/love.jpg", 120, 90, 4000))
        val provider = FakeGifProvider(
            trendingResult = { Result.success(GifPage(listOf(aGif("trending")), 1, false)) },
            categoriesResult = { if (isOnline) Result.success(listOf(category)) else Result.failure(Exception("offline")) },
        )
        createPresenter(gifProviders = gifProvidersOf(provider)).test {
            openGifTab()
            val loaded = awaitGif("trending")
            assertThat(loaded.gifCategories).isEmpty()

            isOnline = true
            loaded.panelSink(PanelEvent.RetryGifs)
            consumeItemsUntilPredicate { it.asDefault().gifCategories.isNotEmpty() }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `recent and favourite GIFs belong to their provider`() = runTest {
        val requests = mutableListOf<String>()
        val favourites = listOf(GifFavourite("f1", "gua"), GifFavourite("f2", "klipy"), GifFavourite("f3", "another"))
        createPresenter(
            gifProviders = gifProvidersOf(aRecordingProvider("gua", requests), aRecordingProvider("klipy", requests)),
            recentGifsStore = FakeRecentGifsStore(mapOf("gua" to listOf("r1"), "klipy" to listOf("r2"))),
            gifLibrarySetting = FakeGifLibrarySetting(library = MutableStateFlow(GifLibrary(favourites))),
        ).test {
            openGifTab().panelSink(PanelEvent.BrowseGifs(GifBrowse.Recent))
            awaitGif("r1").panelSink(PanelEvent.BrowseGifs(GifBrowse.Favourites))
            val ofGua = awaitGif("f1")
            ofGua.panelSink(PanelEvent.SelectGifSource(ofGua.gifProviders.last()))
            awaitGif("klipy-trending").panelSink(PanelEvent.BrowseGifs(GifBrowse.Recent))
            awaitGif("r2").panelSink(PanelEvent.BrowseGifs(GifBrowse.Favourites))
            awaitGif("f2")
            assertThat(requests.filter { "items" in it }).containsExactly("gua items r1", "gua items f1", "klipy items r2", "klipy items f2").inOrder()
        }
    }

    @Test
    fun `a GIF is sent with its caption and reply, then goes to recent GIFs`() = runTest {
        val composer = RecordingComposer(inReplyToEventId = AN_EVENT_ID)
        val recentGifs = FakeRecentGifsStore()
        val sends = mutableListOf<Triple<String, String?, EventId?>>()
        createPresenter(
            composer = composer,
            recentGifsStore = recentGifs,
            gifSender = FakeGifSender(sendResult = { item, caption, inReplyTo, _ ->
                sends += Triple(item.id, caption, inReplyTo)
                Result.success(Unit)
            }),
        ).test {
            val state = awaitEnabled()
            state.panelSink(PanelEvent.OpenGif(aGif("g1")))
            val preview = consumeItemsUntilPredicate { it.asDefault().overlay is ExpressionOverlay.GifPreview }.last()
            preview.panelSinkOf().invoke(PanelEvent.SendGif(aGif("g1"), "Morning"))
            val last = consumeItemsUntilPredicate { it.asDefault().overlay == null }.last().asDefault()
            assertThat(sends).containsExactly(Triple("g1", "Morning", AN_EVENT_ID))
            assertThat(recentGifs.recents("klipy").first()).containsExactly("g1")
            assertThat(composer.sentCount).isEqualTo(1)
            assertThat(last.overlay).isNull()
        }
    }

    @Test
    fun `the GIFs of the user's chats are shown without asking any provider for anything`() = runTest {
        val requests = mutableListOf<String>()
        val chatGifs = aChatGifsFixture()
        chatGifs.see(ChatGifsFixture.FAMILY, "a")
        createPresenter(gifProviders = gifProvidersOf(aRecordingProvider("gua", requests), aRecordingProvider("klipy", requests)), chatGifs = chatGifs).test {
            openGifTab()
            awaitGif("gua-trending").panelSink(PanelEvent.BrowseGifs(GifBrowse.FromChats))
            val shown = awaitChatGif()
            consumeItemsUntilTimeout()
            requests.clear()

            // The section belongs to no provider, so it stays open when the source changes.
            shown.panelSink(PanelEvent.SelectGifSource(aGifProviderDescription("klipy")))
            val switched = consumeItemsUntilPredicate { it.asDefault().gifProvider?.id == "klipy" }.last().asDefault()
            assertThat(switched.gifBrowse).isEqualTo(GifBrowse.FromChats)
            assertThat(switched.showsChatGifs).isTrue()
            assertThat(switched.chatGifs.content).isEqualTo(shown.chatGifs.content)
            consumeItemsUntilTimeout()
            assertThat(requests).isEmpty()

            switched.panelSink(PanelEvent.BrowseGifs(GifBrowse.Trending))
            awaitGif("klipy-trending")
            assertThat(requests).containsExactly("klipy trending")
        }
    }

    @Test
    fun `a search from the user's chats asks the provider, and clearing it shows the chats again`() = runTest {
        val requests = mutableListOf<String>()
        val chatGifs = aChatGifsFixture()
        chatGifs.see(ChatGifsFixture.FAMILY, "a")
        createPresenter(gifProviders = gifProvidersOf(aRecordingProvider("gua", requests)), chatGifs = chatGifs).test {
            openGifTab()
            awaitGif("gua-trending").panelSink(PanelEvent.BrowseGifs(GifBrowse.FromChats))
            awaitChatGif().gifSearch.setTextAndPlaceCursorAtEnd("cat")
            val searched = awaitGif("gua-cat")
            assertThat(searched.showsChatGifs).isFalse()

            searched.gifSearch.clearText()
            assertThat(awaitChatGif().showsChatGifs).isTrue()
            consumeItemsUntilTimeout()
            assertThat(requests).containsExactly("gua trending", "gua search cat").inOrder()
        }
    }

    @Test
    fun `a GIF from a chat is sent as a copy and does not become a recent GIF`() = runTest {
        val sends = mutableListOf<Triple<MediaSource, String?, EventId?>>()
        val results = ArrayDeque(listOf(Result.failure(Exception("offline")), Result.success(Unit)))
        val composer = RecordingComposer(inReplyToEventId = AN_EVENT_ID)
        val recentGifsStore = FakeRecentGifsStore()
        val snackbarDispatcher = SnackbarDispatcher()
        val chatGifs = aChatGifsFixture()
        chatGifs.see(ChatGifsFixture.FAMILY, "a")
        createPresenter(
            composer = composer,
            gifProviders = gifProvidersOf(aRecordingProvider("gua")),
            recentGifsStore = recentGifsStore,
            snackbarDispatcher = snackbarDispatcher,
            chatGifs = chatGifs,
            gifSender = FakeGifSender(sendCopyResult = { source, caption, inReplyToEventId, _ ->
                sends += Triple(source, caption, inReplyToEventId)
                results.removeFirst()
            }),
        ).test {
            openGifTab().panelSink(PanelEvent.BrowseGifs(GifBrowse.FromChats))
            val shown = awaitChatGif()
            val gif = (shown.chatGifs.content as ChatGifsContent.Loaded).items.single()
            shown.panelSink(PanelEvent.OpenChatGif(gif))
            val preview = consumeItemsUntilPredicate { it.asDefault().overlay is ExpressionOverlay.ChatGifPreview }.last().asDefault()

            preview.panelSink(PanelEvent.SendChatGif(gif, "hey"))
            // The preview would cover the message.
            assertThat(consumeItemsUntilPredicate { it.asDefault().overlay == null }.last().isShowingOverlay).isFalse()
            assertThat(composer.sentCount).isEqualTo(0)
            snackbarDispatcher.snackbarMessage.filterNotNull().first().action.invoke()
            runCurrent()
            consumeItemsUntilTimeout()

            val expected = Triple(MediaSource("mxc://gua.global/a"), "hey", AN_EVENT_ID)
            assertThat(sends).containsExactly(expected, expected)
            assertThat(composer.sentCount).isEqualTo(1)
            assertThat(recentGifsStore.recents("gua").first()).isEmpty()
        }
    }

    @Test
    fun `a GIF whose message was deleted since the section opened is not sent`() = runTest {
        val sends = mutableListOf<MediaSource>()
        val snackbarDispatcher = SnackbarDispatcher()
        val chatGifs = aChatGifsFixture()
        chatGifs.see(ChatGifsFixture.FAMILY, "a")
        createPresenter(
            gifProviders = gifProvidersOf(aRecordingProvider("gua")),
            snackbarDispatcher = snackbarDispatcher,
            chatGifs = chatGifs,
            gifSender = FakeGifSender(sendCopyResult = { source, _, _, _ ->
                sends += source
                Result.success(Unit)
            }),
        ).test {
            openGifTab().panelSink(PanelEvent.BrowseGifs(GifBrowse.FromChats))
            val shown = awaitChatGif()
            val gif = (shown.chatGifs.content as ChatGifsContent.Loaded).items.single()
            shown.panelSink(PanelEvent.OpenChatGif(gif))
            val preview = consumeItemsUntilPredicate { it.asDefault().overlay is ExpressionOverlay.ChatGifPreview }.last().asDefault()

            chatGifs.messages[ChatGifsFixture.eventId("a")] = Result.success(null)
            preview.panelSink(PanelEvent.SendChatGif(gif, ""))
            consumeItemsUntilPredicate { !it.asDefault().chatGifs.hasEntries }

            assertThat(snackbarDispatcher.snackbarMessage.filterNotNull().first().messageResId).isEqualTo(R.string.gua_gif_send_failed)
            assertThat(sends).isEmpty()
            assertThat(chatGifs.rememberedNames()).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a chat is hidden from the actions of its GIF, and clearing asks first`() = runTest {
        val chatGifs = aChatGifsFixture()
        chatGifs.see(ChatGifsFixture.OPEN_GROUP, "b")
        chatGifs.see(ChatGifsFixture.FAMILY, "a")
        createPresenter(gifProviders = gifProvidersOf(aRecordingProvider("gua")), chatGifs = chatGifs).test {
            openGifTab().panelSink(PanelEvent.BrowseGifs(GifBrowse.FromChats))
            val shown = awaitChatGif()
            val gif = (shown.chatGifs.content as ChatGifsContent.Loaded).items.first()
            shown.panelSink(PanelEvent.ShowChatGifActions(gif))
            val actions = consumeItemsUntilPredicate { it.asDefault().overlay == ExpressionOverlay.ChatGifActions(gif) }.last().asDefault()

            actions.panelSink(PanelEvent.HideGifsFromChat(ChatGifsFixture.FAMILY))
            val hidden = consumeItemsUntilPredicate { it.asDefault().chatGifs.hiddenChatCount == 1 }.last().asDefault()
            assertThat(hidden.overlay).isNull()
            assertThat(chatGifs.rememberedNames()).containsExactly("b")

            hidden.panelSink(PanelEvent.RequestClearChatGifs)
            val confirming = consumeItemsUntilPredicate { it.asDefault().overlay == ExpressionOverlay.ConfirmClearChatGifs }.last().asDefault()
            assertThat(chatGifs.rememberedNames()).containsExactly("b")
            confirming.panelSink(PanelEvent.ConfirmClearChatGifs)
            consumeItemsUntilPredicate { !it.asDefault().chatGifs.hasEntries }
            assertThat(chatGifs.rememberedNames()).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a GIF that fails to send closes the preview, which would cover the message, and the retry keeps the caption`() = runTest {
        val snackbarDispatcher = SnackbarDispatcher()
        val captions = mutableListOf<String?>()
        createPresenter(
            snackbarDispatcher = snackbarDispatcher,
            gifSender = FakeGifSender(sendResult = { _, caption, _, _ ->
                captions += caption
                if (captions.size == 1) Result.failure(Exception("offline")) else Result.success(Unit)
            }),
        ).test {
            awaitEnabled().panelSink(PanelEvent.OpenGif(aGif("g1")))
            val preview = consumeItemsUntilPredicate { it.asDefault().overlay is ExpressionOverlay.GifPreview }.last().asDefault()

            preview.panelSink(PanelEvent.SendGif(aGif("g1"), "Morning"))

            assertThat(consumeItemsUntilPredicate { it.asDefault().overlay == null }.last().isShowingOverlay).isFalse()
            val message = snackbarDispatcher.snackbarMessage.filterNotNull().first()
            assertThat(message.messageResId).isEqualTo(R.string.gua_gif_send_failed)
            assertThat(message.actionResId).isEqualTo(CommonStrings.action_retry)
            message.action()
            runCurrent()
            assertThat(captions).containsExactly("Morning", "Morning").inOrder()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a GIF favourite that fails closes the preview, which would cover the message`() = runTest {
        val snackbarDispatcher = SnackbarDispatcher()
        createPresenter(
            snackbarDispatcher = snackbarDispatcher,
            gifLibrarySetting = FakeGifLibrarySetting(favouriteResult = { _, _ -> Result.failure(Exception("offline")) }),
        ).test {
            awaitEnabled().panelSink(PanelEvent.OpenGif(aGif("g1")))
            val preview = consumeItemsUntilPredicate { it.asDefault().overlay is ExpressionOverlay.GifPreview }.last().asDefault()

            preview.panelSink(PanelEvent.ToggleGifFavourite(aGif("g1")))

            assertThat(consumeItemsUntilPredicate { it.asDefault().overlay == null }.last().isShowingOverlay).isFalse()
            assertThat(snackbarDispatcher.snackbarMessage.filterNotNull().first().messageResId).isEqualTo(CommonStrings.error_unknown)
        }
    }

    @Test
    fun `the timeline sticker sheet names the chat pack and saves the sticker`() = runTest {
        val added = mutableListOf<StickerImage>()
        createPresenter(
            packs = listOf(pack),
            stickerLibrarySetting = FakeStickerLibrarySetting(addResult = {
                added += it
                Result.success(Unit)
            }),
        ).test {
            awaitEnabled().eventSink(ExpressionPanelEvent.ShowTimelineSticker(wave))
            val sheet = consumeItemsUntilPredicate { (it.asDefault().overlay as? ExpressionOverlay.TimelineSticker)?.packName != null }.last().asDefault()
            assertThat((sheet.overlay as ExpressionOverlay.TimelineSticker).packName).isEqualTo("Cats")

            sheet.panelSink(PanelEvent.SaveSticker(wave))
            consumeItemsUntilPredicate { it.asDefault().overlay == null }
            consumeItemsUntilTimeout()
            assertThat(added).containsExactly(wave)
        }
    }

    @Test
    fun `saving a sticker from the message menu confirms it without opening the sheet`() = runTest {
        val added = mutableListOf<StickerImage>()
        val snackbarDispatcher = SnackbarDispatcher()
        createPresenter(
            snackbarDispatcher = snackbarDispatcher,
            stickerLibrarySetting = FakeStickerLibrarySetting(addResult = {
                added += it
                Result.success(Unit)
            }),
        ).test {
            awaitEnabled().eventSink(ExpressionPanelEvent.SaveTimelineSticker(wave))
            assertThat(snackbarDispatcher.snackbarMessage.filterNotNull().first().messageResId).isEqualTo(R.string.gua_stickers_saved)
            assertThat(consumeItemsUntilTimeout().mapNotNull { it.asDefault().overlay }).isEmpty()
            assertThat(added).containsExactly(wave)
        }
    }

    @Test
    fun `a favourite that fails closes the sticker sheet, which would cover the message`() = runTest {
        val snackbarDispatcher = SnackbarDispatcher()
        createPresenter(
            snackbarDispatcher = snackbarDispatcher,
            stickerLibrarySetting = FakeStickerLibrarySetting(favouriteResult = { Result.failure(Exception("offline")) }),
        ).test {
            awaitEnabled().eventSink(ExpressionPanelEvent.ShowTimelineSticker(wave))
            val sheet = consumeItemsUntilPredicate { it.asDefault().overlay is ExpressionOverlay.TimelineSticker }.last().asDefault()

            sheet.panelSink(PanelEvent.ToggleStickerFavourite(wave))

            assertThat(consumeItemsUntilPredicate { it.asDefault().overlay == null }.last().isShowingOverlay).isFalse()
            assertThat(snackbarDispatcher.snackbarMessage.filterNotNull().first().messageResId).isEqualTo(CommonStrings.error_unknown)
        }
    }

    @Test
    fun `a save that fails after leaving the room is still reported`() = runTest {
        val snackbarDispatcher = SnackbarDispatcher()
        val save = CompletableDeferred<Result<Unit>>()
        createPresenter(
            snackbarDispatcher = snackbarDispatcher,
            stickerLibrarySetting = FakeStickerLibrarySetting(addResult = { save.await() }),
        ).test {
            awaitEnabled().eventSink(ExpressionPanelEvent.SaveTimelineSticker(wave))
            consumeItemsUntilTimeout()
        }

        save.complete(Result.failure(Exception("offline")))
        runCurrent()

        assertThat(snackbarDispatcher.snackbarMessage.first()?.messageResId).isEqualTo(CommonStrings.error_unknown)
    }

    @Test
    fun `deleting one of my stickers asks first`() = runTest {
        val deleted = mutableListOf<String>()
        createPresenter(stickerLibrarySetting = FakeStickerLibrarySetting(deleteResult = {
            deleted += it
            Result.success(Unit)
        })).test {
            awaitEnabled().panelSink(PanelEvent.RequestDeleteSticker("sdog"))
            val confirming = consumeItemsUntilPredicate { it.asDefault().overlay != null }.last().asDefault()
            assertThat(confirming.overlay).isEqualTo(ExpressionOverlay.ConfirmDelete("sdog"))
            assertThat(confirming.isShowingOverlay).isTrue()
            assertThat(deleted).isEmpty()

            confirming.panelSink(PanelEvent.ConfirmDeleteSticker)
            assertThat(consumeItemsUntilPredicate { it.asDefault().overlay == null }.last().isShowingOverlay).isFalse()
            consumeItemsUntilTimeout()
            assertThat(deleted).containsExactly("sdog")
        }
    }

    @Test
    fun `an emoji goes into the composer`() = runTest {
        val composer = RecordingComposer()
        createPresenter(composer = composer).test {
            awaitEnabled().panelSink(PanelEvent.InsertEmoji("🐈"))
            consumeItemsUntilTimeout()
            assertThat(composer.inserted).containsExactly("🐈")
        }
    }

    @Test
    fun `a pasted picture keeps its old path while a keyboard GIF is sent as a GIF`() = runTest {
        var fallbacks = 0
        val sentFiles = mutableListOf<File>()
        val copy = File.createTempFile("keyboard", ".gif")
        createPresenter(
            imageFiles = FakeImageFiles(copyResult = { copy }),
            gifSender = FakeGifSender(sendFileResult = { file, _, _ ->
                sentFiles += file
                Result.success(Unit)
            }),
        ).test {
            val state = awaitEnabled()
            state.eventSink(ExpressionPanelEvent.ReceiveKeyboardContent(aKeyboardContent("image/png", isFromInputMethod = false)) { fallbacks++ })
            state.eventSink(ExpressionPanelEvent.ReceiveKeyboardContent(aKeyboardContent("image/gif")) { fallbacks++ })
            consumeItemsUntilTimeout()
            assertThat(fallbacks).isEqualTo(1)
            assertThat(sentFiles).containsExactly(copy)
        }
    }

    @Test
    fun `Save and send sends the sticker made in the editor`() = runTest {
        val made = StickerImage(url = "mxc://gua.global/made", body = "Sticker", info = null)
        val sends = mutableListOf<StickerImage>()
        createPresenter(
            pickerProvider = FakePickerProvider().apply { givenResult(Uri.parse("content://gallery/1")) },
            editorEngine = FakeStickerEditorEngine(
                loadResult = { Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888) },
                encodeResult = { _, body -> StickerFile(byteArrayOf(1), "image/webp", 4, 4, body, isAnimated = false) },
            ),
            stickerLibrarySetting = FakeStickerLibrarySetting(addResult = { Result.success(Unit) }),
            stickerSender = FakeStickerSender(
                uploadResult = { Result.success(made) },
                sendResult = { image, _ ->
                    sends += image
                    Result.success(AN_EVENT_ID)
                },
            ),
        ).test {
            awaitEnabled().panelSink(PanelEvent.CreateSticker)
            val editing = consumeItemsUntilPredicate { (it.asDefault().overlay as? ExpressionOverlay.Editor)?.editor?.picture != null }.last()
            assertThat(editing.isShowingOverlay).isTrue()
            editing.panelSinkOf().invoke(PanelEvent.SaveCreatedSticker(EditorFrame.Initial, send = true))
            consumeItemsUntilPredicate { it.asDefault().overlay == null }
            consumeItemsUntilTimeout()
            assertThat(sends).containsExactly(made)
        }
    }

    @Test
    fun `a sticker whose text has an emoji across the limit is saved with text that can be encoded`() = runTest {
        val bodies = mutableListOf<String>()
        createPresenter(
            pickerProvider = FakePickerProvider().apply { givenResult(Uri.parse("content://gallery/1")) },
            editorEngine = FakeStickerEditorEngine(
                loadResult = { Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888) },
                encodeResult = { _, body ->
                    bodies += body
                    StickerFile(byteArrayOf(1), "image/webp", 4, 4, body, isAnimated = false)
                },
            ),
            stickerLibrarySetting = FakeStickerLibrarySetting(addResult = { Result.success(Unit) }),
            stickerSender = FakeStickerSender(uploadResult = { Result.success(StickerImage(url = "mxc://gua.global/made", body = it.body, info = null)) }),
        ).test {
            awaitEnabled().panelSink(PanelEvent.CreateSticker)
            val editing = consumeItemsUntilPredicate { (it.asDefault().overlay as? ExpressionOverlay.Editor)?.editor?.picture != null }.last()
            editing.panelSinkOf().invoke(PanelEvent.UpdateStickerText("a".repeat(39) + "\uD83D\uDE00"))
            val typed = consumeItemsUntilPredicate { (it.asDefault().overlay as? ExpressionOverlay.Editor)?.editor?.text?.isNotEmpty() == true }.last()
            typed.panelSinkOf().invoke(PanelEvent.SaveCreatedSticker(EditorFrame.Initial, send = false))
            consumeItemsUntilPredicate { it.asDefault().overlay == null }
            assertThat(bodies).containsExactly("a".repeat(39))
            cancelAndIgnoreRemainingEvents()
        }
    }

    private suspend fun app.cash.turbine.TurbineTestContext<ExpressionPanelState>.awaitEnabled(): DefaultExpressionPanelState =
        consumeItemsUntilPredicate { it.isEnabled }.last().asDefault()

    private suspend fun app.cash.turbine.TurbineTestContext<ExpressionPanelState>.openGifTab(): DefaultExpressionPanelState {
        val state = awaitEnabled()
        state.eventSink(ExpressionPanelEvent.Open)
        state.panelSink(PanelEvent.SelectTab(ExpressionTab.Gif))
        return consumeItemsUntilPredicate { it.isOpen && it.asDefault().tab == ExpressionTab.Gif }.last().asDefault()
    }

    private suspend fun app.cash.turbine.TurbineTestContext<ExpressionPanelState>.awaitGif(id: String): DefaultExpressionPanelState =
        consumeItemsUntilPredicate { state -> (state.asDefault().gifContent as? GifContent.Loaded)?.items?.any { it.id == id } == true }.last().asDefault()

    private suspend fun app.cash.turbine.TurbineTestContext<ExpressionPanelState>.awaitChatGif(): DefaultExpressionPanelState =
        consumeItemsUntilPredicate { state -> (state.asDefault().chatGifs.content as? ChatGifsContent.Loaded)?.items?.isNotEmpty() == true }.last().asDefault()

    private fun TestScope.aChatGifsFixture() = ChatGifsFixture(temporaryFolder.newFolder(), backgroundScope)

    private fun ExpressionPanelState.asDefault() = this as DefaultExpressionPanelState

    private fun ExpressionPanelState.panelSinkOf() = asDefault().panelSink

    private fun aKeyboardContent(mimeType: String, isFromInputMethod: Boolean = true) =
        KeyboardContent(uri = Uri.parse("content://keyboard/1"), mimeType = mimeType, isFromInputMethod = isFromInputMethod)

    private fun gifProvidersOf(vararg providers: GifProvider) = FakeGifProviders(MutableStateFlow(providers.toList()))

    private fun aRecordingProvider(id: String, requests: MutableList<String> = mutableListOf()) = FakeGifProvider(
        description = aGifProviderDescription(id = id),
        searchResult = { query, page ->
            requests += "$id search $query"
            Result.success(GifPage(listOf(aGif("$id-$query", id)), page, hasNext = false))
        },
        trendingResult = { page ->
            requests += "$id trending"
            Result.success(GifPage(listOf(aGif("$id-trending", id)), page, hasNext = false))
        },
        itemsResult = { ids ->
            requests += "$id items ${ids.joinToString()}"
            Result.success(ids.map { aGif(it, id) })
        },
    )

    private fun aGif(id: String, providerId: String = "klipy") = GifItem(
        id = id,
        provider = aGifProviderDescription(id = providerId),
        title = id,
        renditions = mapOf(GifSize.Sm to GifRendition(animated = GifFile("https://static.klipy.com/$id.webp", 200, 100, 1000), still = null)),
    )

    private class RecordingComposer(override val inReplyToEventId: EventId? = null) : ExpressionComposer {
        override val timelineMode: Timeline.Mode = Timeline.Mode.Live
        var sentCount = 0
        val inserted = mutableListOf<String>()

        override suspend fun stickerRelation(): StickerRelation = inReplyToEventId?.let(StickerRelation::Reply) ?: StickerRelation.None

        override fun insertEmoji(emoji: String) {
            inserted += emoji
        }

        override fun onSent() {
            sentCount++
        }
    }

    private fun TestScope.createPresenter(
        isEnabled: Boolean = true,
        composer: ExpressionComposer = RecordingComposer(),
        recents: List<StickerImage> = emptyList(),
        library: StickerLibrary = StickerLibrary.EMPTY,
        packs: List<StickerPack> = emptyList(),
        recentStickersStore: FakeRecentStickersStore = FakeRecentStickersStore(MutableStateFlow(recents)),
        recentGifsStore: FakeRecentGifsStore = FakeRecentGifsStore(),
        stickerLibrarySetting: FakeStickerLibrarySetting = FakeStickerLibrarySetting(library = MutableStateFlow(library)),
        gifLibrarySetting: FakeGifLibrarySetting = FakeGifLibrarySetting(),
        stickerSender: FakeStickerSender = FakeStickerSender(),
        gifSender: FakeGifSender = FakeGifSender(),
        gifProviders: FakeGifProviders = gifProvidersOf(FakeGifProvider(trendingResult = { Result.success(GifPage(emptyList(), 1, false)) })),
        imageFiles: FakeImageFiles = FakeImageFiles(),
        pickerProvider: FakePickerProvider = FakePickerProvider(),
        editorEngine: FakeStickerEditorEngine = FakeStickerEditorEngine(),
        panelStore: InMemoryExpressionPanelStore = InMemoryExpressionPanelStore(),
        snackbarDispatcher: SnackbarDispatcher = SnackbarDispatcher(),
        chatGifs: ChatGifsFixture = aChatGifsFixture(),
    ) = DefaultExpressionPanelPresenter(
        composer = composer,
        room = FakeJoinedRoom(),
        featureFlagService = FakeFeatureFlagService(initialState = mapOf(FeatureFlags.StickersAndGifs.key to isEnabled)),
        stickerLibrarySetting = stickerLibrarySetting,
        gifLibrarySetting = gifLibrarySetting,
        recentStickersStore = recentStickersStore,
        recentGifsStore = recentGifsStore,
        stickerSender = stickerSender,
        gifSender = gifSender,
        gifProviders = gifProviders,
        chatGifsPresenter = ChatGifsPresenter(
            seenGifs = chatGifs.seenGifs,
            mediaPreviewService = chatGifs.mediaPreviewService,
            snackbarDispatcher = snackbarDispatcher,
            sessionCoroutineScope = backgroundScope,
        ),
        stickerPackReader = FakeStickerPackReader { Result.success(packs) },
        emojiPickerPresenterFactory = fakeEmojiPickerPresenterFactory(),
        getRecentEmojis = { Result.success(kotlinx.collections.immutable.persistentListOf()) },
        addRecentEmoji = { Result.success(Unit) },
        pickerProvider = pickerProvider,
        editorEngine = editorEngine,
        keyboardStickers = KeyboardStickers(
            imageFiles = imageFiles,
            stickerSender = stickerSender,
            gifSender = gifSender,
            encoder = StickerImageEncoder(),
            dispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true),
        ),
        panelStore = panelStore,
        snackbarDispatcher = snackbarDispatcher,
        sessionCoroutineScope = backgroundScope,
    )
}
