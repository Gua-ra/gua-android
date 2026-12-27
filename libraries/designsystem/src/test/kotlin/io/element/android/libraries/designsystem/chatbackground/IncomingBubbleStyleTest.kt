/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.libraries.designsystem.chatbackground

import androidx.activity.ComponentActivity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.ShadowContext
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

private const val SPILL = 10
private const val BITMAP_WIDTH = 320
private const val BITMAP_HEIGHT = 240

@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IncomingBubbleStyleTest : RobolectricTest() {
    private val bubbleShape = RoundedCornerShape(topStart = 0.dp, topEnd = 12.dp, bottomEnd = 12.dp, bottomStart = 0.dp)

    @Test
    fun `bubbles of any size share one small shadow picture`() = runAndroidComposeUiTest<ComponentActivity> {
        val shadowContext = shadowContext()
        val pictureSizes = mutableSetOf<Size>()
        val shape = object : Shape {
            override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
                pictureSizes += size
                return bubbleShape.createOutline(size, layoutDirection, density)
            }
        }
        listOf(Size(300f, 100f), Size(200f, 90f), Size(600f, 20_000f)).forEach { bubbleSize ->
            drawBubble(bubbleSize, incomingBubbleShadowDrawing(shadowContext, shape, avatarCutCenter = null, avatarCutRadius = 0f))
        }
        assertThat(pictureSizes).containsExactly(Size(80f, 80f))
    }

    @Test
    fun `the shared picture gives the same shadow as one drawn at the bubble's own size`() = runAndroidComposeUiTest<ComponentActivity> {
        val shadowContext = shadowContext()
        listOf(Size(300f, 200f), Size(300f, 60f), Size(50f, 40f)).forEach { bubbleSize ->
            val ownPicture = shadowContext.createDropShadowPainter(bubbleShape, IncomingBubbleShadow)
            val expected = drawBubble(bubbleSize) { with(ownPicture) { draw(bubbleSize) } }
            val actual = drawBubble(bubbleSize, incomingBubbleShadowDrawing(shadowContext, bubbleShape, avatarCutCenter = null, avatarCutRadius = 0f))
            val pixels = (0 until BITMAP_WIDTH).flatMap { x -> (0 until BITMAP_HEIGHT).map { y -> x to y } }
            assertThat(pixels.maxOf { (x, y) -> expected[x, y].alpha }).isWithin(0.01f).of(IncomingBubbleShadow.alpha)
            assertThat(pixels.maxOf { (x, y) -> abs(expected[x, y].alpha - actual[x, y].alpha) }).isAtMost(2 / 255f)
        }
    }

    private fun AndroidComposeUiTest<ComponentActivity>.shadowContext(): ShadowContext {
        lateinit var shadowContext: ShadowContext
        setContent { shadowContext = LocalGraphicsContext.current.shadowContext }
        waitForIdle()
        return shadowContext
    }

    private fun drawBubble(bubbleSize: Size, drawShadow: DrawScope.() -> Unit): PixelMap {
        val bitmap = ImageBitmap(BITMAP_WIDTH, BITMAP_HEIGHT)
        CanvasDrawScope().draw(Density(2f), LayoutDirection.Ltr, Canvas(bitmap), bubbleSize) {
            translate(left = SPILL.toFloat(), top = SPILL.toFloat()) { drawShadow() }
        }
        return bitmap.toPixelMap()
    }
}
