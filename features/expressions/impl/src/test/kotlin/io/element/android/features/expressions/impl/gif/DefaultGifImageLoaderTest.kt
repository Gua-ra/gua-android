/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.test.aGifProviderDescription
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.RuntimeEnvironment

class DefaultGifImageLoaderTest : RobolectricTest() {
    @Test
    fun `each provider keeps its previews to itself, and none of them on disk`() {
        val gifImageLoader = DefaultGifImageLoader(
            context = RuntimeEnvironment.getApplication(),
            httpClients = GifHttpClients(KlipyConfig(apiKey = "", proxy = GifProxy.None)),
        )

        val klipy = gifImageLoader.forProvider(aGifProviderDescription(id = "klipy"))
        val gua = gifImageLoader.forProvider(aGifProviderDescription(id = "gua"))

        assertThat(gua.memoryCache).isNotSameInstanceAs(klipy.memoryCache)
        assertThat(gifImageLoader.forProvider(aGifProviderDescription(id = "gua"))).isSameInstanceAs(gua)
        assertThat(klipy.diskCache).isNull()
        assertThat(gua.diskCache).isNull()
    }
}
