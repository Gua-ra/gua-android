/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.di

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Provides
import io.element.android.features.expressions.impl.BuildConfig
import io.element.android.features.expressions.impl.gif.GifProxy
import io.element.android.features.expressions.impl.gif.KlipyConfig

@BindingContainer
@ContributesTo(AppScope::class)
object GifBindingContainer {
    @Provides
    fun provideKlipyConfig(): KlipyConfig = KlipyConfig(
        apiKey = BuildConfig.KLIPY_API_KEY,
        proxy = GifProxy.parse(BuildConfig.GIF_PROXY_HOST),
    )
}
