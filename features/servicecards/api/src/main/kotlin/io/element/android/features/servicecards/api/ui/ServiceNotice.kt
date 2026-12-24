/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.servicecards.api.card.CardIcon
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.Text

/** A coloured box for something to know or to do first. A [link] continues the text, and an [action] takes the whole width. */
@Composable
fun ServiceNotice(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    icon: CardIcon? = CardIcon.Info,
    isWarning: Boolean = false,
    link: (@Composable () -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val verticalPadding = if (isWarning) 12.dp else 11.dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isWarning) {
                    Modifier
                        .background(ServiceCardColors.progressBackground, ServiceCardBoxShape)
                        .border(1.dp, ServiceCardColors.progress, ServiceCardBoxShape)
                } else {
                    Modifier.background(ElementTheme.colors.bgSubtleSecondary, ServiceCardBoxShape)
                }
            )
            .padding(if (isWarning) 1.dp else 0.dp)
            .padding(start = 12.dp, end = 12.dp, top = verticalPadding, bottom = if (link == null) verticalPadding else 0.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (icon != null) {
                Icon(
                    imageVector = if (icon == CardIcon.Check) CompoundIcons.CheckCircle() else icon.vector(),
                    contentDescription = null,
                    tint = if (isWarning) ServiceCardColors.progress else ElementTheme.colors.iconSecondary,
                    modifier = Modifier.size(22.dp.scaledWithText()),
                )
            }
            Column {
                Text(
                    text = text,
                    style = ElementTheme.typography.fontBodyMdRegular.copy(lineBreak = LineBreak.Heading),
                    color = ElementTheme.colors.textPrimary,
                )
                link?.invoke()
            }
        }
        action?.invoke()
    }
}
