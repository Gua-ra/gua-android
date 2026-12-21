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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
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
    fun `a screen animates its live tiles in view, from its leading edge at the same distance`() = runAndroidComposeUiTest<ComponentActivity> {
        var direction by mutableStateOf(LayoutDirection.Ltr)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) { Screen() }
        }
        runOnIdle { assertThat(thumbnails!!.artworksToAnimate).containsExactly(ChatArtwork.Silk, ChatArtwork.GlassDrops).inOrder() }
        direction = LayoutDirection.Rtl
        runOnIdle { assertThat(thumbnails!!.artworksToAnimate).containsExactly(ChatArtwork.Silk, ChatArtwork.GlassDrops).inOrder() }
    }

    @Test
    fun `tiles that scroll under the top of the viewport stop counting, and nothing starts during the scroll`() =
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
    fun `a tile that a lazy row has scrolled out of view stops counting at once, and counts again when it comes back`() =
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
    fun `every still condition of the wallpaper policy and either slow flag stop the tiles, and a dialog pauses them`() =
        runAndroidComposeUiTest<ComponentActivity> {
            var isCovered by mutableStateOf(false)
            setContent { Screen(isCovered = isCovered) }
            fun assertStops(name: String, stop: () -> Unit) {
                runOnIdle { assertWithMessage(name).that(thumbnails!!.artworksToAnimate).hasSize(2) }
                stop()
                runOnIdle { assertWithMessage(name).that(thumbnails!!.artworksToAnimate).isEmpty() }
            }
            assertStops("the chat's flag") { LiveWallpaperSession.isOverFrameBudget = true }
            LiveWallpaperSession.reset()
            assertStops("the thumbnails' flag") { LiveWallpaperSession.areThumbnailsOverFrameBudget = true }
            LiveWallpaperSession.reset()
            isCovered = true
            runOnIdle {
                assertThat(thumbnails!!.canStart).isFalse()
                assertThat(thumbnails!!.artworksToAnimate).hasSize(2)
            }
            isCovered = false
            val powerManager = shadowOf(activity!!.getSystemService(Context.POWER_SERVICE) as PowerManager)
            assertStops("heat") { powerManager.setCurrentThermalStatus(PowerManager.THERMAL_STATUS_MODERATE) }
            powerManager.setCurrentThermalStatus(PowerManager.THERMAL_STATUS_NONE)
        }

    @Test
    fun `the loop draws the tiles in view until a dialog, a lost window focus, Remove animations or a scroll stops it, and goes on after each`() =
        runAndroidComposeUiTest<ComponentActivity> {
            // With a clock the test drives, the test harness runs the loop.
            mainClock.autoAdvance = false
            var isCovered by mutableStateOf(false)
            val scrollState = ScrollState(0)
            setContent { Screen(isCovered = isCovered, scrollState = scrollState) }
            awaitFirstFrame()
            assertThat(drawnFramesIn(millis = 1_000)).isAtLeast(14)
            val outOfView = with(density) { 250.dp.toPx() }
            listOf<Triple<String, () -> Unit, () -> Unit>>(
                Triple("a dialog", { isCovered = true }, { isCovered = false }),
                Triple("a lost window focus", { setWindowFocused(false) }, { setWindowFocused(true) }),
                Triple("Remove animations", { setAnimatorDurationScale(0f) }, { setAnimatorDurationScale(1f) }),
                Triple("a scroll", { scrollState.dispatchRawDelta(outOfView) }, { scrollState.dispatchRawDelta(-outOfView) }),
            ).forEach { (name, stop, goOn) ->
                stop()
                waitForIdle()
                // A frame can be on its way when the change lands.
                mainClock.advanceTimeBy(100)
                assertWithMessage(name).that(drawnFramesIn(millis = 2_000)).isEqualTo(0)
                goOn()
                awaitFirstFrame()
                assertWithMessage(name).that(drawnFramesIn(millis = 1_000)).isAtLeast(14)
            }
        }

    @Test
    fun `the thumbnails' slow flag leaves the chat's wallpaper moving`() = runAndroidComposeUiTest<ComponentActivity> {
        LiveWallpaperSession.areThumbnailsOverFrameBudget = true
        var motion: WallpaperMotion? = null
        setContent { motion = rememberWallpaperMotion(isCovered = false) }
        runOnIdle { assertThat(motion).isEqualTo(WallpaperMotion.Animating) }
    }

    @Test
    fun `previews and UI tests only have stills`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `below Android 13 there are only stills`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent { Screen() }
        runOnIdle { assertThat(thumbnails).isNull() }
    }

    @Test
    fun `a test that stops infinite animations never starts a tile`() = runAndroidComposeUiTest<ComponentActivity> {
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

    @Test
    fun `a tile draws at half its pixels, rounded up, and fills all of them`() = runAndroidComposeUiTest<ComponentActivity> {
        var drawnSize: Size? = null
        setContent {
            Box(Modifier.size(101.dp, 60.dp).testTag("tile").background(Color.Red).halfResolution().drawBehind {
                drawnSize = size
                drawRect(Color.Blue, size = Size(size.width / 2, size.height))
                drawRect(Color.Green, topLeft = Offset(size.width / 2, 0f))
            })
        }
        val tile = onNodeWithTag("tile").captureToImage().asAndroidBitmap()
        assertThat(drawnSize).isEqualTo(Size(51f, 30f))
        listOf(1 to 1, 1 to 58, 48 to 30).forEach { (x, y) -> assertWithMessage("$x, $y").that(tile.getPixel(x, y)).isEqualTo(Color.Blue.toArgb()) }
        listOf(52 to 30, 99 to 1, 99 to 58).forEach { (x, y) -> assertWithMessage("$x, $y").that(tile.getPixel(x, y)).isEqualTo(Color.Green.toArgb()) }
    }

    /** Two live tiles and a still one, of 200 dp, at the top of a viewport that scrolls under a bar. */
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

    /** As the system does when the notification shade or another window takes the focus. */
    private fun AndroidComposeUiTest<ComponentActivity>.setWindowFocused(isFocused: Boolean) {
        Shadow.extract<ShadowViewRootImpl>(activity!!.window.decorView.parent).callWindowFocusChanged(isFocused)
    }

    /** As the system does when Remove animations changes. Robolectric's hidden setDurationScale only sets the scale, so this tells the listeners. */
    private fun setAnimatorDurationScale(scale: Float) {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, scale)
        val listeners = ValueAnimator::class.java.getDeclaredField("sDurationScaleChangeListeners").apply { isAccessible = true }.get(null) as List<*>
        listeners.toList()
            .mapNotNull { (it as WeakReference<*>).get() }
            .filterIsInstance<ValueAnimator.DurationScaleChangeListener>()
            .forEach { it.onChanged(scale) }
    }
}
