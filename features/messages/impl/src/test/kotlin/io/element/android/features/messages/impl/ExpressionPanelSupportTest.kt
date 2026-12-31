/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl

import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ExpressionPanelSupportTest {
    @Test
    fun `reserves the top bar height only when the keyboard is open`() {
        assertThat(topBarHeightWithPanel(layoutHeight = 838.dp, heightAbovePanel = 60.dp, keyboardHeight = 0.dp)).isEqualTo(0.dp)
        assertThat(topBarHeightWithPanel(layoutHeight = 562.dp, heightAbovePanel = 60.dp, keyboardHeight = 300.dp)).isEqualTo(64.dp)
    }

    @Test
    fun `matches the top bar height to the keyboard height while the keyboard opens`() {
        assertThat(topBarHeightWithPanel(layoutHeight = 830.dp, heightAbovePanel = 60.dp, keyboardHeight = 32.dp)).isEqualTo(32.dp)
    }

    @Test
    fun `reduces the top bar height to keep the search field visible`() {
        assertThat(topBarHeightWithPanel(layoutHeight = 240.dp, heightAbovePanel = 60.dp, keyboardHeight = 200.dp)).isEqualTo(44.dp)
        assertThat(topBarHeightWithPanel(layoutHeight = 180.dp, heightAbovePanel = 60.dp, keyboardHeight = 200.dp)).isEqualTo(0.dp)
    }

    @Test
    fun `hides the top bar to keep the search field visible below a composer banner`() {
        assertThat(topBarHeightWithPanel(layoutHeight = 328.dp, heightAbovePanel = 207.dp, keyboardHeight = 260.dp)).isEqualTo(0.dp)
    }
}
