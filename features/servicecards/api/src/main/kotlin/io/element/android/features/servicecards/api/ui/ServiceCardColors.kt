/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import io.element.android.compound.theme.ElementTheme

/** The colours of the box and of what stands in it. Around the box only the lines beside the title use one of them. */
object ServiceCardColors {
    val box: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFFE8F0F8, dark = 0xFF1B2833)

    val boxBorder: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFFA6ADB7, dark = 0xFF4F6273)

    val divider: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFFC9D3DE, dark = 0xFF3B4F61)

    val secondaryText: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFF4C5158, dark = 0xFFA3AAB4)

    val track: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFFFFFFFF, dark = 0xFF15222E)

    val trackBorder: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFF818A95, dark = 0xFF808994)

    /** The number of a step that is not the current one, on [box]. */
    val stepNumber: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFF0B5490, dark = 0xFF7FC4FF)

    val attention: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFFA81414, dark = 0xFFFF8A8A)

    val attentionBackground: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFFFDECEC, dark = 0xFF2C1A1A)

    val progress: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFF803F00, dark = 0xFFDB9F00)

    val progressBackground: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFFFFF2C1, dark = 0xFF2B2413)

    val positive: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFF005C45, dark = 0xFF1FC090)

    val positiveBackground: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFFF1FBF6, dark = 0xFF12302A)

    val positiveIcon: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFF007A61, dark = 0xFF129A78)

    val error: Color
        @Composable @ReadOnlyComposable
        get() = pick(light = 0xFFD51928, dark = 0xFFFF877C)

    @Composable
    @ReadOnlyComposable
    private fun pick(light: Long, dark: Long): Color = Color(if (ElementTheme.isLightTheme) light else dark)
}
