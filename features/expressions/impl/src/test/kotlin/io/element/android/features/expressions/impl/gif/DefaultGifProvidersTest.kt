/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.gif.GifProvider
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultGifProvidersTest {
    @Test
    fun `KLIPY is a provider only while GIF search is on`() = runTest {
        val featureFlagService = FakeFeatureFlagService(initialState = mapOf(FeatureFlags.GifSearch.key to false))
        val gifProviders = createGifProviders(featureFlagService)
        runCurrent()
        assertThat(gifProviders.providers.value).isEmpty()

        featureFlagService.setFeatureEnabled(FeatureFlags.GifSearch, true)
        runCurrent()
        assertThat(gifProviders.providers.value.ids()).containsExactly("klipy")

        featureFlagService.setFeatureEnabled(FeatureFlags.GifSearch, false)
        runCurrent()
        assertThat(gifProviders.providers.value).isEmpty()
    }

    @Test
    fun `without a key, or with a proxy that cannot be read, KLIPY is no provider`() = runTest {
        val withoutKey = createGifProviders(klipyConfig = KlipyConfig(apiKey = "", proxy = GifProxy.None))
        val withUnreadableProxy = createGifProviders(klipyConfig = KlipyConfig(apiKey = "a-key", proxy = GifProxy.Invalid))
        runCurrent()

        assertThat(withoutKey.providers.value).isEmpty()
        assertThat(withUnreadableProxy.providers.value).isEmpty()
    }

    private fun List<GifProvider>.ids() = map { it.description.id }

    private fun TestScope.createGifProviders(
        featureFlagService: FakeFeatureFlagService = FakeFeatureFlagService(initialState = mapOf(FeatureFlags.GifSearch.key to true)),
        klipyConfig: KlipyConfig = KlipyConfig(apiKey = "a-key", proxy = GifProxy.None),
    ) = DefaultGifProviders(
        featureFlagService = featureFlagService,
        klipyConfig = klipyConfig,
        httpClients = GifHttpClients(klipyConfig),
        dispatchers = testCoroutineDispatchers(),
        sessionCoroutineScope = backgroundScope,
    )
}
