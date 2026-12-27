/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Which of the rows around the stickers stay while the search has the keyboard. The shortcuts never do. */
internal object StickerTabRows {
    private val TABS_HEIGHT = 48.dp
    private val SEARCH_FIELD_HEIGHT = 56.dp
    private val SECTION_HEADER_HEIGHT = 37.dp

    /** Most of a sticker, which is 72 dp high, and the space above it. */
    private val MIN_STICKER_HEIGHT = 52.dp

    /**
     * Whether a section's header and most of its first stickers still show above the keyboard with the tabs on top.
     * The height is the one of the panel without its grabber.
     */
    fun hasRoomForTabs(height: Dp): Boolean = height >= TABS_HEIGHT + SEARCH_FIELD_HEIGHT + SECTION_HEADER_HEIGHT + MIN_STICKER_HEIGHT
}
