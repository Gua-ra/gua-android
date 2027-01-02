/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StickerTabRowsTest {
    @Test
    fun `shows the tabs only when a section header and most of a sticker fit below them`() {
        assertThat(StickerTabRows.hasRoomForTabs(193.dp)).isTrue()
        assertThat(StickerTabRows.hasRoomForTabs(192.dp)).isFalse()
    }
}
