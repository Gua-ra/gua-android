/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.servicecards.api.card.CardIcon

internal val ServiceCardBoxShape = RoundedCornerShape(10.dp)

/** The box that holds an amount and what belongs to it. */
@Composable
fun Modifier.serviceCardBox(): Modifier = this
    .background(ServiceCardColors.box, ServiceCardBoxShape)
    .border(1.dp, ServiceCardColors.boxBorder, ServiceCardBoxShape)

@Composable
fun CardIcon.vector(): ImageVector = when (this) {
    CardIcon.Bell -> CompoundIcons.Notifications()
    CardIcon.Receipt -> CompoundIcons.Document()
    CardIcon.Check -> CompoundIcons.CheckCircleSolid()
    CardIcon.Info -> CompoundIcons.Info()
}

/** A size that follows the text beside it. */
@Composable
fun Dp.scaledWithText(): Dp = with(LocalDensity.current) { value.sp.toDp() }
