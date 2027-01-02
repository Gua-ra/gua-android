/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.graphics.BitmapFactory
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.UnitPoint
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveWallpaperShadersTest : RobolectricTest() {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `every live artwork's shader compiles once and takes every uniform`() = runTest {
        ChatArtwork.entries.filter { it.isLive }.forEach { artwork ->
            val shader = LiveWallpaperShaders.get(context, artwork)
            assertWithMessage(artwork.id).that(shader).isNotNull()
            LIVE_WALLPAPER_UNIFORMS.forEach { (name, size) ->
                shader!!.runtimeShader.setFloatUniform(name, FloatArray(size))
            }
            assertWithMessage(artwork.id).that(LiveWallpaperShaders.get(context, artwork)).isSameInstanceAs(shader)
        }
    }

    @Test
    fun `a static artwork has no shader`() = runTest {
        assertThat(LiveWallpaperShaders.get(context, ChatArtwork.PalmCoast)).isNull()
    }

    @Test
    fun `shaders compile one at a time`() = runBlocking {
        // Not found, so they never reach the shaders the session keeps.
        val artworks = listOf(ChatArtwork.Azulejo, ChatArtwork.Paper)
        val compiling = AtomicInteger()
        val mostAtOnce = AtomicInteger()
        val slowAssets = object : ContextWrapper(context) {
            override fun getAssets(): AssetManager {
                mostAtOnce.accumulateAndGet(compiling.incrementAndGet(), ::maxOf)
                Thread.sleep(50)
                compiling.decrementAndGet()
                return super.getAssets()
            }
        }
        artworks.forEach { mockkObject(it) }
        try {
            artworks.forEach { every { it.shaderFile } returns "missing.agsl" }
            val shaders = artworks.map { async(Dispatchers.Default) { LiveWallpaperShaders.get(slowAssets, it) } }.awaitAll()
            assertThat(shaders).containsExactly(null, null)
            assertThat(mostAtOnce.get()).isEqualTo(1)
            assertThat(artworks.none(LiveWallpaperSession::isAvailable)).isTrue()
        } finally {
            artworks.forEach { unmockkObject(it) }
            LiveWallpaperSession.reset()
        }
    }

    @Test
    fun `every live still has the frame the shader draws over`() {
        ChatArtwork.entries.filter { it.isLive }.flatMap { listOf(it.lightFile, it.darkFile) }.forEach { file ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.assets.open("${ChatArtwork.ASSETS_FOLDER}/$file").use { BitmapFactory.decodeStream(it, null, bounds) }
            assertWithMessage(file).that(bounds.outWidth.toFloat() to bounds.outHeight.toFloat()).isEqualTo(LIVE_STILL_WIDTH to LIVE_STILL_HEIGHT)
        }
    }

    @Test
    fun `the shader's frame covers the view and is cropped around the anchor like the still`() {
        assertFrame(liveWallpaperFrame(Size(1000f, 2796f), UnitPoint(0.5f, 0.5f)), Rect(-145f, 0f, 1145f, 2796f))
        assertFrame(liveWallpaperFrame(Size(1000f, 2796f), UnitPoint(1f, 0f)), Rect(-290f, 0f, 1000f, 2796f))
        assertFrame(liveWallpaperFrame(Size(645f, 1000f), UnitPoint(0.5f, 0.08f)), Rect(0f, -31.84f, 645f, 1366.16f))
        assertFrame(liveWallpaperFrame(Size(645f, 1398f), UnitPoint(0.5f, 0f)), Rect(0f, 0f, 645f, 1398f))
    }

    @Test
    fun `the shader's frame lands where the still's crop does`() {
        val view = IntSize(1080, 2050)
        ChatArtwork.entries.filter { it.isLive }.forEach { artwork ->
            val frame = liveWallpaperFrame(view.toSize(), artwork.anchor)
            val stillSize = IntSize(frame.width.roundToInt(), frame.height.roundToInt())
            val stillOffset = chatBackgroundAlignment(artwork.anchor).align(stillSize, view, LayoutDirection.Ltr)
            assertWithMessage(artwork.id).that(frame.left).isWithin(1f).of(stillOffset.x.toFloat())
            assertWithMessage(artwork.id).that(frame.top).isWithin(1f).of(stillOffset.y.toFloat())
        }
    }

    @Test
    fun `with tilt parallax the shader's frame lands where the overscanned still's crop does`() {
        val view = IntSize(1080, 2050)
        val shift = wallpaperParallaxShift(view.width.toDouble(), view.height.toDouble()).roundToInt()
        val overscanned = IntSize(view.width + 2 * shift, view.height + 2 * shift)
        ChatArtwork.entries.filter { it.isLive }.forEach { artwork ->
            val frame = liveWallpaperFrame(view.toSize(), artwork.anchor, shift.toFloat())
            val stillSize = IntSize(frame.width.roundToInt(), frame.height.roundToInt())
            val stillOffset = chatBackgroundAlignment(artwork.anchor).align(stillSize, overscanned, LayoutDirection.Ltr)
            assertWithMessage(artwork.id).that(frame.left).isWithin(1f).of(stillOffset.x.toFloat() - shift)
            assertWithMessage(artwork.id).that(frame.top).isWithin(1f).of(stillOffset.y.toFloat() - shift)
            assertWithMessage(artwork.id).that(frame.left).isAtMost(0.01f - shift)
            assertWithMessage(artwork.id).that(frame.top).isAtMost(0.01f - shift)
            assertWithMessage(artwork.id).that(frame.right).isAtLeast(view.width + shift - 0.01f)
            assertWithMessage(artwork.id).that(frame.bottom).isAtLeast(view.height + shift - 0.01f)
        }
    }

    private fun assertFrame(actual: Rect, expected: Rect) {
        listOf(actual.left to expected.left, actual.top to expected.top, actual.right to expected.right, actual.bottom to expected.bottom)
            .forEach { (value, expectedValue) -> assertWithMessage("$actual").that(value).isWithin(0.01f).of(expectedValue) }
    }
}
