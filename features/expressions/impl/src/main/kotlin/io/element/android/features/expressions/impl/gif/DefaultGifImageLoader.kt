/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import android.content.Context
import android.os.Build
import coil3.ImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.features.expressions.api.gif.GifImageLoader
import io.element.android.features.expressions.api.gif.GifProviderDescription
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.di.annotations.ApplicationContext
import java.util.concurrent.ConcurrentHashMap

@SingleIn(SessionScope::class)
@ContributesBinding(SessionScope::class)
class DefaultGifImageLoader(
    @ApplicationContext private val context: Context,
    private val httpClients: GifHttpClients,
) : GifImageLoader {
    // A loader answers from its memory cache without asking the client, so two providers never share one.
    private val imageLoaders = ConcurrentHashMap<GifProviderDescription, ImageLoader>()

    override fun forProvider(provider: GifProviderDescription): ImageLoader = imageLoaders.getOrPut(provider) {
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { httpClients.clientFor(provider).okHttpClient }))
                // Below API 28 an animated WebP shows its first frame.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            // Coil's default disk cache belongs to the whole app, whatever the provider or account.
            .diskCache(null)
            .build()
    }
}
