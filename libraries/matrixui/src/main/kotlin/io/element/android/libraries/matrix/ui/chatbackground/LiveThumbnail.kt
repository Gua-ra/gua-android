/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.unit.IntRect
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.UnitPoint

/** One of a screen's [thumbnails]: covers the tile's still while they animate it. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun LiveThumbnail(artwork: ChatArtwork, thumbnails: LiveThumbnails) {
    val isLight = ElementTheme.isLightTheme
    var placedBounds by remember { mutableStateOf<IntRect?>(null) }
    var isVisible by remember { mutableStateOf(false) }
    // A lazy row can keep a tile that has left it composed but not placed, and then its last bounds still lie in the row.
    val bounds = remember { derivedStateOf { placedBounds.takeIf { isVisible } } }
    // A plate belongs to one appearance, so the other one starts again from its still.
    val tile = remember(thumbnails, artwork, isLight || !artwork.hasPlate) { LiveThumbnailTile(artwork, isLight, bounds) }
    DisposableEffect(thumbnails, tile) {
        thumbnails.add(tile)
        onDispose { thumbnails.remove(tile) }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onLayoutRectChanged(throttleMillis = 0, debounceMillis = 0) { placedBounds = it.boundsInRoot }
            .onVisibilityChanged(minFractionVisible = 0f) { isVisible = it }
    ) {
        tile.run?.let { LiveThumbnailLayer(run = it, anchor = artwork.anchor) }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LiveThumbnailLayer(run: LiveThumbnailRun, anchor: UnitPoint) {
    val isDark = !ElementTheme.isLightTheme
    if (run.plate != null) ReleasePlateEffect(run.shader)
    Box(
        modifier = Modifier
            .fillMaxSize()
            // An offscreen layer caches the frame, so the shader runs once per tile frame, not on every redraw of the gallery.
            .graphicsLayer {
                alpha = run.clock.opacity
                clip = true
                compositingStrategy = CompositingStrategy.Offscreen
            }
            // Inside the layer, so it fades with the frame and the still under it keeps only its own grain.
            .wallpaperGrain(rememberWallpaperGrain())
            .drawBehind {
                val frame = liveWallpaperFrame(size, anchor)
                val origin = liveWallpaperPulseOrigin(size, frame, visibleTop = null, visibleBottom = null, bottomInset = 0f)
                drawLiveWallpaper(run.shader, run.plate, frame, origin, time = run.clock.time, pulse = 0f, tilt = Offset.Zero, isDark = isDark)
                run.hasDrawn = true
            }
    )
}
