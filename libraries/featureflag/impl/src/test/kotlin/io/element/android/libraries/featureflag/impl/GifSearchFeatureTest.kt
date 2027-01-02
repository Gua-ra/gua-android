/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.featureflag.impl

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.core.meta.BuildType
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.test.core.aBuildMeta
import kotlinx.coroutines.test.runTest
import org.junit.Test

class GifSearchFeatureTest {
    @Test
    fun `GIF search is disabled by default in every build`() {
        BuildType.entries.forEach { buildType ->
            listOf("global.gua", "global.gua.dev").forEach { applicationId ->
                val buildMeta = aBuildMeta(buildType = buildType, applicationId = applicationId)
                assertThat(FeatureFlags.GifSearch.defaultValue(buildMeta)).isFalse()
            }
        }
    }

    @Test
    fun `GIF search can be enabled from the developer settings`() = runTest {
        val buildMeta = aBuildMeta(buildType = BuildType.RELEASE, applicationId = "global.gua.dev")
        val service = DefaultFeatureFlagService(
            providers = setOf(FakeMutableFeatureFlagProvider(priority = 0, buildMeta = buildMeta)),
            buildMeta = buildMeta,
            featuresProviders = setOf(DefaultFeaturesProvider()),
        )
        assertThat(service.getAvailableFeatures()).contains(FeatureFlags.GifSearch)
        service.isFeatureEnabledFlow(FeatureFlags.GifSearch).test {
            assertThat(awaitItem()).isFalse()
            service.setFeatureEnabled(FeatureFlags.GifSearch, true)
            assertThat(awaitItem()).isTrue()
        }
    }
}
