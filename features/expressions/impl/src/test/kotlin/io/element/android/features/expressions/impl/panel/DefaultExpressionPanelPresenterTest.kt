/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.SnackbarDuration
import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.gif.GifFile
import io.element.android.features.expressions.api.gif.GifItem
import io.element.android.features.expressions.api.gif.GifPage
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
import io.element.android.features.expressions.api.sticker.StickerLimitReachedException
import io.element.android.features.expressions.api.sticker.StickerPack
import io.element.android.features.expressions.api.sticker.StickerRelation
import io.element.android.features.expressions.api.sticker.StickerSendException
import io.element.android.features.expressions.impl.R
import io.element.android.features.expressions.impl.editor.EditorFrame
import io.element.android.features.expressions.impl.keyboard.FakeImageFiles
import io.element.android.features.expressions.impl.keyboard.KeyboardStickers
import io.element.android.features.expressions.impl.sticker.StickerImageEncoder
import io.element.android.features.expressions.test.FakeGifLibrarySetting
import io.element.android.features.expressions.test.FakeGifProvider
import io.element.android.features.expressions.test.FakeGifSender
import io.element.android.features.expressions.test.FakeRecentGifsStore
import io.element.android.features.expressions.test.FakeRecentStickersStore
import io.element.android.features.expressions.test.FakeStickerLibrarySetting
import io.element.android.features.expressions.test.FakeStickerPackReader
import io.element.android.features.expressions.test.FakeStickerSender
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarDispatcher
import io.element.android.libraries.emoji.test.fakeEmojiPickerPresenterFactory
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.AN_EVENT_ID_2
import io.element.android.libraries.matrix.test.room.FakeJoinedRoom
import io.element.android.libraries.mediapickers.test.FakePickerProvider
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import io.element.android.tests.testutils.consumeItemsUntilTimeout
import io.element.android.tests.testutils.test
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DefaultExpressionPanelPresenterTest {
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
            // Waiting for the query is not enough: it is read from the field, so a state from before the search has it too.
            val searched = consumeItemsUntilPredicate { state -> state.asDefault().stickerSections.none { it.kind == StickerSectionKind.Mine } }
                .last()
                .asDefault()
            assertThat(searched.stickerSections.map { it.kind to it.tiles.size }).containsExactly(
                StickerSectionKind.Recent to 0,
                StickerSectionKind.Pack("m.room.image_pack", "cats", "Cats", null) to 1,
            ).inOrder()

            searched.stickerSearch.setTextAndPlaceCursorAtEnd("sdog")
            val byShortcode = consumeItemsUntilPredicate { state -> state.asDefault().stickerSections.any { it.kind == StickerSectionKind.Mine } }
                .last()
                .asDefault()
            assertThat(byShortcode.stickerSections.map { it.kind to it.tiles.size }).containsExactly(
                StickerSectionKind.Recent to 0,
                StickerSectionKind.Mine to 1,
            ).inOrder()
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
    fun `without a key the GIF tab only says GIFs are unavailable`() = runTest {
        createPresenter(gifProvider = FakeGifProvider(isAvailable = false)).test {
            val state = awaitEnabled()
            state.eventSink(ExpressionPanelEvent.Open)
            state.panelSink(PanelEvent.SelectTab(ExpressionTab.Gif))
            assertThat(consumeItemsUntilPredicate { it.asDefault().gifContent == GifContent.Unavailable }.last().asDefault().gifContent)
                .isEqualTo(GifContent.Unavailable)
        }
    }

    @Test
    fun `with GIF search off there is no GIF tab and nothing reaches the GIF provider`() = runTest {
        val providerCalls = mutableListOf<String>()
        val sentGifs = mutableListOf<String>()
        createPresenter(
            isGifSearchEnabled = false,
            panelStore = InMemoryExpressionPanelStore(tab = ExpressionTab.Gif),
            gifProvider = FakeGifProvider(
                searchResult = { query, _ ->
                    providerCalls += "search $query"
                    Result.success(GifPage(emptyList(), 1, false))
                },
                trendingResult = {
                    providerCalls += "trending"
                    Result.success(GifPage(emptyList(), 1, false))
                },
                itemsResult = {
                    providerCalls += "items"
                    Result.success(emptyList())
                },
            ),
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
            assertThat(providerCalls).isEmpty()
            assertThat(sentGifs).isEmpty()
        }
    }

    @Test
    fun `the search field keeps every letter while the state catches up`() = runTest {
        createPresenter().test {
            val state = awaitEnabled()
            state.eventSink(ExpressionPanelEvent.Open)
            val open = consumeItemsUntilPredicate { it.isOpen }.last().asDefault()
            val typed = "neymar"
            for (letters in 1..typed.length) {
                open.stickerSearch.setTextAndPlaceCursorAtEnd(typed.take(letters))
                runCurrent()
                assertThat(open.stickerSearch.text.toString()).isEqualTo(typed.take(letters))
            }
            val searched = consumeItemsUntilTimeout().last().asDefault()
            assertThat(searched.stickerQuery).isEqualTo(typed)
            assertThat(searched.stickerSearch).isSameInstanceAs(open.stickerSearch)
        }
    }

    @Test
    fun `trending loads first, then pages while there is more`() = runTest {
        val pages = mutableListOf<Int>()
        val provider = FakeGifProvider(trendingResult = { page ->
            pages += page
            Result.success(GifPage(items = listOf(aGif("g$page")), page = page, hasNext = page < 2))
        })
        createPresenter(gifProvider = provider).test {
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
        createPresenter(gifProvider = provider).test {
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
    fun `a GIF error can be tried again`() = runTest {
        var attempts = 0
        val provider = FakeGifProvider(trendingResult = {
            attempts++
            if (attempts == 1) Result.failure(Exception("offline")) else Result.success(GifPage(listOf(aGif("g")), 1, false))
        })
        createPresenter(gifProvider = provider).test {
            openGifTab()
            val failed = consumeItemsUntilPredicate { it.asDefault().gifContent == GifContent.Error }.last().asDefault()
            failed.panelSink(PanelEvent.RetryGifs)
            consumeItemsUntilPredicate { it.asDefault().gifContent is GifContent.Loaded }
            assertThat(attempts).isEqualTo(2)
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
            assertThat(recentGifs.recents.value).containsExactly("g1")
            assertThat(composer.sentCount).isEqualTo(1)
            assertThat(last.overlay).isNull()
        }
    }

    @Test
    fun `the chat's packs that could not be read are read when the panel opens again, and then no more`() = runTest {
        val results = ArrayDeque<Result<List<StickerPack>>>(listOf(Result.failure(Exception("offline")), Result.success(listOf(pack))))
        createPresenter(packsResult = { results.removeFirst() }).test {
            val state = awaitEnabled()
            state.eventSink(ExpressionPanelEvent.Open)
            assertThat(consumeItemsUntilTimeout().last().asDefault().stickerSections.any { it.kind is StickerSectionKind.Pack }).isFalse()

            state.eventSink(ExpressionPanelEvent.Close)
            consumeItemsUntilPredicate { !it.isOpen }
            state.eventSink(ExpressionPanelEvent.Open)
            consumeItemsUntilPredicate { open -> open.asDefault().stickerSections.any { it.kind is StickerSectionKind.Pack } }

            // A third read would find no result left.
            state.eventSink(ExpressionPanelEvent.Close)
            consumeItemsUntilPredicate { !it.isOpen }
            state.eventSink(ExpressionPanelEvent.Open)
            consumeItemsUntilTimeout()
            assertThat(results).isEmpty()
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
    fun `of a GIF and a photo dropped together only the GIF is sent as a GIF`() = runTest {
        val gif = Uri.parse("content://files/gif")
        val photo = Uri.parse("content://files/photo")
        val keptOldPath = mutableListOf<Uri>()
        val sentFiles = mutableListOf<File>()
        val copy = File.createTempFile("dropped", ".gif")
        createPresenter(
            imageFiles = FakeImageFiles(mimeTypeResult = { if (it == gif) "image/gif" else "image/jpeg" }, copyResult = { copy }),
            gifSender = FakeGifSender(sendFileResult = { file, _, _ ->
                sentFiles += file
                Result.success(Unit)
            }),
        ).test {
            val state = awaitEnabled()
            listOf(gif, photo).forEach { uri ->
                val content = KeyboardContent(uri, mimeType = null, isFromInputMethod = false)
                state.eventSink(ExpressionPanelEvent.ReceiveKeyboardContent(content) { keptOldPath += uri })
            }
            consumeItemsUntilTimeout()
            assertThat(sentFiles).containsExactly(copy)
            assertThat(keptOldPath).containsExactly(photo)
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

    @Test
    fun `cancelling while the new sticker uploads keeps it out of My stickers and the chat, and leaves the next sheet open`() = runTest {
        val upload = CompletableDeferred<Result<StickerImage>>()
        val added = mutableListOf<StickerImage>()
        val sends = mutableListOf<StickerImage>()
        createPresenter(
            pickerProvider = aPickerProvider(),
            editorEngine = anEditorEngine(),
            stickerLibrarySetting = FakeStickerLibrarySetting(addResult = {
                added += it
                Result.success(Unit)
            }),
            stickerSender = FakeStickerSender(
                uploadResult = { upload.await() },
                sendResult = { image, _ ->
                    sends += image
                    Result.success(AN_EVENT_ID)
                },
            ),
        ).test {
            val saving = startSaving(send = true)
            saving.panelSink(PanelEvent.DismissOverlay)
            saving.eventSink(ExpressionPanelEvent.ShowTimelineSticker(wave))
            val sheet = consumeItemsUntilPredicate { it.asDefault().overlay is ExpressionOverlay.TimelineSticker }.last()

            upload.complete(Result.success(cat))

            val last = consumeItemsUntilTimeout().lastOrNull() ?: sheet
            assertThat(last.asDefault().overlay).isInstanceOf(ExpressionOverlay.TimelineSticker::class.java)
            assertThat(added).isEmpty()
            assertThat(sends).isEmpty()
        }
    }

    @Test
    fun `cancelling while My stickers is written takes the new sticker out again and does not send it`() = runTest {
        val library = MutableStateFlow(StickerLibrary.EMPTY)
        val writeStarted = CompletableDeferred<Unit>()
        val write = CompletableDeferred<Result<Unit>>()
        val deleted = mutableListOf<String>()
        val sends = mutableListOf<StickerImage>()
        createPresenter(
            pickerProvider = aPickerProvider(),
            editorEngine = anEditorEngine(),
            stickerLibrarySetting = FakeStickerLibrarySetting(
                library = library,
                addResult = {
                    library.value = StickerLibrary(favourites = emptyList(), stickers = listOf(OwnSticker("sdog", dog, 1), OwnSticker("scat", it, 2)))
                    writeStarted.complete(Unit)
                    write.await()
                },
                deleteResult = {
                    deleted += it
                    Result.success(Unit)
                },
            ),
            stickerSender = FakeStickerSender(
                uploadResult = { Result.success(cat) },
                sendResult = { image, _ ->
                    sends += image
                    Result.success(AN_EVENT_ID)
                },
            ),
        ).test {
            val saving = startSaving(send = true)
            writeStarted.await()
            saving.panelSink(PanelEvent.DismissOverlay)

            write.complete(Result.success(Unit))

            consumeItemsUntilTimeout()
            assertThat(deleted).containsExactly("scat")
            assertThat(sends).isEmpty()
        }
    }

    @Test
    fun `a cut-out that ends after its editor was closed does not show in the next editor`() = runTest {
        val firstPicture = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val nextPicture = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val nextUri = Uri.parse("content://gallery/2")
        val lateCutOut = CompletableDeferred<Bitmap?>()
        val pickerProvider = aPickerProvider()
        createPresenter(
            pickerProvider = pickerProvider,
            editorEngine = FakeStickerEditorEngine(
                loadResult = { if (it == nextUri) nextPicture else firstPicture },
                cutOutResult = { if (it === firstPicture) lateCutOut.await() else awaitCancellation() },
            ),
        ).test {
            openEditor(awaitEnabled()).panelSink(PanelEvent.DismissOverlay)
            pickerProvider.givenResult(nextUri)
            val next = openEditor(consumeItemsUntilPredicate { it.asDefault().overlay == null }.last().asDefault())
            assertThat(next.editor()?.picture).isSameInstanceAs(nextPicture)

            lateCutOut.complete(firstPicture)

            val last = consumeItemsUntilTimeout().lastOrNull() ?: next
            assertThat(last.editor()?.picture).isSameInstanceAs(nextPicture)
            assertThat(last.editor()?.cutOut).isNull()
        }
    }

    @Test
    fun `without a connection the editor says that the sticker could not be sent, as it covers the chat's messages`() = runTest {
        val snackbarDispatcher = SnackbarDispatcher()
        createPresenter(
            snackbarDispatcher = snackbarDispatcher,
            pickerProvider = aPickerProvider(),
            editorEngine = anEditorEngine(),
            stickerSender = FakeStickerSender(uploadResult = { Result.failure(StickerSendException.UploadFailed(Exception("offline"))) }),
        ).test {
            openEditor(awaitEnabled()).panelSink(PanelEvent.SaveCreatedSticker(EditorFrame.Initial, send = true))

            val editor = consumeItemsUntilPredicate { it.editor()?.errorResId != null }.last().editor()
            assertThat(editor?.errorResId).isEqualTo(R.string.gua_sticker_send_failed)
            assertThat(editor?.isSaving).isFalse()
            consumeItemsUntilTimeout()
            assertThat(snackbarDispatcher.snackbarMessage.first()).isNull()
        }
    }

    @Test
    fun `without a connection, Save does not say that the sticker could not be sent`() = runTest {
        createPresenter(
            pickerProvider = aPickerProvider(),
            editorEngine = anEditorEngine(),
            stickerSender = FakeStickerSender(uploadResult = { Result.failure(StickerSendException.UploadFailed(Exception("offline"))) }),
        ).test {
            openEditor(awaitEnabled()).panelSink(PanelEvent.SaveCreatedSticker(EditorFrame.Initial, send = false))

            val editor = consumeItemsUntilPredicate { it.editor()?.errorResId != null }.last().editor()
            assertThat(editor?.errorResId).isEqualTo(CommonStrings.error_unknown)
            assertThat(editor?.isSaving).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `with My stickers full, Save says so in the editor`() = runTest {
        createPresenter(
            pickerProvider = aPickerProvider(),
            editorEngine = anEditorEngine(),
            stickerLibrarySetting = FakeStickerLibrarySetting(addResult = { Result.failure(StickerLimitReachedException()) }),
            stickerSender = FakeStickerSender(uploadResult = { Result.success(cat) }),
        ).test {
            openEditor(awaitEnabled()).panelSink(PanelEvent.SaveCreatedSticker(EditorFrame.Initial, send = false))

            val editor = consumeItemsUntilPredicate { it.editor()?.errorResId != null }.last().editor()
            assertThat(editor?.errorResId).isEqualTo(R.string.gua_sticker_limit_reached)
            assertThat(editor?.isSaving).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `with My stickers full, Send still sends the sticker and the chat says that it was not kept`() = runTest {
        val snackbarDispatcher = SnackbarDispatcher()
        val sends = mutableListOf<StickerImage>()
        createPresenter(
            snackbarDispatcher = snackbarDispatcher,
            pickerProvider = aPickerProvider(),
            editorEngine = anEditorEngine(),
            stickerLibrarySetting = FakeStickerLibrarySetting(addResult = { Result.failure(StickerLimitReachedException()) }),
            stickerSender = FakeStickerSender(
                uploadResult = { Result.success(cat) },
                sendResult = { image, _ ->
                    sends += image
                    Result.success(AN_EVENT_ID)
                },
            ),
        ).test {
            openEditor(awaitEnabled()).panelSink(PanelEvent.SaveCreatedSticker(EditorFrame.Initial, send = true))

            consumeItemsUntilPredicate { it.asDefault().overlay == null }
            consumeItemsUntilTimeout()
            assertThat(sends).containsExactly(cat)
            assertThat(snackbarDispatcher.snackbarMessage.first()?.messageResId).isEqualTo(R.string.gua_sticker_limit_reached)
        }
    }

    @Test
    fun `a sticker that fails after leaving the room is reported without a retry`() = runTest {
        val snackbarDispatcher = SnackbarDispatcher()
        val send = CompletableDeferred<Result<EventId>>()
        createPresenter(
            snackbarDispatcher = snackbarDispatcher,
            stickerSender = FakeStickerSender(sendResult = { _, _ -> send.await() }),
        ).test {
            awaitEnabled().panelSink(PanelEvent.SendSticker(cat))
            consumeItemsUntilTimeout()
        }

        send.complete(Result.failure(Exception("offline")))
        runCurrent()

        val message = snackbarDispatcher.snackbarMessage.first()!!
        assertThat(message.messageResId).isEqualTo(R.string.gua_sticker_send_failed)
        assertThat(message.actionResId).isNull()
    }

    @Test
    fun `a new sticker that fails after leaving the room is still reported`() = runTest {
        val snackbarDispatcher = SnackbarDispatcher()
        val upload = CompletableDeferred<Result<StickerImage>>()
        createPresenter(
            snackbarDispatcher = snackbarDispatcher,
            pickerProvider = aPickerProvider(),
            editorEngine = anEditorEngine(),
            stickerSender = FakeStickerSender(uploadResult = { upload.await() }),
        ).test {
            startSaving(send = true)
            consumeItemsUntilTimeout()
        }

        upload.complete(Result.failure(StickerSendException.UploadFailed(Exception("offline"))))
        runCurrent()

        assertThat(snackbarDispatcher.snackbarMessage.first()?.messageResId).isEqualTo(R.string.gua_sticker_send_failed)
    }

    @Test
    fun `a reply started while a sticker or a GIF is sent is not ended by it`() = runTest {
        val composer = RecordingComposer()
        createPresenter(
            composer = composer,
            stickerSender = FakeStickerSender(sendResult = { _, _ ->
                composer.inReplyToEventId = AN_EVENT_ID_2
                Result.success(AN_EVENT_ID)
            }),
            gifSender = FakeGifSender(sendResult = { _, _, _, _ ->
                composer.inReplyToEventId = AN_EVENT_ID_2
                Result.success(Unit)
            }),
        ).test {
            val state = awaitEnabled()
            listOf(PanelEvent.SendSticker(cat), PanelEvent.SendGif(aGif("g1"), caption = "")).forEach { event ->
                composer.inReplyToEventId = AN_EVENT_ID
                state.panelSink(event)
                consumeItemsUntilTimeout()
            }
            assertThat(composer.answered).containsExactly(AN_EVENT_ID, AN_EVENT_ID)
        }
    }

    @Test
    fun `a sticker that is tried again keeps its reply and leaves one started since then open`() = runTest {
        listOf(null, AN_EVENT_ID).forEach { answered ->
            val composer = RecordingComposer(inReplyToEventId = answered)
            val snackbarDispatcher = SnackbarDispatcher()
            val relations = mutableListOf<StickerRelation>()
            createPresenter(
                composer = composer,
                snackbarDispatcher = snackbarDispatcher,
                stickerSender = FakeStickerSender(sendResult = { _, relation ->
                    relations += relation
                    if (relations.size == 1) Result.failure(Exception("offline")) else Result.success(AN_EVENT_ID)
                }),
            ).test {
                awaitEnabled().panelSink(PanelEvent.SendSticker(cat))
                val message = snackbarDispatcher.snackbarMessage.filterNotNull().first()
                composer.inReplyToEventId = AN_EVENT_ID_2
                message.action()
                consumeItemsUntilTimeout()

                val relation = answered?.let(StickerRelation::Reply) ?: StickerRelation.None
                assertThat(relations).isEqualTo(listOf(relation, relation))
                assertThat(composer.answered).isEqualTo(listOf(answered))
            }
        }
    }

    @Test
    fun `a GIF that is tried again keeps its reply and leaves one started since then open`() = runTest {
        listOf(null, AN_EVENT_ID).forEach { answered ->
            val composer = RecordingComposer(inReplyToEventId = answered)
            val snackbarDispatcher = SnackbarDispatcher()
            val repliesTo = mutableListOf<EventId?>()
            createPresenter(
                composer = composer,
                snackbarDispatcher = snackbarDispatcher,
                gifSender = FakeGifSender(sendResult = { _, _, inReplyTo, _ ->
                    repliesTo += inReplyTo
                    if (repliesTo.size == 1) Result.failure(Exception("offline")) else Result.success(Unit)
                }),
            ).test {
                awaitEnabled().panelSink(PanelEvent.SendGif(aGif("g1"), caption = ""))
                val message = snackbarDispatcher.snackbarMessage.filterNotNull().first()
                composer.inReplyToEventId = AN_EVENT_ID_2
                message.action()
                consumeItemsUntilTimeout()

                assertThat(repliesTo).isEqualTo(listOf(answered, answered))
                assertThat(composer.answered).isEqualTo(listOf(answered))
            }
        }
    }

    private fun aPickerProvider() = FakePickerProvider().apply { givenResult(Uri.parse("content://gallery/1")) }

    private fun anEditorEngine() = FakeStickerEditorEngine(
        loadResult = { Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888) },
        encodeResult = { _, body -> StickerFile(byteArrayOf(1), "image/webp", 4, 4, body, isAnimated = false) },
    )

    private fun ExpressionPanelState.editor(): StickerEditorState? = (asDefault().overlay as? ExpressionOverlay.Editor)?.editor

    private suspend fun app.cash.turbine.TurbineTestContext<ExpressionPanelState>.openEditor(state: DefaultExpressionPanelState): DefaultExpressionPanelState {
        state.panelSink(PanelEvent.CreateSticker)
        return consumeItemsUntilPredicate { it.editor()?.picture != null }.last().asDefault()
    }

    private suspend fun app.cash.turbine.TurbineTestContext<ExpressionPanelState>.startSaving(send: Boolean): DefaultExpressionPanelState {
        openEditor(awaitEnabled()).panelSink(PanelEvent.SaveCreatedSticker(EditorFrame.Initial, send))
        return consumeItemsUntilPredicate { it.editor()?.isSaving == true }.last().asDefault()
    }

    private suspend fun app.cash.turbine.TurbineTestContext<ExpressionPanelState>.awaitEnabled(): DefaultExpressionPanelState =
        consumeItemsUntilPredicate { it.isEnabled }.last().asDefault()

    private suspend fun app.cash.turbine.TurbineTestContext<ExpressionPanelState>.openGifTab(): DefaultExpressionPanelState {
        val state = awaitEnabled()
        state.eventSink(ExpressionPanelEvent.Open)
        state.panelSink(PanelEvent.SelectTab(ExpressionTab.Gif))
        return consumeItemsUntilPredicate { it.isOpen && it.asDefault().tab == ExpressionTab.Gif }.last().asDefault()
    }

    private fun ExpressionPanelState.asDefault() = this as DefaultExpressionPanelState

    private fun ExpressionPanelState.panelSinkOf() = asDefault().panelSink

    private fun aKeyboardContent(mimeType: String, isFromInputMethod: Boolean = true) =
        KeyboardContent(uri = Uri.parse("content://keyboard/1"), mimeType = mimeType, isFromInputMethod = isFromInputMethod)

    private fun aGif(id: String) = GifItem(
        id = id,
        title = id,
        renditions = mapOf(GifSize.Sm to GifRendition(animated = GifFile("https://static.klipy.com/$id.webp", 200, 100, 1000), still = null)),
    )

    private class RecordingComposer(override var inReplyToEventId: EventId? = null) : ExpressionComposer {
        override val timelineMode: Timeline.Mode = Timeline.Mode.Live
        val answered = mutableListOf<EventId?>()
        val sentCount get() = answered.size
        val inserted = mutableListOf<String>()

        override suspend fun stickerRelation(replyTo: EventId?): StickerRelation = replyTo?.let(StickerRelation::Reply) ?: StickerRelation.None

        override fun insertEmoji(emoji: String) {
            inserted += emoji
        }

        override fun onSent(answered: EventId?) {
            this.answered += answered
        }
    }

    private fun TestScope.createPresenter(
        isEnabled: Boolean = true,
        isGifSearchEnabled: Boolean = true,
        composer: ExpressionComposer = RecordingComposer(),
        recents: List<StickerImage> = emptyList(),
        library: StickerLibrary = StickerLibrary.EMPTY,
        packs: List<StickerPack> = emptyList(),
        packsResult: () -> Result<List<StickerPack>> = { Result.success(packs) },
        recentStickersStore: FakeRecentStickersStore = FakeRecentStickersStore(MutableStateFlow(recents)),
        recentGifsStore: FakeRecentGifsStore = FakeRecentGifsStore(),
        stickerLibrarySetting: FakeStickerLibrarySetting = FakeStickerLibrarySetting(library = MutableStateFlow(library)),
        stickerSender: FakeStickerSender = FakeStickerSender(),
        gifSender: FakeGifSender = FakeGifSender(),
        gifProvider: FakeGifProvider = FakeGifProvider(trendingResult = { Result.success(GifPage(emptyList(), 1, false)) }),
        imageFiles: FakeImageFiles = FakeImageFiles(),
        pickerProvider: FakePickerProvider = FakePickerProvider(),
        editorEngine: FakeStickerEditorEngine = FakeStickerEditorEngine(),
        panelStore: InMemoryExpressionPanelStore = InMemoryExpressionPanelStore(),
        snackbarDispatcher: SnackbarDispatcher = SnackbarDispatcher(),
    ) = DefaultExpressionPanelPresenter(
        composer = composer,
        room = FakeJoinedRoom(),
        featureFlagService = FakeFeatureFlagService(
            initialState = mapOf(FeatureFlags.StickersAndGifs.key to isEnabled, FeatureFlags.GifSearch.key to isGifSearchEnabled),
        ),
        stickerLibrarySetting = stickerLibrarySetting,
        gifLibrarySetting = FakeGifLibrarySetting(),
        recentStickersStore = recentStickersStore,
        recentGifsStore = recentGifsStore,
        stickerSender = stickerSender,
        gifSender = gifSender,
        gifProvider = gifProvider,
        stickerPackReader = FakeStickerPackReader { packsResult() },
        emojiPickerPresenterFactory = fakeEmojiPickerPresenterFactory(),
        getRecentEmojis = { Result.success(kotlinx.collections.immutable.persistentListOf()) },
        addRecentEmoji = { Result.success(Unit) },
        pickerProvider = pickerProvider,
        editorEngine = editorEngine,
        keyboardStickers = KeyboardStickers(
            room = FakeJoinedRoom(),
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
