/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.compound.tokens.generated.SemanticColors
import io.element.android.compound.tokens.generated.compoundColorsDark
import io.element.android.compound.tokens.generated.compoundColorsLight
import io.element.android.libraries.chatbackground.api.ChatBubbleColor
import io.element.android.libraries.designsystem.chatbackground.bubbleCriticalText
import io.element.android.libraries.designsystem.chatbackground.bubbleSecondaryText
import io.element.android.libraries.designsystem.theme.messageFromMeBackground
import io.element.android.libraries.designsystem.theme.messageFromOtherBackground
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class BubbleTextContrastTest {
    @Test
    fun `secondary and critical text meet WCAG AA contrast on every bubble colour`() {
        for (colors in listOf(compoundColorsLight, compoundColorsDark)) {
            for ((isMine, bubbles) in bubbleColours(colors)) {
                for (bubble in bubbles) {
                    for (text in listOf(colors.bubbleSecondaryText(isMine), colors.bubbleCriticalText(isMine))) {
                        assertWithMessage("light=${colors.isLight} isMine=$isMine bubble=$bubble text=$text")
                            .that(contrast(text, bubble))
                            .isAtLeast(4.5f)
                    }
                }
            }
        }
    }

    @Test
    fun `text outside a bubble uses the default text colours`() {
        for (colors in listOf(compoundColorsLight, compoundColorsDark)) {
            assertThat(colors.bubbleSecondaryText(null)).isEqualTo(colors.textSecondary)
            assertThat(colors.bubbleCriticalText(null)).isEqualTo(colors.textCriticalPrimary)
        }
    }

    private fun bubbleColours(colors: SemanticColors): Map<Boolean, List<Color>> {
        val own = ChatBubbleColor.entries.map { Color(it.color(colors.isLight)) } + colors.messageFromMeBackground
        // White is the incoming bubble over a light wallpaper. bgCriticalSubtle is the bubble of media that failed validation.
        val incoming = listOfNotNull(colors.messageFromOtherBackground, Color.White.takeIf { colors.isLight })
        return mapOf(true to own + colors.bgCriticalSubtle, false to incoming + colors.bgCriticalSubtle)
    }

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }
}
