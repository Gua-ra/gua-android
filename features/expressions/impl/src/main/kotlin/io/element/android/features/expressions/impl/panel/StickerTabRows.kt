/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal object StickerTabRows {
    private val TABS_HEIGHT = 48.dp
    private val SEARCH_FIELD_HEIGHT = 56.dp
    private val SECTION_HEADER_HEIGHT = 37.dp

    /** Enough height for most of a 72 dp sticker and the spacing above it. */
    private val MIN_STICKER_HEIGHT = 52.dp

    fun hasRoomForTabs(height: Dp): Boolean = height >= TABS_HEIGHT + SEARCH_FIELD_HEIGHT + SECTION_HEADER_HEIGHT + MIN_STICKER_HEIGHT
}
