/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver

/**
 * Visible chat area over the live wallpaper, in root coordinates. A null [top] defaults to the top of the canvas.
 * A null [bottom] defaults to the bottom of the canvas, excluding the part covered by the system bottom inset.
 */
@Stable
class LiveWallpaperVisibleArea {
    var top: Float? by mutableStateOf(null)
        internal set
    var bottom: Float? by mutableStateOf(null)
        internal set
}

@Composable
fun rememberLiveWallpaperVisibleArea(): LiveWallpaperVisibleArea = remember { LiveWallpaperVisibleArea() }

fun Modifier.liveWallpaperChatArea(area: LiveWallpaperVisibleArea): Modifier = onGloballyPositioned { coordinates ->
    val top = coordinates.positionInRoot().y
    area.top = top
    area.bottom = top + coordinates.size.height
}

fun Modifier.liveWallpaperChatAreaEnd(area: LiveWallpaperVisibleArea): Modifier = onGloballyPositioned { coordinates ->
    area.bottom = coordinates.positionInRoot().y
}

/** Visible chat area in canvas pixels, measured from the top. [bottomInset] applies only when [bottom] is null. */
internal data class LiveWallpaperCanvasArea(val top: Float?, val bottom: Float?, val bottomInset: Float)

internal fun liveWallpaperCanvasArea(
    canvasRootTop: Float,
    area: LiveWallpaperVisibleArea?,
    systemBottomInset: Float,
    spaceBelowCanvas: Float,
): LiveWallpaperCanvasArea = LiveWallpaperCanvasArea(
    top = area?.top?.minus(canvasRootTop),
    bottom = area?.bottom?.minus(canvasRootTop),
    bottomInset = (systemBottomInset - spaceBelowCanvas).coerceAtLeast(0f),
)

/** For tests only. */
val LiveWallpaperVisibleAreaKey = SemanticsPropertyKey<LiveWallpaperVisibleArea>("LiveWallpaperVisibleArea")

internal var SemanticsPropertyReceiver.liveWallpaperVisibleArea by LiveWallpaperVisibleAreaKey
