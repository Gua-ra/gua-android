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

/** Null outside bubbles. */
val LocalMessageBubbleIsMine = staticCompositionLocalOf<Boolean?> { null }

val bubbleSecondaryTextColor: Color
    @Composable
    @ReadOnlyComposable
    get() = ElementTheme.colors.bubbleSecondaryText(LocalMessageBubbleIsMine.current)

/** gray900 has a contrast ratio below 4.5:1 on outgoing bubbles and on dark incoming bubbles. [isMine] is null outside bubbles. */
@OptIn(CoreColorToken::class)
fun SemanticColors.bubbleSecondaryText(isMine: Boolean?): Color = when {
    !needsStrongerBubbleText(isMine) -> textSecondary
    isLight -> LightColorTokens.colorGray1100
    else -> DarkColorTokens.colorGray1100
}

/** red900 has a contrast ratio below 4.5:1 on the same bubbles as gray900. */
@OptIn(CoreColorToken::class)
fun SemanticColors.bubbleCriticalText(isMine: Boolean?): Color = when {
    !needsStrongerBubbleText(isMine) -> textCriticalPrimary
    isLight -> LightColorTokens.colorRed1100
    else -> DarkColorTokens.colorRed1100
}

private fun SemanticColors.needsStrongerBubbleText(isMine: Boolean?): Boolean = isMine != null && (isMine || !isLight)
