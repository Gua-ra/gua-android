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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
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
            // At the tile's own resolution, as on its still.
            .wallpaperGrain(rememberWallpaperGrain())
            .halfResolution()
            .drawBehind {
                val frame = liveWallpaperFrame(size, anchor)
                val origin = liveWallpaperPulseOrigin(size, frame, visibleTop = null, visibleBottom = null, bottomInset = 0f)
                drawLiveWallpaper(run.shader, run.plate, frame, origin, time = run.clock.time, pulse = 0f, tilt = Offset.Zero, isDark = isDark)
                run.hasDrawn = true
            }
    )
}

internal fun IntSize.halfResolution() = IntSize(width = (width + 1) / 2, height = (height + 1) / 2)

/** Draws what follows into a layer with half the pixels on each side, scaled back up. */
internal fun Modifier.halfResolution(): Modifier = layout { measurable, constraints ->
    val full = IntSize(constraints.maxWidth, constraints.maxHeight)
    val half = full.halfResolution()
    val placeable = measurable.measure(Constraints.fixed(half.width, half.height))
    layout(full.width, full.height) {
        placeable.placeWithLayer(x = 0, y = 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = full.width / half.width.toFloat()
            scaleY = full.height / half.height.toFloat()
            clip = true
            compositingStrategy = CompositingStrategy.Offscreen
        }
    }
}
