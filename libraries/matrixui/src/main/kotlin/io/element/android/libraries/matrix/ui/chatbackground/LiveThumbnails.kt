/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.designsystem.utils.LocalUiTestMode
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber

/** Applies to very large windows. A phone screen shows fewer live tiles. */
internal const val MAX_LIVE_THUMBNAILS = 16

internal const val LIVE_THUMBNAIL_FPS = 15
private const val LIVE_THUMBNAIL_FRAME_NANOS = 1_000_000_000L / LIVE_THUMBNAIL_FPS

internal class LiveThumbnailTile(val artwork: ChatArtwork, val isLight: Boolean, bounds: State<IntRect?>) {
    /** Root coordinates, not clipped to the viewport. `null` while the tile is not visible in the window. */
    val bounds by bounds

    var run by mutableStateOf<LiveThumbnailRun?>(null)
}

internal class LiveThumbnailRun(val shader: LiveWallpaperShader, val plate: LiveWallpaperPlate?, stillTime: Float) {
    val clock = LiveWallpaperClock(stillTime)
    var hasDrawn by mutableStateOf(false)
}

/**
 * Starts tiles one at a time and only while the screen is not scrolling, because the first draw of a tile compiles
 * its GPU program on the render thread.
 */
@Stable
class LiveThumbnails internal constructor(
    private val motion: () -> WallpaperMotion,
    private val isScrolling: () -> Boolean,
    private val isRtl: () -> Boolean,
    private val load: suspend (LiveThumbnailTile) -> LiveThumbnailRun?,
) {
    /** In root coordinates. */
    internal var viewport by mutableStateOf<IntRect?>(null)

    private val tiles = mutableStateListOf<LiveThumbnailTile>()
    private var watchdog = WallpaperFrameWatchdog(LIVE_THUMBNAIL_FPS)

    @get:VisibleForTesting
    val artworksToAnimate: List<ChatArtwork> get() = tilesToAnimate().map { it.artwork }

    @get:VisibleForTesting
    val canStart: Boolean get() = motion() == WallpaperMotion.Animating && !isScrolling()

    @get:VisibleForTesting
    var drawnFrames = 0
        private set

    internal fun add(tile: LiveThumbnailTile) {
        tiles.add(tile)
    }

    internal fun remove(tile: LiveThumbnailTile) {
        tiles.remove(tile)
        tile.run = null
    }

    internal suspend fun run() = coroutineScope {
        launch {
            snapshotFlow { Triple(tilesShowing(), tilesToAnimate(), canStart) }.collectLatest { (showing, toAnimate, canStart) ->
                tiles.forEach { if (it !in showing) it.run = null }
                if (canStart) toAnimate.filter { it.run == null }.forEach { start(it) }
            }
        }
        launch {
            snapshotFlow { motion() == WallpaperMotion.Animating && movingTiles().isNotEmpty() }.collectLatest { animates ->
                if (animates) animate()
            }
        }
    }

    private fun tilesShowing(): List<LiveThumbnailTile> {
        val viewport = viewport
        if (viewport == null || motion() == WallpaperMotion.Still) return emptyList()
        return tiles.filter { LiveWallpaperSession.isAvailable(it.artwork) && it.bounds?.overlaps(viewport) == true }
    }

    private fun tilesToAnimate(): List<LiveThumbnailTile> {
        val viewport = viewport ?: return emptyList()
        val inView = liveThumbnailsInView(tilesShowing(), viewport, isRtl()) { it.bounds }
        // The nearest tiles change during a scroll. Applying the limit here would stop running tiles.
        return if (isScrolling()) inView else inView.take(MAX_LIVE_THUMBNAILS)
    }

    /** Applies the limit again, because [tilesToAnimate] omits it during a scroll. */
    private fun movingTiles(): List<LiveThumbnailTile> = tilesToAnimate().filter { it.run != null }.take(MAX_LIVE_THUMBNAILS)

    private suspend fun start(tile: LiveThumbnailTile) {
        // The artwork may have been marked unavailable while an earlier tile was starting.
        if (!LiveWallpaperSession.isAvailable(tile.artwork)) return
        val run = load(tile) ?: return
        tile.run = run
        // The first draw can delay the next frame. Restart the measurement to exclude it.
        watchdog = WallpaperFrameWatchdog(LIVE_THUMBNAIL_FPS)
        snapshotFlow { run.hasDrawn }.first { it }
    }

    private suspend fun animate() {
        tiles.forEach { it.run?.clock?.resume() }
        watchdog = WallpaperFrameWatchdog(LIVE_THUMBNAIL_FPS)
        var lastFrameNanos: Long? = null
        while (true) {
            val drawnFrameNanos = withInfiniteAnimationFrameNanos { frameTimeNanos ->
                lastFrameNanos?.takeIf { frameTimeNanos - it < LIVE_THUMBNAIL_FRAME_NANOS - FRAME_TOLERANCE_NANOS }
                    ?: frameTimeNanos.also(::onFrame)
            }
            lastFrameNanos = drawnFrameNanos
            delay(liveWallpaperWakeDelayMillis(drawnFrameNanos, System.nanoTime(), LIVE_THUMBNAIL_FRAME_NANOS))
        }
    }

    private fun onFrame(frameTimeNanos: Long) {
        drawnFrames++
        val moving = movingTiles()
        tiles.forEach { tile ->
            val clock = tile.run?.clock
            if (tile in moving) clock?.onFrame(frameTimeNanos) else clock?.resume()
        }
        if (watchdog.onFrame(frameTimeNanos) && !LiveWallpaperSession.areThumbnailsOverFrameBudget) {
            Timber.w("The live thumbnails are too slow on this device; showing stills until the app restarts")
            LiveWallpaperSession.areThumbnailsOverFrameBudget = true
        }
    }
}

