/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/** The label at the start and the value at the end of one line, or the value below when both do not fit. */
@Composable
fun LabelValueRow(
    label: @Composable () -> Unit,
    value: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    stackedValueAtStart: Boolean = false,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
) {
    Layout(contents = listOf(label, value), modifier = modifier) { (labels, values), constraints ->
        val gap = 10.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val labelMeasurable = labels.firstOrNull()
        val valuePlaceable = values.firstOrNull()?.measure(loose)
        val valueWidth = valuePlaceable?.width ?: 0
        val labelWidth = labelMeasurable?.maxIntrinsicWidth(Constraints.Infinity) ?: 0
        val isStacked = valueWidth > 0 && labelWidth > 0 && labelWidth + gap + valueWidth > constraints.maxWidth
        val labelPlaceable = labelMeasurable?.measure(loose)
        val labelHeight = labelPlaceable?.height ?: 0
        val valueHeight = valuePlaceable?.height ?: 0
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else labelWidth + gap + valueWidth
        val height = if (isStacked) labelHeight + valueHeight else maxOf(labelHeight, valueHeight)
        layout(width, height.coerceAtLeast(constraints.minHeight)) {
            labelPlaceable?.placeRelative(0, if (isStacked) 0 else verticalAlignment.align(labelHeight, height))
            valuePlaceable?.placeRelative(
                x = if (isStacked && stackedValueAtStart) 0 else width - valueWidth,
                y = if (isStacked) labelHeight else verticalAlignment.align(valueHeight, height),
            )
        }
    }
}
