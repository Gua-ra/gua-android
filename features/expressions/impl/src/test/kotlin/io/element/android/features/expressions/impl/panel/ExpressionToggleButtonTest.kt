/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.expressions.impl.panel

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.features.expressions.impl.R
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

class ExpressionToggleButtonTest : RobolectricTest() {
    @Test
    fun `mentions GIFs in the accessibility label only when GIF search is enabled`() = runAndroidComposeUiTest<ComponentActivity> {
        var showsGifs by mutableStateOf(true)
        setContent { ExpressionToggleButton(isPanelOpen = false, showsGifs = showsGifs, onClick = {}) }
        onNodeWithContentDescription(activity!!.getString(R.string.gua_a11y_expressions_open)).assertExists()

        showsGifs = false

        onNodeWithContentDescription(activity!!.getString(R.string.gua_a11y_expressions_open_no_gifs)).assertExists()
        onNodeWithContentDescription(activity!!.getString(R.string.gua_a11y_expressions_open)).assertDoesNotExist()
    }

    @Test
    fun `uses the keyboard accessibility label when the panel is open`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent { ExpressionToggleButton(isPanelOpen = true, showsGifs = false, onClick = {}) }
        onNodeWithContentDescription(activity!!.getString(R.string.gua_a11y_expressions_keyboard)).assertExists()
    }
}