internal fun <T> liveThumbnailsInView(tiles: List<T>, viewport: IntRect, isRtl: Boolean, boundsOf: (T) -> IntRect?): List<T> {
    return tiles
        .mapNotNull { tile -> boundsOf(tile)?.takeIf { it.isHalfVisibleIn(viewport) }?.let { tile to it } }
        .sortedWith(compareBy({ it.second.doubledDistanceSquared(viewport) }, { it.second.top }, { if (isRtl) -it.second.right else it.second.left }))
        .map { it.first }
}

private fun IntRect.isHalfVisibleIn(viewport: IntRect): Boolean {
    val visible = intersect(viewport)
    return !visible.isEmpty && 2L * visible.width * visible.height >= width.toLong() * height
}

/** Computed from doubled centre coordinates to avoid rounding, because equidistant tiles must compare as equal. */
private fun IntRect.doubledDistanceSquared(other: IntRect): Long {
    val x = (left + right - other.left - other.right).toLong()
    val y = (top + bottom - other.top - other.bottom).toLong()
    return x * x + y * y
}

@Composable
fun rememberLiveThumbnails(isCovered: Boolean, isScrolling: () -> Boolean): LiveThumbnails? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || LocalInspectionMode.current || LocalUiTestMode.current) return null
    val context = LocalContext.current
    val motion by rememberUpdatedState(
        rememberWallpaperMotion(
            // The activity remains resumed without window focus under the notification shade and in multi-window mode.
            isCovered = isCovered || !LocalWindowInfo.current.isWindowFocused,
            isOverFrameBudget = LiveWallpaperSession.isOverFrameBudget || LiveWallpaperSession.areThumbnailsOverFrameBudget,
        )
    )
    val currentIsScrolling by rememberUpdatedState(isScrolling)
    val isRtl by rememberUpdatedState(LocalLayoutDirection.current == LayoutDirection.Rtl)
    val thumbnails = remember(context) {
        LiveThumbnails(
            motion = { motion },
            isScrolling = { currentIsScrolling() },
            isRtl = { isRtl },
            load = { loadLiveThumbnailRun(context, it) },
        )
    }
    LaunchedEffect(thumbnails) {
        // Compose test rules cancel infinite operations unless the test drives the clock.
        val policy = coroutineContext[InfiniteAnimationPolicy]
        if (policy == null) thumbnails.run() else policy.onInfiniteOperation { thumbnails.run() }
    }
    return thumbnails
}

/** Apply to the scrollable area, excluding overlapping bars. Tiles are treated as visible only within these bounds. */
fun Modifier.liveThumbnailViewport(thumbnails: LiveThumbnails?): Modifier {
    thumbnails ?: return this
    return this
        .onLayoutRectChanged(throttleMillis = 0, debounceMillis = 0) { thumbnails.viewport = it.boundsInRoot }
        .semantics { liveThumbnails = thumbnails }
}

/** For tests only; accessibility services ignore custom keys. */
val LiveThumbnailsKey = SemanticsPropertyKey<LiveThumbnails>("LiveThumbnails")

private var SemanticsPropertyReceiver.liveThumbnails by LiveThumbnailsKey

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal suspend fun loadLiveThumbnailRun(context: Context, tile: LiveThumbnailTile): LiveThumbnailRun? {
    val artwork = tile.artwork
    val shader = LiveWallpaperShaders.get(context, artwork) ?: return null
    if (!artwork.hasPlate) return LiveThumbnailRun(shader, plate = null, stillTime = artwork.stillTime)
    val size = tile.bounds?.size ?: return null
    val frame = liveWallpaperFrame(size.toSize(), artwork.anchor)
    val plate = loadLiveWallpaperPlate(context, artwork, tile.isLight, frame.size) ?: return null
    return LiveThumbnailRun(shader, plate, stillTime = artwork.stillTime)
}
