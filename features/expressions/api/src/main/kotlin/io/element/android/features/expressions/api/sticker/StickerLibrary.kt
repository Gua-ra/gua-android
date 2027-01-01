/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.api.sticker

data class StickerLibrary(
    val favourites: List<StickerImage>,
    val stickers: List<OwnSticker>,
) {
    fun isFavourite(url: String): Boolean = favourites.any { it.url == url }

    companion object {
        val EMPTY = StickerLibrary(favourites = emptyList(), stickers = emptyList())
    }
}

data class OwnSticker(
    val shortcode: String,
    val image: StickerImage,
    /** Epoch milliseconds. Null if the client that added the sticker did not set [StickerLibraryCodec.ADDED_KEY]. */
    val addedAt: Long?,
)

class StickerLimitReachedException : Exception("My stickers has reached the limit of ${StickerLibraryCodec.MAX_STICKERS} stickers")
