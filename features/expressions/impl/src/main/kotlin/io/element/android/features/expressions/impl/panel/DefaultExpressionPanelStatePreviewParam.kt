/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.features.expressions.api.gif.GifAttribution
import io.element.android.features.expressions.api.gif.GifCategory
import io.element.android.features.expressions.api.gif.GifFavourite
import io.element.android.features.expressions.api.gif.GifFile
import io.element.android.features.expressions.api.gif.GifItem
import io.element.android.features.expressions.api.gif.GifProviderDescription
import io.element.android.features.expressions.api.gif.GifRendition
import io.element.android.features.expressions.api.gif.GifSearchPlaceholder
import io.element.android.features.expressions.api.gif.GifSize
import io.element.android.features.expressions.api.sticker.StickerImage
import io.element.android.features.expressions.impl.gif.ChatGif
import io.element.android.features.expressions.impl.gif.ChatGifEntry
import io.element.android.features.expressions.impl.gif.KlipyGifProvider
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.media.MediaSource
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList

open class DefaultExpressionPanelStatePreviewParam : PreviewParameterProvider<DefaultExpressionPanelState> {
    override val values: Sequence<DefaultExpressionPanelState>
        get() = sequenceOf(
            aDefaultExpressionPanelState(),
            aDefaultExpressionPanelState(stickerSections = persistentListOf(StickerSection(StickerSectionKind.Recent, persistentListOf()))),
            aDefaultExpressionPanelState(tab = ExpressionTab.Gif),
            aDefaultExpressionPanelState(tab = ExpressionTab.Gif, gifContent = GifContent.Error),
            aDefaultExpressionPanelState(
                tab = ExpressionTab.Gif,
                gifProviders = listOf(aGuaGifProviderDescription(), KlipyGifProvider.DESCRIPTION),
                gifCategories = listOf("Greetings", "Laughing", "Love").map { GifCategory(it, it, GifFile("https://gifs.example.org/$it.jpg", 120, 90, 4000)) },
                gifBrowse = GifBrowse.Category("Laughing"),
            ),
            aDefaultExpressionPanelState(
                tab = ExpressionTab.Gif,
                gifBrowse = GifBrowse.FromChats,
                chatGifs = aChatGifsState(
                    items = listOf(aChatGif("a"), aChatGif("b", height = 280), aChatGif("c", width = 300), aChatGif("d")),
                    hiddenChatCount = 2,
                ),
            ),
            aDefaultExpressionPanelState(tab = ExpressionTab.Gif, gifBrowse = GifBrowse.FromChats),
            aDefaultExpressionPanelState(tab = ExpressionTab.Emoji),
        )
}

internal fun aStickerImage(name: String) = StickerImage(url = "mxc://gua.global/$name", body = name, info = null)

private fun aGuaGifProviderDescription() = GifProviderDescription(
    id = "gua",
    name = "Gua",
    searchPlaceholder = GifSearchPlaceholder(),
    attribution = GifAttribution(text = "GIFs by Gua", url = "https://gifs.example.org/about"),
    hosts = { _, _, _ -> false },
)

internal fun aGifItem(id: String, width: Int = 200, height: Int = 150) = GifItem(
    id = id,
    provider = KlipyGifProvider.DESCRIPTION,
    title = id,
    renditions = mapOf(
        GifSize.Sm to GifRendition(animated = GifFile("https://static.klipy.com/$id-sm.webp", width, height, 40_000), still = null),
        GifSize.Hd to GifRendition(
            animated = GifFile("https://static.klipy.com/$id-hd.webp", width * 2, height * 2, 400_000),
            still = GifFile("https://static.klipy.com/$id-hd.jpg", width * 2, height * 2, 20_000),
        ),
    ),
)

internal fun aChatGif(name: String, width: Int = 200, height: Int = 150) = ChatGif(
    entry = ChatGifEntry(
        roomId = RoomId("!family:gua.global"),
        eventId = EventId("\$$name"),
        lastSeen = 0,
        width = width,
        height = height,
    ),
    roomName = "Family",
    source = MediaSource("mxc://gua.global/$name"),
    mimeType = MimeTypes.WebP,
    fileSize = 400_000,
)

internal fun aChatGifsState(
    items: List<ChatGif> = emptyList(),
    hiddenChatCount: Int = 0,
) = ChatGifsState(
    content = ChatGifsContent.Loaded(items.toImmutableList(), hasNext = false, isLoadingMore = false),
    hasEntries = items.isNotEmpty(),
    hiddenChatCount = hiddenChatCount,
    eventSink = {},
)

internal fun aDefaultExpressionPanelState(
    tab: ExpressionTab = ExpressionTab.Stickers,
    gifProviders: List<GifProviderDescription> = listOf(KlipyGifProvider.DESCRIPTION),
    stickerSections: List<StickerSection> = listOf(
        StickerSection(StickerSectionKind.Recent, listOf("cat", "dog", "wave").map { StickerTile(aStickerImage(it), null) }.toImmutableList()),
        StickerSection(StickerSectionKind.Favourites, listOf("love").map { StickerTile(aStickerImage(it), null) }.toImmutableList()),
        StickerSection(StickerSectionKind.Mine, listOf("me", "you", "us", "them", "hi").map { StickerTile(aStickerImage(it), "s$it") }.toImmutableList()),
        StickerSection(
            StickerSectionKind.Pack("m.room.image_pack", "", "Family", null),
            listOf("party", "cake").map { StickerTile(aStickerImage(it), null) }.toImmutableList(),
        ),
    ),
    gifCategories: List<GifCategory> = emptyList(),
    gifBrowse: GifBrowse = GifBrowse.Trending,
    gifContent: GifContent = GifContent.Loaded(
        items = listOf(aGifItem("a"), aGifItem("b", height = 280), aGifItem("c", width = 300), aGifItem("d"))
            .map { it.copy(provider = gifProviders.first()) }
            .toImmutableList(),
        hasNext = true,
        isLoadingMore = false,
    ),
    chatGifs: ChatGifsState = aChatGifsState(),
) = DefaultExpressionPanelState(
    isEnabled = true,
    isOpen = true,
    tab = tab,
    gifProviders = gifProviders.toImmutableList(),
    gifProvider = gifProviders.first(),
    stickerSearch = TextFieldState(),
    gifSearch = TextFieldState(),
    emojiPickerState = null,
    stickerSections = stickerSections.toImmutableList(),
    sendingStickerUrls = persistentSetOf(aStickerImage("dog").url),
    favouriteStickerUrls = persistentSetOf(aStickerImage("love").url),
    savedStickerUrls = persistentSetOf(),
    gifCategories = gifCategories.toImmutableList(),
    gifBrowse = gifBrowse,
    gifContent = gifContent,
    chatGifs = chatGifs,
    favouriteGifs = persistentSetOf(GifFavourite(id = "b", provider = gifProviders.first().id)),
    overlay = null,
    panelSink = {},
    eventSink = {},
)
