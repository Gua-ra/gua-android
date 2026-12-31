/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import android.graphics.Bitmap
import android.net.Uri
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
import io.element.android.features.expressions.api.sticker.StickerPack
import io.element.android.features.expressions.api.sticker.StickerRelation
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
    fun `does not open the panel and delegates keyboard content to the fallback when the feature flag is disabled`() = runTest {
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
    fun `opens on the Stickers tab by default and stores the selected tab`() = runTest {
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
    fun `restores the last selected tab`() = runTest {
        createPresenter(panelStore = InMemoryExpressionPanelStore(tab = ExpressionTab.Emoji)).test {
            assertThat(awaitEnabled().tab).isEqualTo(ExpressionTab.Emoji)
        }
    }

    @Test
    fun `lists sticker sections in order and filters them by body and shortcode`() = runTest {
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

            open.panelSink(PanelEvent.UpdateQuery("CAFE"))
            val searched = consumeItemsUntilPredicate { it.asDefault().stickerQuery == "CAFE" }.last().asDefault()
            assertThat(searched.stickerSections.map { it.kind to it.tiles.size }).containsExactly(
                StickerSectionKind.Recent to 0,
                StickerSectionKind.Pack("m.room.image_pack", "cats", "Cats", null) to 1,
            ).inOrder()

            searched.panelSink(PanelEvent.UpdateQuery("sdog"))
            val byShortcode = consumeItemsUntilPredicate { it.asDefault().stickerQuery == "sdog" }.last().asDefault()
            assertThat(byShortcode.stickerSections.map { it.kind }).contains(StickerSectionKind.Mine)
        }
    }

    @Test
    fun `adds a sticker to the recents and notifies the composer after sending it as a reply`() = runTest {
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
    fun `offers a retry when a sticker cannot be sent`() = runTest {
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
    fun `shows the unavailable state in the GIF tab when the provider is not configured`() = runTest {
        createPresenter(gifProvider = FakeGifProvider(isAvailable = false)).test {
            val state = awaitEnabled()
            state.eventSink(ExpressionPanelEvent.Open)
            state.panelSink(PanelEvent.SelectTab(ExpressionTab.Gif))
            assertThat(consumeItemsUntilPredicate { it.asDefault().gifContent == GifContent.Unavailable }.last().asDefault().gifContent)
                .isEqualTo(GifContent.Unavailable)
        }
    }

    @Test
    fun `hides the GIF tab and ignores GIF events when GIF search is disabled`() = runTest {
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
            open.panelSink(PanelEvent.UpdateQuery("cat"))
            open.panelSink(PanelEvent.BrowseGifs(GifBrowse.Recent))
            open.panelSink(PanelEvent.RetryGifs)
            open.panelSink(PanelEvent.OpenGif(aGif("g1")))
            open.panelSink(PanelEvent.SendGif(aGif("g1"), "hi"))
            val last = consumeItemsUntilTimeout().lastOrNull()?.asDefault() ?: open
            assertThat(last.tab).isEqualTo(ExpressionTab.Stickers)
            assertThat(last.gifQuery).isEmpty()
            assertThat(last.overlay).isNull()
            assertThat(providerCalls).isEmpty()
            assertThat(sentGifs).isEmpty()
        }
    }

    @Test
    fun `loads trending GIFs and requests further pages until the last page`() = runTest {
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
    fun `debounces the GIF search and requests only the last query`() = runTest {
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
            state.panelSink(PanelEvent.UpdateQuery("c"))
            state.panelSink(PanelEvent.UpdateQuery("ca"))
            state.panelSink(PanelEvent.UpdateQuery("cat"))
            val loaded = consumeItemsUntilPredicate { (it.asDefault().gifContent as? GifContent.Loaded)?.items?.firstOrNull()?.id == "cat" }.last()
            assertThat(queries).containsExactly("cat")
            assertThat(loaded.asDefault().gifQuery).isEqualTo("cat")
        }
    }

    @Test
    fun `retries loading GIFs after an error`() = runTest {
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
    fun `adds a GIF to the recents and notifies the composer after sending it with a caption and reply`() = runTest {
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
    fun `shows the pack name of a timeline sticker and saves the sticker from the sheet`() = runTest {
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
    fun `saves a timeline sticker and shows a confirmation without opening the sheet`() = runTest {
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
    fun `closes the sticker sheet and shows an error when adding a favourite fails`() = runTest {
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
    fun `shows an error when saving a sticker fails after the user leaves the room`() = runTest {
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
    fun `requires confirmation before deleting a saved sticker`() = runTest {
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
    fun `inserts the selected emoji into the composer`() = runTest {
        val composer = RecordingComposer()
        createPresenter(composer = composer).test {
            awaitEnabled().panelSink(PanelEvent.InsertEmoji("🐈"))
            consumeItemsUntilTimeout()
            assertThat(composer.inserted).containsExactly("🐈")
        }
    }

    @Test
    fun `delegates a pasted image to the fallback and sends a keyboard GIF`() = runTest {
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
    fun `sends the created sticker when Save and send is selected`() = runTest {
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
    fun `truncates sticker text without splitting a surrogate pair at the length limit`() = runTest {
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

    private fun ExpressionPanelState.asDefault() = this as DefaultExpressionPanelState

    private fun ExpressionPanelState.panelSinkOf() = asDefault().panelSink

    private fun aKeyboardContent(mimeType: String, isFromInputMethod: Boolean = true) =
        KeyboardContent(uri = Uri.parse("content://keyboard/1"), mimeType = mimeType, isFromInputMethod = isFromInputMethod)

    private fun aGif(id: String) = GifItem(
        id = id,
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
        isGifSearchEnabled: Boolean = true,
        composer: ExpressionComposer = RecordingComposer(),
        recents: List<StickerImage> = emptyList(),
        library: StickerLibrary = StickerLibrary.EMPTY,
        packs: List<StickerPack> = emptyList(),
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
