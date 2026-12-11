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
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.shadow.ShadowContext
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.designsystem.theme.messageFromOtherBackground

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
fun Modifier.incomingBubbleShadow(shape: Shape, hasShadow: Boolean): Modifier = if (hasShadow) dropShadow(shape, IncomingBubbleShadow) else this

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
            with(painter) { draw(size) }
        } else {
            clipPath(avatarCut, ClipOp.Difference) { with(painter) { draw(size) } }
        }
    }
}
