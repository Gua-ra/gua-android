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
import io.element.android.features.expressions.api.parseJsonObject
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.extensions.mapCatchingExceptions
import io.element.android.libraries.core.meta.BuildMeta
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.MatrixClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean

@SingleIn(SessionScope::class)
@ContributesBinding(SessionScope::class)
class DefaultGifProviders(
    private val featureFlagService: FeatureFlagService,
    private val matrixClient: MatrixClient,
    private val httpClients: GifHttpClients,
    private val dispatchers: CoroutineDispatchers,
    private val buildMeta: BuildMeta,
    klipyConfig: KlipyConfig,
    @SessionCoroutineScope private val sessionCoroutineScope: CoroutineScope,
) : GifProviders {
    private val klipyProvider = klipyConfig.takeIf { it.isAvailable }?.let { config ->
        KlipyGifProvider(config.apiKey, httpClients.clientFor(KlipyGifProvider.DESCRIPTION), dispatchers.io)
    }

    /** Null until the homeserver was asked, so that KLIPY does not take the place of the service that comes before it. */
    private val homeserverProviders = MutableStateFlow<List<GifProvider>?>(null)
    private val isPreloaded = AtomicBoolean(false)

    override val providers: StateFlow<List<GifProvider>> = combine(
        featureFlagService.isFeatureEnabledFlow(FeatureFlags.GifSearch),
        homeserverProviders,
    ) { isGifSearchOn, homeserverProviders ->
        if (isGifSearchOn && homeserverProviders != null) homeserverProviders + listOfNotNull(klipyProvider) else emptyList()
    }.stateIn(sessionCoroutineScope, SharingStarted.Eagerly, emptyList())

    override fun preload() {
        if (!isPreloaded.compareAndSet(false, true)) return
        sessionCoroutineScope.launch {
            featureFlagService.isFeatureEnabledFlow(FeatureFlags.GifSearch).first { isEnabled -> isEnabled }
            val service = readService().onFailure {
                Timber.w(it, "Could not read which GIF service the homeserver offers")
                isPreloaded.set(false)
            }
            homeserverProviders.value = listOfNotNull(
                service.getOrNull()?.let { GuaGifProvider(it, httpClients.clientFor(it.description), dispatchers.io) }
            )
        }
    }

    private suspend fun readService(): Result<GifService?> {
        val serverName = matrixClient.userIdServerName()
        val isLocal = "http://$serverName".toHttpUrlOrNull()?.host in GifServiceHostRule.LOCAL_HOSTS
        val scheme = if (buildMeta.isDebuggable && isLocal) "http" else "https"
        return matrixClient.getUrl("$scheme://$serverName/.well-known/matrix/client")
            .mapCatchingExceptions { GifServiceParser(allowsLocalHttp = buildMeta.isDebuggable).parse(parseJsonObject(it.decodeToString())) }
    }
}
