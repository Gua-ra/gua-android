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

/** Where a screen's chat shows over the live wallpaper, in root coordinates. */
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
