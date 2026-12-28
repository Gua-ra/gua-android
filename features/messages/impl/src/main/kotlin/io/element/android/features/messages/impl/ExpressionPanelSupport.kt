/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import io.element.android.features.expressions.api.parseJsonObject
import io.element.android.features.expressions.api.sticker.StickerImage
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemStickerContent
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.matrix.api.media.MediaSource
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val DEFAULT_PANEL_HEIGHT = 300.dp

// The panel's grabber, tabs and search field.
private val SEARCHED_PANEL_MIN_HEIGHT = 136.dp

@Composable
internal fun rememberLastKeyboardHeight(): Dp {
    val density = LocalDensity.current
    val imeHeight = WindowInsets.ime.exclude(WindowInsets.navigationBars).getBottom(density)
    var lastHeight by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(imeHeight) {
        if (imeHeight > lastHeight) lastHeight = imeHeight
    }
    return if (lastHeight > 0) with(density) { lastHeight.toDp() } else DEFAULT_PANEL_HEIGHT
}

/**
 * The part of [layoutHeight], the height above the keyboard, that the composer and the open panel leave to the top bar.
 * An expanded panel may cover the top bar, but the keyboard of the panel's search must not push it off the screen.
 * Where they do not all fit, as in landscape, the search field stays.
 */
internal fun topBarHeightWithPanel(layoutHeight: Dp, heightAbovePanel: Dp, keyboardHeight: Dp): Dp {
    val left = layoutHeight - heightAbovePanel - SEARCHED_PANEL_MIN_HEIGHT
    return min(TopAppBarDefaults.TopAppBarExpandedHeight, keyboardHeight).coerceIn(0.dp, max(left, 0.dp))
}

/**
 * A sticker's image object, or null when its media is encrypted: a saved sticker is only a URL, with no key to decrypt the file.
 * Values the sender left out stay out, so the timeline's placeholders are not saved as facts about the file.
 */
internal fun TimelineItemStickerContent.toStickerImage(): StickerImage? {
    val url = mediaSource.safeUrl.takeIf { mediaSource.isPlain() && it.startsWith("mxc://") } ?: return null
    return StickerImage(
        url = url,
        body = bestDescription.takeIf { it.isNotBlank() },
        info = buildJsonObject {
            height?.takeIf { it > 0 }?.let { put("h", it) }
            if (isAnimated) put("is_animated", true)
            // The factory's placeholder for a sticker without a mimetype.
            mimeType.takeUnless { it == MimeTypes.Images }?.let { put("mimetype", it) }
            fileSize?.takeIf { it > 0 }?.let { put("size", it) }
            width?.takeIf { it > 0 }?.let { put("w", it) }
        },
    )
}

// The SDK gives every source its JSON, `{"url":..}` for plain media and `{"file":{..}}` for encrypted media.
private fun MediaSource.isPlain(): Boolean = json == null || "url" in parseJsonObject(json)
