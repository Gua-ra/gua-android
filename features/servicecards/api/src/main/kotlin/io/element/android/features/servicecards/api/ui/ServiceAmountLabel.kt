/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.toUpperCase
import androidx.compose.ui.unit.em
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.designsystem.theme.components.Text

/** The small capitals above an amount. */
@Composable
fun ServiceAmountLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        // In the card's language, whose capitals can differ from the phone's, as the dotted I in Turkish.
        text = text.toUpperCase(LocalServiceLocale.current?.let { Locale(it.languageTag) } ?: Locale.current),
        style = ElementTheme.typography.fontBodySmMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.05.em),
        color = ServiceCardColors.secondaryText,
        // Capitals could be spelled out letter by letter.
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(text) },
    )
}
