/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.os.PowerManager
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WallpaperMotionPolicyTest {
    private val animating = WallpaperMotionPolicy(
        isOnScreen = true,
        isCovered = false,
        animationsEnabled = true,
        isPowerSaveMode = false,
        isThermalThrottled = false,
        isOverFrameBudget = false,
    )

    @Test
    fun `a visible chat that is not covered animates`() {
        assertThat(animating.motion).isEqualTo(WallpaperMotion.Animating)
    }

    @Test
    fun `a chat that is not on screen pauses`() {
        assertThat(animating.copy(isOnScreen = false).motion).isEqualTo(WallpaperMotion.Paused)
    }

    @Test
    fun `a covered chat pauses`() {
        assertThat(animating.copy(isCovered = true).motion).isEqualTo(WallpaperMotion.Paused)
    }

    @Test
    fun `disabled system animations show the still`() {
        assertThat(animating.copy(animationsEnabled = false).motion).isEqualTo(WallpaperMotion.Still)
    }

    @Test
    fun `battery saver shows the still`() {
        assertThat(animating.copy(isPowerSaveMode = true).motion).isEqualTo(WallpaperMotion.Still)
    }

    @Test
    fun `a thermal status of moderate or higher is treated as throttling`() {
        assertThat(isThermalThrottling(PowerManager.THERMAL_STATUS_NONE)).isFalse()
        assertThat(isThermalThrottling(PowerManager.THERMAL_STATUS_LIGHT)).isFalse()
        listOf(
            PowerManager.THERMAL_STATUS_MODERATE,
            PowerManager.THERMAL_STATUS_SEVERE,
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN,
        ).forEach { status ->
            assertThat(isThermalThrottling(status)).isTrue()
        }
    }

    @Test
    fun `a thermally throttled device shows the still`() {
        assertThat(animating.copy(isThermalThrottled = true).motion).isEqualTo(WallpaperMotion.Still)
    }

    @Test
    fun `an exceeded frame budget shows the still`() {
        assertThat(animating.copy(isOverFrameBudget = true).motion).isEqualTo(WallpaperMotion.Still)
    }

    @Test
    fun `the still takes precedence over a pause`() {
        val policy = animating.copy(isOnScreen = false, isCovered = true, isPowerSaveMode = true)
        assertThat(policy.motion).isEqualTo(WallpaperMotion.Still)
    }

    @Test
    fun `the still is shown whenever the live view may not fully cover it`() {
        assertThat(liveArtShowsStill(WallpaperMotion.Animating, hasDrawn = false)).isTrue()
        assertThat(liveArtShowsStill(WallpaperMotion.Paused, hasDrawn = false)).isTrue()
        assertThat(liveArtShowsStill(WallpaperMotion.Animating, hasDrawn = true)).isFalse()
        assertThat(liveArtShowsStill(WallpaperMotion.Paused, hasDrawn = true)).isFalse()
        assertThat(liveArtShowsStill(WallpaperMotion.Still, hasDrawn = true)).isTrue()
        assertThat(liveArtShowsStill(WallpaperMotion.Animating, hasDrawn = true, isNearRestart = true)).isTrue()
        assertThat(liveArtShowsStill(WallpaperMotion.Animating, hasDrawn = true, isFading = true)).isTrue()
    }
}
