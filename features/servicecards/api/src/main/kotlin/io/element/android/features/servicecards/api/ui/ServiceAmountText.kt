/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.element.android.compound.theme.ElementTheme

/** An amount with its currency [symbol] small and raised. */
@Composable
fun ServiceAmountText(
    text: String,
    symbol: String?,
    modifier: Modifier = Modifier,
) {
    val symbolStart = symbol?.let { text.indexOf(it) } ?: -1
    val symbolStyle = SpanStyle(
        color = ServiceCardColors.secondaryText,
        fontSize = 0.45.em,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.em,
        baselineShift = BaselineShift(0.17f),
    )
    val style = ElementTheme.typography.fontHeadingXlBold.copy(letterSpacing = (-0.02).em)
    BasicText(
        text = buildAnnotatedString {
            append(text)
            if (symbol != null && symbolStart >= 0) {
                val symbolEnd = symbolStart + symbol.length
                addStyle(symbolStyle, symbolStart, symbolEnd)
                // A space of the amount's own size would look too wide beside the small symbol.
                val spaceStyle = SpanStyle(fontSize = 0.65.em, letterSpacing = 0.em)
                if (text.getOrNull(symbolStart - 1).isSpace()) addStyle(spaceStyle, symbolStart - 1, symbolStart)
                if (text.getOrNull(symbolEnd).isSpace()) addStyle(spaceStyle, symbolEnd, symbolEnd + 1)
            }
        },
        style = style.copy(color = ElementTheme.colors.textPrimary),
        // An amount in two lines, or without its end, would read as another one.
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = style.fontSize),
        modifier = modifier,
    )
}

private fun Char?.isSpace(): Boolean = this != null && (isWhitespace() || this == '\u00A0')
