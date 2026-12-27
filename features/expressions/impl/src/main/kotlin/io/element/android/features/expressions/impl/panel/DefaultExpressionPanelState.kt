/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.compose.foundation.text.input.TextFieldState
import io.element.android.features.expressions.api.gif.GifCategory
import io.element.android.features.expressions.api.gif.GifFavourite
import io.element.android.features.expressions.api.gif.GifProviderDescription
import io.element.android.features.expressions.api.panel.ExpressionPanelEvent
import io.element.android.features.expressions.api.panel.ExpressionPanelState
import io.element.android.libraries.emoji.api.picker.EmojiPickerState
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet

data class DefaultExpressionPanelState(
    override val isEnabled: Boolean,
    override val isOpen: Boolean,
    val tab: ExpressionTab,
    val gifProviders: ImmutableList<GifProviderDescription>,
    val gifProvider: GifProviderDescription?,
    val stickerSearch: TextFieldState,
    val gifSearch: TextFieldState,
    val emojiPickerState: EmojiPickerState?,
    val stickerSections: ImmutableList<StickerSection>,
    val sendingStickerUrls: ImmutableSet<String>,
    val favouriteStickerUrls: ImmutableSet<String>,
    val savedStickerUrls: ImmutableSet<String>,
    val gifCategories: ImmutableList<GifCategory>,
    val gifBrowse: GifBrowse,
    val gifContent: GifContent,
    val chatGifs: ChatGifsState,
    val favouriteGifs: ImmutableSet<GifFavourite>,
    val overlay: ExpressionOverlay?,
    val panelSink: (PanelEvent) -> Unit,
    override val eventSink: (ExpressionPanelEvent) -> Unit,
) : ExpressionPanelState {
    val showsGifs: Boolean get() = gifProvider != null

    val stickerQuery: String get() = stickerSearch.text.toString()

    val gifQuery: String get() = gifSearch.text.toString()

    val showsChatGifs: Boolean get() = gifBrowse == GifBrowse.FromChats && gifQuery.isBlank()

    // The renderer draws overlays only while the feature is enabled.
    override val isShowingOverlay: Boolean get() = isEnabled && overlay != null
}
