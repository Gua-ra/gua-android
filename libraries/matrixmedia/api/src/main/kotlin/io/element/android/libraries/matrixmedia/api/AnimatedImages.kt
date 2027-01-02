/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrixmedia.api

import android.content.Context
import androidx.compose.runtime.compositionLocalOf
import coil3.ImageLoader
import coil3.decode.BitmapFactoryDecoder
import coil3.decode.DecodeUtils
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.gif.isAnimatedHeif
import coil3.gif.isAnimatedWebP
import coil3.gif.isGif
import coil3.request.ImageRequest
import coil3.request.Options

/** The GIF autoplay setting, independent of the system animation scale. */
val LocalPlayGifsAutomatically = compositionLocalOf { true }

fun Context.animatedImageModel(data: Any, play: Boolean): Any = if (play) {
    data
} else {
    ImageRequest.Builder(this).data(data).firstFrameOnly().build()
}

fun ImageRequest.Builder.firstFrameOnly(): ImageRequest.Builder = this
    .decoderFactory(FirstFrameDecoderFactory)
    .memoryCacheKeyExtra("frame", "first")

/**
 * Decodes only the first frame of animated formats. Returns null for other formats, which fall back to Coil's registered decoders.
 * Must be a singleton, because Coil reloads the image when the decoder factory of a request changes.
 */
object FirstFrameDecoderFactory : Decoder.Factory {
    private val bitmapFactoryDecoderFactory = BitmapFactoryDecoder.Factory()

    override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
        val source = result.source.source()
        val isAnimated = DecodeUtils.isGif(source) || DecodeUtils.isAnimatedWebP(source) || DecodeUtils.isAnimatedHeif(source)
        return if (isAnimated) bitmapFactoryDecoderFactory.create(result, options, imageLoader) else null
    }
}
