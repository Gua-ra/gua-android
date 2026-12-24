/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.features.expressions.api.gif.GifProvider
import io.element.android.features.expressions.api.gif.GifProviders
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@SingleIn(SessionScope::class)
@ContributesBinding(SessionScope::class)
class DefaultGifProviders(
    featureFlagService: FeatureFlagService,
    klipyConfig: KlipyConfig,
    httpClients: GifHttpClients,
    dispatchers: CoroutineDispatchers,
    @SessionCoroutineScope sessionCoroutineScope: CoroutineScope,
) : GifProviders {
    private val klipyProvider = klipyConfig.takeIf { it.isAvailable }?.let { config ->
        KlipyGifProvider(config.apiKey, httpClients.clientFor(KlipyGifProvider.DESCRIPTION), dispatchers.io)
    }

    override val providers: StateFlow<List<GifProvider>> = featureFlagService.isFeatureEnabledFlow(FeatureFlags.GifSearch)
        .map { isGifSearchOn -> if (isGifSearchOn) listOfNotNull(klipyProvider) else emptyList() }
        .stateIn(sessionCoroutineScope, SharingStarted.Eagerly, emptyList())
}
