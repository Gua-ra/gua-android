/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.element.android.features.expressions.api.gif.GifProviderDescription
import io.element.android.libraries.di.SessionScope
import java.util.concurrent.ConcurrentHashMap

/** One client for each provider, which reaches that provider's hosts and no others. */
@SingleIn(SessionScope::class)
@Inject
class GifHttpClients(
    private val klipyConfig: KlipyConfig,
) {
    private val clients = ConcurrentHashMap<GifProviderDescription, GifHttpClient>()

    fun clientFor(provider: GifProviderDescription): GifHttpClient = clients.getOrPut(provider) {
        // The proxy forwards to KLIPY's hosts alone, so any other provider would fail behind it.
        val proxy = if (provider == KlipyGifProvider.DESCRIPTION) klipyConfig.proxy else GifProxy.None
        GifHttpClient.create(proxy, provider.hosts)
    }
}
