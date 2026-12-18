/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import androidx.compose.ui.graphics.Canvas as ComposeCanvas

private const val TEST_SHADER = "test-plate.agsl"
internal const val LIGHT_PLATE = "test-plate-light.png"
internal const val DARK_PLATE = "test-plate-dark.png"

/** The light test plate's quadrants, then the colour of the whole dark one. */
internal val LIGHT_TOP_LEFT = Color.rgb(200, 40, 40)
internal val LIGHT_TOP_RIGHT = Color.rgb(40, 200, 40)
internal val LIGHT_BOTTOM_LEFT = Color.rgb(40, 40, 200)
internal val LIGHT_BOTTOM_RIGHT = Color.rgb(200, 200, 40)
internal val DARK = Color.rgb(90, 0, 90)

/**
 * A static artwork stands in, with a test shader and pictures of known colours. Its shader stays compiled for the other tests of the
 * session, so none of them may expect this artwork to have none.
 */
internal fun mockPlateArtwork(): ChatArtwork = ChatArtwork.Knit.also { artwork ->
    mockkObject(artwork)
    every { artwork.isLive } returns true
    every { artwork.hasPlate } returns true
    every { artwork.shaderFile } returns TEST_SHADER
    every { artwork.plateFile(isLight = true) } returns LIGHT_PLATE
    every { artwork.plateFile(isLight = false) } returns DARK_PLATE
}

internal fun unmockPlateArtwork(artwork: ChatArtwork) {
    unmockkObject(artwork)
    LiveWallpaperSession.reset()
}

internal fun withPlateArtwork(block: suspend TestScope.(ChatArtwork) -> Unit) = runTest {
    val artwork = mockPlateArtwork()
    try {
        block(artwork)
    } finally {
        unmockPlateArtwork(artwork)
    }
}

/** What the shader draws over [frame] on a canvas of [size]. */
internal fun LiveWallpaperShader.drawn(
    plate: LiveWallpaperPlate?,
    size: IntSize = IntSize(40, 80),
    frame: Rect = Rect(Offset.Zero, size.toSize()),
    time: Float = 0f,
    isDark: Boolean = false,
): Bitmap {
    val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, ComposeCanvas(Canvas(bitmap).allowingShaders()), size.toSize()) {
        drawLiveWallpaper(this@drawn, plate, frame, origin = Offset.Zero, time = time, pulse = 0f, tilt = Offset.Zero, isDark = isDark)
    }
    return bitmap
}

/** A canvas over a bitmap refuses a RuntimeShader unless this hidden switch is on. */
private fun Canvas.allowingShaders() = apply {
    Canvas::class.java.getMethod("setHwFeaturesInSwModeEnabled", Boolean::class.javaPrimitiveType).invoke(this, true)
}
