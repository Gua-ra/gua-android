/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.mockk.every
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveWallpaperPlateTest : RobolectricTest() {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `a plate is decoded at its frame's size, never larger than the picture`() {
        assertThat(liveWallpaperPlateSize(Size(1151.6f, 2496.4f))).isEqualTo(IntSize(1152, 2496))
        assertThat(liveWallpaperPlateSize(Size(2048f, 4438.9f))).isEqualTo(IntSize(1290, 2796))
        assertThat(liveWallpaperPlateSize(Size(0f, 0f))).isEqualTo(IntSize(1, 1))
    }

    @Test
    fun `a tile's plate is decoded for the frame over half of the tile's pixels, in the tile's appearance`() = withPlateArtwork { artwork ->
        val bounds = mutableStateOf<IntRect?>(IntRect(10, 2_000, 10 + 252, 2_000 + 448))
        listOf(true, false).forEach { isLight ->
            val bitmap = loadLiveThumbnailRun(context, LiveThumbnailTile(artwork, isLight, bounds))!!.plate!!.bitmap
            assertThat(bitmap.width to bitmap.height).isEqualTo(126 to 273)
            assertThat(bitmap.getPixel(0, 0) == DARK).isEqualTo(!isLight)
        }
    }

    @Test
    fun `an artwork without a plate runs without one`() = runTest {
        val run = loadLiveThumbnailRun(context, LiveThumbnailTile(ChatArtwork.Silk, isLight = true, bounds = mutableStateOf(null)))
        assertThat(run!!.plate).isNull()
        assertThat(run.clock.time).isEqualTo(ChatArtwork.Silk.stillTime)
    }

    @Test
    fun `the shader reads the plate upright over the whole frame, with the picture's stored values`() = withPlateArtwork { artwork ->
        // The picture is tagged Display P3, so a conversion to the canvas's sRGB would change every value.
        val plate = loadLiveWallpaperPlate(context, artwork, isLight = true, frame = Size(40f, 80f))!!
        assertThat(plate.bitmap.colorSpace!!.isSrgb).isFalse()
        val drawn = LiveWallpaperShaders.get(context, artwork)!!.drawn(plate)
        assertThat(drawn.getPixel(4, 8)).isEqualTo(LIGHT_TOP_LEFT)
        assertThat(drawn.getPixel(35, 8)).isEqualTo(LIGHT_TOP_RIGHT)
        assertThat(drawn.getPixel(4, 71)).isEqualTo(LIGHT_BOTTOM_LEFT)
        assertThat(drawn.getPixel(35, 71)).isEqualTo(LIGHT_BOTTOM_RIGHT)
    }

    @Test
    fun `a plate of another size still covers the frame, also one that starts outside the canvas`() = withPlateArtwork { artwork ->
        val plate = loadLiveWallpaperPlate(context, artwork, isLight = true, frame = Size(20f, 40f))!!
        val drawn = LiveWallpaperShaders.get(context, artwork)!!.drawn(plate, frame = Rect(-40f, -80f, 40f, 80f))
        listOf(12 to 22, 35 to 22, 12 to 75, 35 to 75).forEach { (x, y) ->
            assertWithMessage("$x, $y").that(drawn.getPixel(x, y)).isEqualTo(LIGHT_BOTTOM_RIGHT)
        }
    }

    @Test
    fun `past its edge the plate repeats its last pixel, and between two pixels it blends them`() = withPlateArtwork { artwork ->
        val plate = loadLiveWallpaperPlate(context, artwork, isLight = true, frame = Size(4f, 8f))!!
        val shader = LiveWallpaperShaders.get(context, artwork)!!
        val shifted = shader.drawn(plate, time = 2f)
        assertThat(shifted.getPixel(4, 8)).isEqualTo(LIGHT_TOP_RIGHT)
        assertThat(shifted.getPixel(35, 71)).isEqualTo(LIGHT_BOTTOM_RIGHT)
        val between = shader.drawn(plate).getPixel(20, 8)
        assertThat(Color.red(between)).isIn(100..140)
        assertThat(Color.green(between)).isIn(100..140)
    }

    @Test
    fun `every artwork with a plate starts on its still, in both appearances`() = runTest {
        val size = IntSize(645, 1398)
        ChatArtwork.entries.filter { it.hasPlate }.forEach { artwork ->
            val shader = LiveWallpaperShaders.get(context, artwork)!!
            listOf(true, false).forEach { isLight ->
                val plate = loadLiveWallpaperPlate(context, artwork, isLight, frame = size.toSize())!!
                val drawn = shader.drawn(plate, size, time = artwork.stillTime, isDark = !isLight)
                val differences = drawn.differencesFrom(still(artwork, isLight, size))
                assertWithMessage("${artwork.id}, light: $isLight").that(differences.max()).isLessThan(3.0)
            }
        }
    }

    @Test
    fun `a plate that cannot be decoded makes the artwork unavailable`() = withPlateArtwork { artwork ->
        every { artwork.plateFile(isLight = true) } returns "missing.webp"
        assertThat(LiveWallpaperSession.isAvailable(artwork)).isTrue()
        assertThat(loadLiveWallpaperPlate(context, artwork, isLight = true, frame = Size(40f, 80f))).isNull()
        assertThat(LiveWallpaperSession.isAvailable(artwork)).isFalse()
    }

    private fun still(artwork: ChatArtwork, isLight: Boolean, size: IntSize): Bitmap {
        val source = ImageDecoder.createSource(context.assets, wallpaperAssetPath(artwork.file(isLight)))
        return ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
            decoder.setTargetSize(size.width, size.height)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
}

/** How far each block of the picture is from the same block of [other], in 8-bit steps of its mean colour. */
private fun Bitmap.differencesFrom(other: Bitmap, block: Int = 43): List<Double> {
    fun Bitmap.meanColour(x: Int, y: Int): List<Double> {
        val pixels = IntArray(block * block).also { getPixels(it, 0, block, x, y, block, block) }
        return listOf(Color::red, Color::green, Color::blue).map { channel -> pixels.sumOf { channel(it) } / pixels.size.toDouble() }
    }
    return (0..height - block step block).flatMap { y ->
        (0..width - block step block).map { x ->
            meanColour(x, y).zip(other.meanColour(x, y)).maxOf { (one, two) -> abs(one - two) }
        }
    }
}
