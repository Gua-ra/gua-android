/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.featureflag.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.core.meta.BuildType
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.test.core.aBuildMeta
import org.junit.Test

class StickersFeatureTest {
    @Test
    fun `stickers are enabled and GIF search is disabled by default in every build`() {
        BuildType.entries.forEach { buildType ->
            listOf("global.gua", "global.gua.dev").forEach { applicationId ->
                val buildMeta = aBuildMeta(buildType = buildType, applicationId = applicationId)
                assertThat(FeatureFlags.StickersAndGifs.defaultValue(buildMeta)).isTrue()
                assertThat(FeatureFlags.GifSearch.defaultValue(buildMeta)).isFalse()
            }
        }
    }
}
