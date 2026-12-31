/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.animation.ValueAnimator
import android.content.Context
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.designsystem.utils.LocalUiTestMode
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.After
import org.junit.Test
import org.robolectric.Shadows.shadowOf

@OptIn(ExperimentalTestApi::class)
class WallpaperMotionObserversTest : RobolectricTest() {
    private val powerManager = ApplicationProvider.getApplicationContext<Context>().getSystemService(PowerManager::class.java)

    @After
    fun tearDown() {
        setAnimatorDurationScale(1f)
        shadowOf(powerManager).setIsPowerSaveMode(false)
        shadowOf(powerManager).setCurrentThermalStatus(PowerManager.THERMAL_STATUS_NONE)
        LiveWallpaperSession.reset()
    }

    @Test
    fun `the wallpaper animates on a resumed screen that is not covered`() = runAndroidComposeUiTest<ComponentActivity> {
        var motion: WallpaperMotion? = null
        setContent { motion = rememberWallpaperMotion(isCovered = false) }
        runOnIdle { assertThat(motion).isEqualTo(WallpaperMotion.Animating) }
    }

    @Test
    fun `the wallpaper is paused while an overlay hides the screen`() = runAndroidComposeUiTest<ComponentActivity> {
        var isHidden by mutableStateOf(false)
        var motion: WallpaperMotion? = null
        setContent {
            CompositionLocalProvider(LocalLiveWallpaperHidden provides isHidden) {
                motion = rememberWallpaperMotion(isCovered = false)
            }
        }
        runOnIdle { assertThat(motion).isEqualTo(WallpaperMotion.Animating) }
        isHidden = true
        runOnIdle { assertThat(motion).isEqualTo(WallpaperMotion.Paused) }
        isHidden = false
        runOnIdle { assertThat(motion).isEqualTo(WallpaperMotion.Animating) }
    }

    @Test
    fun `a change to moderate thermal status shows the still`() = runAndroidComposeUiTest<ComponentActivity> {
        var motion: WallpaperMotion? = null
        var canAnimate: Boolean? = null
        setContent {
            motion = rememberWallpaperMotion(isCovered = false)
            canAnimate = rememberLiveWallpaperCanAnimate(ChatArtwork.GlassDrops)
        }
        runOnIdle { assertThat(canAnimate).isTrue() }
        shadowOf(powerManager).setCurrentThermalStatus(PowerManager.THERMAL_STATUS_MODERATE)
        runOnIdle {
            assertThat(motion).isEqualTo(WallpaperMotion.Still)
            assertThat(canAnimate).isFalse()
        }
    }

    @Test
    fun `live wallpapers are disabled in previews and UI tests`() = runAndroidComposeUiTest<ComponentActivity> {
        var inPreview: Boolean? = null
        var inUiTest: Boolean? = null
        setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                inPreview = rememberLiveWallpaperCanAnimate(ChatArtwork.GlassDrops)
            }
            CompositionLocalProvider(LocalUiTestMode provides true) {
                inUiTest = rememberLiveWallpaperCanAnimate(ChatArtwork.GlassDrops)
            }
        }
        runOnIdle {
            assertThat(inPreview).isFalse()
            assertThat(inUiTest).isFalse()
        }
    }

    @Test
    fun `a live wallpaper cannot animate in battery saver mode`() = runAndroidComposeUiTest<ComponentActivity> {
        shadowOf(powerManager).setIsPowerSaveMode(true)
        var canAnimate: Boolean? = null
        setContent { canAnimate = rememberLiveWallpaperCanAnimate(ChatArtwork.GlassDrops) }
        runOnIdle { assertThat(canAnimate).isFalse() }
    }

    @Test
    fun `a live wallpaper cannot animate when system animations are disabled`() = runAndroidComposeUiTest<ComponentActivity> {
        setAnimatorDurationScale(0f)
        var canAnimate: Boolean? = null
        setContent { canAnimate = rememberLiveWallpaperCanAnimate(ChatArtwork.GlassDrops) }
        runOnIdle { assertThat(canAnimate).isFalse() }
    }

    @Test
    fun `covering the screen pauses the wallpaper without disabling it`() = runAndroidComposeUiTest<ComponentActivity> {
        var motion: WallpaperMotion? = null
        var canAnimate: Boolean? = null
        setContent {
            motion = rememberWallpaperMotion(isCovered = true)
            canAnimate = rememberLiveWallpaperCanAnimate(ChatArtwork.GlassDrops)
        }
        runOnIdle {
            assertThat(motion).isEqualTo(WallpaperMotion.Paused)
            assertThat(canAnimate).isTrue()
        }
    }

    @Test
    fun `an artwork cannot animate after its shader fails`() = runAndroidComposeUiTest<ComponentActivity> {
        var glassDrops: Boolean? = null
        var silk: Boolean? = null
        var stillArtwork: Boolean? = null
        setContent {
            glassDrops = rememberLiveWallpaperCanAnimate(ChatArtwork.GlassDrops)
            silk = rememberLiveWallpaperCanAnimate(ChatArtwork.Silk)
            stillArtwork = rememberLiveWallpaperCanAnimate(ChatArtwork.PalmCoast)
        }
        runOnIdle {
            assertThat(glassDrops).isTrue()
            assertThat(silk).isTrue()
            assertThat(stillArtwork).isFalse()
        }
        assertThat(LiveWallpaperSession.reportUnavailable(ChatArtwork.GlassDrops)).isTrue()
        assertThat(LiveWallpaperSession.reportUnavailable(ChatArtwork.GlassDrops)).isFalse()
        runOnIdle {
            assertThat(glassDrops).isFalse()
            assertThat(silk).isTrue()
        }
    }

    // Hidden API, implemented by Robolectric.
    private fun setAnimatorDurationScale(scale: Float) {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, scale)
    }
}
