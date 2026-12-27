/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.designsystem.chatbackground

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.shadow.ShadowContext
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.designsystem.theme.messageFromOtherBackground
import kotlin.math.min

/** The gray incoming bubble disappears into light wallpapers, so over one it is white and casts a shadow. */
data class IncomingBubbleStyle(
    val color: Color,
    val hasShadow: Boolean,
)

val IncomingBubbleShadow = Shadow(
    radius = 1.dp,
    color = Color.Black,
    offset = DpOffset(0.dp, 1.dp),
    alpha = 0.13f,
)

// Past this distance from a corner of up to 12 dp, the shadow of a straight edge no longer changes.
private val SHADOW_CORNER_SIZE = 18.dp
private val SHADOW_TILE_SIZE = 40.dp

/** The reply quote's usual white would match a white incoming bubble. */
val IncomingBubbleReplyColor: Color
    @Composable
    @ReadOnlyComposable
    get() = ElementTheme.colors.messageFromOtherBackground

val LocalIsInIncomingBubble = staticCompositionLocalOf { false }

/** White surfaces inside a bubble, such as a play button, would vanish in a white incoming bubble. */
val bubbleSurfaceColor: Color
    @Composable
    @ReadOnlyComposable
    get() = if (LocalIsInIncomingBubble.current && incomingBubbleStyle().hasShadow) IncomingBubbleReplyColor else ElementTheme.colors.bgCanvasDefault

@Composable
@ReadOnlyComposable
fun incomingBubbleStyle(): IncomingBubbleStyle {
    val isOverWallpaper = LocalChatBackgroundActive.current && ElementTheme.isLightTheme
    return IncomingBubbleStyle(
        color = if (isOverWallpaper) Color.White else ElementTheme.colors.messageFromOtherBackground,
        hasShadow = isOverWallpaper,
    )
}

/** For bubbles that draw nothing over their edges, such as the theme samples. */
fun Modifier.bubbleBackground(color: Color, shape: Shape, hasShadow: Boolean = false): Modifier {
    return incomingBubbleShadow(shape, hasShadow).background(color, shape)
}

/** Apply before the surface's clip, which would cut off the shadow. */
fun Modifier.incomingBubbleShadow(shape: Shape, hasShadow: Boolean): Modifier = if (hasShadow) {
    drawWithCache { onDrawBehind(incomingBubbleShadowDrawing(obtainShadowContext(), shape, avatarCutCenter = null, avatarCutRadius = 0f)) }
} else {
    this
}

/** No shadow shows inside the avatar cut at [avatarCutCenter], which is null when the bubble has no cut. */
fun incomingBubbleShadowDrawing(
    shadowContext: ShadowContext,
    shape: Shape,
    avatarCutCenter: Offset?,
    avatarCutRadius: Float,
): DrawScope.() -> Unit {
    val painter = shadowContext.createDropShadowPainter(shape, IncomingBubbleShadow)
    val avatarCut = avatarCutCenter?.let { Path().apply { addOval(Rect(center = it, radius = avatarCutRadius)) } }
    return {
        if (avatarCut == null) {
            drawStretchedShadow(painter)
        } else {
            clipPath(avatarCut, ClipOp.Difference) { drawStretchedShadow(painter) }
        }
    }
}

/** Compose makes and keeps one picture as large as the shape for each size, so a large bubble stretches the straight edges of a small one. */
private fun DrawScope.drawStretchedShadow(painter: Painter) {
    val tileLength = SHADOW_TILE_SIZE.roundToPx().toFloat()
    val tileSize = Size(min(size.width, tileLength), min(size.height, tileLength))
    val columns = shadowBands(size.width)
    val rows = shadowBands(size.height)
    for (column in columns) {
        for (row in rows) {
            withTransform({
                clipRect(left = column.start, top = row.start, right = column.end, bottom = row.end)
                translate(left = column.offset, top = row.offset)
                scale(scaleX = column.scale, scaleY = row.scale, pivot = Offset.Zero)
            }) {
                with(painter) { draw(tileSize) }
            }
        }
    }
}

private data class ShadowBand(val start: Float, val end: Float, val offset: Float, val scale: Float)

private fun DrawScope.shadowBands(length: Float): List<ShadowBand> {
    val tile = SHADOW_TILE_SIZE.roundToPx().toFloat()
    val corner = SHADOW_CORNER_SIZE.roundToPx().toFloat()
    if (length <= tile) return listOf(ShadowBand(start = -corner, end = length + corner, offset = 0f, scale = 1f))
    val stretch = (length - 2 * corner) / (tile - 2 * corner)
    return listOf(
        ShadowBand(start = -corner, end = corner, offset = 0f, scale = 1f),
        ShadowBand(start = corner, end = length - corner, offset = corner - corner * stretch, scale = stretch),
        ShadowBand(start = length - corner, end = length + corner, offset = length - tile, scale = 1f),
    )
}
