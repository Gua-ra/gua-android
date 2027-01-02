/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.designsystem.chatbackground

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import io.element.android.compound.annotations.CoreColorToken
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.SemanticColors
import io.element.android.compound.tokens.generated.internal.DarkColorTokens
import io.element.android.compound.tokens.generated.internal.LightColorTokens

/** True inside an own message bubble, false inside an incoming one, null anywhere else. */
val LocalMessageBubbleIsMine = staticCompositionLocalOf<Boolean?> { null }

/** Secondary text drawn straight on the message bubble around it, and textSecondary outside one. */
val bubbleSecondaryTextColor: Color
    @Composable
    @ReadOnlyComposable
    get() = ElementTheme.colors.bubbleSecondaryText(LocalMessageBubbleIsMine.current)

/**
 * gray900 drops under 4.5:1 on own bubbles, theme colours included, and on dark incoming ones, so text on those takes gray1100.
 * [isMine] is null for text that is not on a bubble.
 */
@OptIn(CoreColorToken::class)
fun SemanticColors.bubbleSecondaryText(isMine: Boolean?): Color = when {
    !needsStrongerBubbleText(isMine) -> textSecondary
    isLight -> LightColorTokens.colorGray1100
    else -> DarkColorTokens.colorGray1100
}

/** red900 has the same shortfall as gray900, so red1100 replaces it wherever [bubbleSecondaryText] takes gray1100. */
@OptIn(CoreColorToken::class)
fun SemanticColors.bubbleCriticalText(isMine: Boolean?): Color = when {
    !needsStrongerBubbleText(isMine) -> textCriticalPrimary
    isLight -> LightColorTokens.colorRed1100
    else -> DarkColorTokens.colorRed1100
}

private fun SemanticColors.needsStrongerBubbleText(isMine: Boolean?): Boolean = isMine != null && (isMine || !isLight)
