/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components.event

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StickerDisplaySizeTest {
    @Test
    fun `uses the size from the sticker info`() {
        assertThat(stickerDisplaySize(width = 128, height = 96)).isEqualTo(DpSize(128.dp, 96.dp))
    }

    @Test
    fun `scales a larger sticker down to fit 160 by 160 dp`() {
        assertThat(stickerDisplaySize(width = 256, height = 128)).isEqualTo(DpSize(160.dp, 80.dp))
        assertThat(stickerDisplaySize(width = 200, height = 400)).isEqualTo(DpSize(80.dp, 160.dp))
    }

    @Test
    fun `defaults to 160 by 160 dp when the size is missing or zero`() {
        assertThat(stickerDisplaySize(width = null, height = 100)).isEqualTo(DpSize(160.dp, 160.dp))
        assertThat(stickerDisplaySize(width = 0, height = 0)).isEqualTo(DpSize(160.dp, 160.dp))
    }
}
