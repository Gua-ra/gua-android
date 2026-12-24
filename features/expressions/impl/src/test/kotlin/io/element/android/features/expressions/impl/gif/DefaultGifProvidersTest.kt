/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.gif.GifProviders
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.core.aBuildMeta
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultGifProvidersTest {
    private val requestedUrls = mutableListOf<String>()

    @Test
    fun `nothing is requested and there is no provider while GIF search is off`() = runTest {
        val featureFlagService = FakeFeatureFlagService(initialState = mapOf(FeatureFlags.GifSearch.key to false))
        val gifProviders = createGifProviders(featureFlagService = featureFlagService)
        gifProviders.preload()
        runCurrent()
        assertThat(requestedUrls).isEmpty()
        assertThat(gifProviders.ids()).isEmpty()

        featureFlagService.setFeatureEnabled(FeatureFlags.GifSearch, true)
        runCurrent()
        assertThat(requestedUrls).containsExactly("https://example.org/.well-known/matrix/client")
        assertThat(gifProviders.ids()).containsExactly("gua", "klipy").inOrder()

        featureFlagService.setFeatureEnabled(FeatureFlags.GifSearch, false)
        runCurrent()
        assertThat(gifProviders.ids()).isEmpty()
    }

    @Test
    fun `KLIPY waits until the homeserver was asked`() = runTest {
        val gifProviders = createGifProviders()
        runCurrent()
        assertThat(gifProviders.ids()).isEmpty()

        gifProviders.preload()
        runCurrent()
        assertThat(gifProviders.ids()).containsExactly("gua", "klipy").inOrder()
    }

    @Test
    fun `without a service, or with one that breaks a rule, KLIPY is the only provider`() = runTest {
        for (wellKnown in listOf("{}", aWellKnown(id = "klipy"))) {
            val gifProviders = createGifProviders(wellKnown = { Result.success(wellKnown) })
            gifProviders.preload()
            runCurrent()

            assertThat(gifProviders.ids()).containsExactly("klipy")
        }
    }

    @Test
    fun `without a key, or with a proxy that cannot be read, KLIPY is no provider`() = runTest {
        for (klipyConfig in listOf(KlipyConfig(apiKey = "", proxy = GifProxy.None), KlipyConfig(apiKey = "a-key", proxy = GifProxy.Invalid))) {
            val gifProviders = createGifProviders(klipyConfig = klipyConfig)
            gifProviders.preload()
            runCurrent()

            assertThat(gifProviders.ids()).containsExactly("gua")
        }
    }

    @Test
    fun `the homeserver is asked once, and again only after a failure`() = runTest {
        val answers = ArrayDeque(listOf(Result.failure(Exception("No network")), Result.success(aWellKnown())))
        val gifProviders = createGifProviders(wellKnown = answers::removeFirst)
        gifProviders.preload()
        runCurrent()
        assertThat(gifProviders.ids()).containsExactly("klipy")

        gifProviders.preload()
        gifProviders.preload()
        runCurrent()
        assertThat(gifProviders.ids()).containsExactly("gua", "klipy").inOrder()

        gifProviders.preload()
        runCurrent()
        assertThat(requestedUrls).hasSize(2)
    }

    @Test
    fun `only a debug build asks a homeserver on the same computer over http`() = runTest {
        for (isDebuggable in listOf(true, false)) {
            createGifProviders(serverName = "localhost:8008", isDebuggable = isDebuggable).preload()
        }
        createGifProviders(serverName = "example.org", isDebuggable = true).preload()
        runCurrent()

        assertThat(requestedUrls).containsExactly(
            "http://localhost:8008/.well-known/matrix/client",
            "https://localhost:8008/.well-known/matrix/client",
            "https://example.org/.well-known/matrix/client",
        )
    }

    private fun GifProviders.ids() = providers.value.map { it.description.id }

    private fun aWellKnown(id: String = "gua") = """
        {
          "global.gua.gif_service": {
            "v": 1,
            "id": "$id",
            "name": "Gua",
            "base_url": "https://gifs.example.org/v1/",
            "media_hosts": ["gifs.example.org"]
          }
        }
    """.trimIndent()

    private fun TestScope.createGifProviders(
        featureFlagService: FakeFeatureFlagService = FakeFeatureFlagService(initialState = mapOf(FeatureFlags.GifSearch.key to true)),
        serverName: String = "example.org",
        wellKnown: () -> Result<String> = { Result.success(aWellKnown()) },
        isDebuggable: Boolean = false,
        klipyConfig: KlipyConfig = KlipyConfig(apiKey = "a-key", proxy = GifProxy.None),
    ) = DefaultGifProviders(
        featureFlagService = featureFlagService,
        matrixClient = FakeMatrixClient(
            userIdServerNameLambda = { serverName },
            getUrlLambda = { url ->
                requestedUrls += url
                wellKnown().map { it.encodeToByteArray() }
            },
        ),
        httpClients = GifHttpClients(klipyConfig),
        dispatchers = testCoroutineDispatchers(),
        buildMeta = aBuildMeta(isDebuggable = isDebuggable),
        klipyConfig = klipyConfig,
        sessionCoroutineScope = backgroundScope,
    )
}
