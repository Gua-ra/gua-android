/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.libraries.matrix.ui.chatbackground

import android.animation.ValueAnimator
import android.content.Context
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.designsystem.utils.LocalUiTestMode
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.mockk.coVerify
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowViewRootImpl
import java.lang.ref.WeakReference

@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveThumbnailsScreenTest : RobolectricTest() {
    private var thumbnails: LiveThumbnails? = null

    @After
    fun tearDown() = LiveWallpaperSession.reset()

    @Test
    fun `equidistant live tiles are ordered from the leading edge in both layout directions`() = runAndroidComposeUiTest<ComponentActivity> {
        var direction by mutableStateOf(LayoutDirection.Ltr)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) { Screen() }
        }
        runOnIdle { assertThat(thumbnails!!.artworksToAnimate).containsExactly(ChatArtwork.Silk, ChatArtwork.GlassDrops).inOrder() }
        direction = LayoutDirection.Rtl
        runOnIdle { assertThat(thumbnails!!.artworksToAnimate).containsExactly(ChatArtwork.Silk, ChatArtwork.GlassDrops).inOrder() }
    }

    @Test
    fun `tiles scrolled to less than half visible stop animating, and no tile starts during a scroll`() =
        runAndroidComposeUiTest<ComponentActivity> {
            setContent { Screen() }
            runOnIdle { assertThat(thumbnails!!.canStart).isTrue() }
            onNodeWithTag("viewport").performTouchInput {
                down(center)
                moveBy(Offset(0f, -viewConfiguration.touchSlop - 99.dp.toPx()))
            }
            runOnIdle {
                assertThat(thumbnails!!.canStart).isFalse()
                assertThat(thumbnails!!.artworksToAnimate).hasSize(2)
            }
            onNodeWithTag("viewport").performTouchInput { moveBy(Offset(0f, -2.dp.toPx())) }
            runOnIdle { assertThat(thumbnails!!.artworksToAnimate).isEmpty() }
            onNodeWithTag("viewport").performTouchInput { up() }
            runOnIdle { assertThat(thumbnails!!.canStart).isTrue() }
        }

    @Test
    fun `a tile scrolled out of a lazy row does not animate until it is visible again`() =
        runAndroidComposeUiTest<ComponentActivity> {
            val rowState = LazyListState()
            setContent {
                val tiles = rememberLiveThumbnails(isCovered = false, isScrolling = { rowState.isScrollInProgress })
                thumbnails = tiles
                LazyRow(Modifier.size(100.dp, 200.dp).liveThumbnailViewport(tiles), state = rowState) {
                    items(listOf(ChatArtwork.Silk, ChatArtwork.PalmCoast, ChatArtwork.PalmCoast)) { artwork ->
                        ChatBackgroundCanvas(ChatBackground.Art(artwork), modifier = Modifier.size(100.dp, 200.dp), thumbnails = tiles)
                    }
                }
            }
            repeat(2) {
                runOnIdle { assertThat(thumbnails!!.artworksToAnimate).containsExactly(ChatArtwork.Silk) }
                runOnIdle { rowState.dispatchRawDelta(130f) }
                runOnIdle { assertThat(thumbnails!!.artworksToAnimate).isEmpty() }
                runOnIdle { rowState.dispatchRawDelta(-130f) }
            }
        }

    @Test
    fun `thermal throttling and exceeded frame budgets stop the tiles, and a dialog pauses them`() =
        runAndroidComposeUiTest<ComponentActivity> {
            var isCovered by mutableStateOf(false)
            setContent { Screen(isCovered = isCovered) }
            fun assertStops(name: String, stop: () -> Unit) {
                runOnIdle { assertWithMessage(name).that(thumbnails!!.artworksToAnimate).hasSize(2) }
                stop()
                runOnIdle { assertWithMessage(name).that(thumbnails!!.artworksToAnimate).isEmpty() }
            }
            assertStops("wallpaper frame budget") { LiveWallpaperSession.isOverFrameBudget = true }
            LiveWallpaperSession.reset()
            assertStops("thumbnail frame budget") { LiveWallpaperSession.areThumbnailsOverFrameBudget = true }
            LiveWallpaperSession.reset()
            isCovered = true
            runOnIdle {
                assertThat(thumbnails!!.canStart).isFalse()
                assertThat(thumbnails!!.artworksToAnimate).hasSize(2)
            }
            isCovered = false
            val powerManager = shadowOf(activity!!.getSystemService(Context.POWER_SERVICE) as PowerManager)
            assertStops("thermal throttling") { powerManager.setCurrentThermalStatus(PowerManager.THERMAL_STATUS_MODERATE) }
            powerManager.setCurrentThermalStatus(PowerManager.THERMAL_STATUS_NONE)
        }

    @Test
    fun `the frame loop stops for a dialog, lost window focus, disabled animations or scrolling, and resumes afterwards`() =
        runAndroidComposeUiTest<ComponentActivity> {
            // Compose test rules cancel infinite animations while autoAdvance is true.
            mainClock.autoAdvance = false
            var isCovered by mutableStateOf(false)
            val scrollState = ScrollState(0)
            setContent { Screen(isCovered = isCovered, scrollState = scrollState) }
            awaitFirstFrame()
            assertThat(drawnFramesIn(millis = 1_000)).isAtLeast(14)
            val outOfView = with(density) { 250.dp.toPx() }
            listOf<Triple<String, () -> Unit, () -> Unit>>(
                Triple("dialog", { isCovered = true }, { isCovered = false }),
                Triple("lost window focus", { setWindowFocused(false) }, { setWindowFocused(true) }),
                Triple("disabled animations", { setAnimatorDurationScale(0f) }, { setAnimatorDurationScale(1f) }),
                Triple("scrolling", { scrollState.dispatchRawDelta(outOfView) }, { scrollState.dispatchRawDelta(-outOfView) }),
            ).forEach { (name, stop, goOn) ->
                stop()
                waitForIdle()
                // A frame may already be pending when the change is applied.
                mainClock.advanceTimeBy(100)
                assertWithMessage(name).that(drawnFramesIn(millis = 2_000)).isEqualTo(0)
                goOn()
                awaitFirstFrame()
                assertWithMessage(name).that(drawnFramesIn(millis = 1_000)).isAtLeast(14)
            }
        }

    @Test
    fun `exceeding the thumbnail frame budget does not stop the chat wallpaper`() = runAndroidComposeUiTest<ComponentActivity> {
        LiveWallpaperSession.areThumbnailsOverFrameBudget = true
        var motion: WallpaperMotion? = null
        setContent { motion = rememberWallpaperMotion(isCovered = false) }
        runOnIdle { assertThat(motion).isEqualTo(WallpaperMotion.Animating) }
    }

    @Test
    fun `live thumbnails are disabled in previews and UI tests`() = runAndroidComposeUiTest<ComponentActivity> {
        val inModes = mutableListOf<LiveThumbnails?>()
        setContent {
            listOf(LocalInspectionMode, LocalUiTestMode).forEach { mode ->
                CompositionLocalProvider(mode provides true) { inModes += rememberLiveThumbnails(isCovered = false, isScrolling = { false }) }
            }
        }
        runOnIdle { assertThat(inModes).containsExactly(null, null) }
    }

    @Config(sdk = [30])
    @Test
    fun `live thumbnails are disabled below Android 13`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent { Screen() }
        runOnIdle { assertThat(thumbnails).isNull() }
    }

    @Test
    fun `no shader is loaded when the test rule cancels infinite animations`() = runAndroidComposeUiTest<ComponentActivity> {
        mockkObject(LiveWallpaperShaders)
        try {
            setContent { Screen() }
            runOnIdle { assertThat(thumbnails!!.artworksToAnimate).hasSize(2) }
            mainClock.advanceTimeBy(1_000)
            waitForIdle()
            coVerify(exactly = 0) { LiveWallpaperShaders.get(any(), any()) }
        } finally {
            unmockkObject(LiveWallpaperShaders)
        }
    }

    @Composable
    private fun Screen(isCovered: Boolean = false, scrollState: ScrollState = rememberScrollState()) {
        val tiles = rememberLiveThumbnails(isCovered = isCovered, isScrolling = { scrollState.isScrollInProgress })
        thumbnails = tiles
        Column {
            Spacer(Modifier.height(50.dp))
            Column(Modifier.size(300.dp).testTag("viewport").liveThumbnailViewport(tiles).verticalScroll(scrollState)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(ChatArtwork.Silk, ChatArtwork.PalmCoast, ChatArtwork.GlassDrops).forEach { artwork ->
                        ChatBackgroundCanvas(ChatBackground.Art(artwork), modifier = Modifier.size(90.dp, 200.dp), thumbnails = tiles)
                    }
                }
                Spacer(Modifier.height(1_000.dp))
            }
        }
    }

    /** Shaders compile on another thread, in real time. */
    private fun AndroidComposeUiTest<ComponentActivity>.awaitFirstFrame() {
        val before = runOnIdle { thumbnails!!.drawnFrames }
        waitUntil(timeoutMillis = 10_000) {
            mainClock.advanceTimeByFrame()
            thumbnails!!.drawnFrames > before
        }
    }

    private fun AndroidComposeUiTest<ComponentActivity>.drawnFramesIn(millis: Long): Int {
        val before = runOnIdle { thumbnails!!.drawnFrames }
        mainClock.advanceTimeBy(millis)
        return runOnIdle { thumbnails!!.drawnFrames } - before
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setWindowFocused(isFocused: Boolean) {
        Shadow.extract<ShadowViewRootImpl>(activity!!.window.decorView.parent).callWindowFocusChanged(isFocused)
    }

    /** Also notifies the listeners, because Robolectric's implementation of the hidden ValueAnimator.setDurationScale does not. */
    private fun setAnimatorDurationScale(scale: Float) {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, scale)
        val listeners = ValueAnimator::class.java.getDeclaredField("sDurationScaleChangeListeners").apply { isAccessible = true }.get(null) as List<*>
        listeners.toList()
            .mapNotNull { (it as WeakReference<*>).get() }
            .filterIsInstance<ValueAnimator.DurationScaleChangeListener>()
            .forEach { it.onChanged(scale) }
    }
}
