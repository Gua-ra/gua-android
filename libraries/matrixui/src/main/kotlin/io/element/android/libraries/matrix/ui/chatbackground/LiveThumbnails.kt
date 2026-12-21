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

/** Only a safety limit for very large windows: every live tile of a phone's screen fits. */
internal const val MAX_LIVE_THUMBNAILS = 16

internal const val LIVE_THUMBNAIL_FPS = 15
private const val LIVE_THUMBNAIL_FRAME_NANOS = 1_000_000_000L / LIVE_THUMBNAIL_FPS

private val NO_SENDS = LiveWallpaperSendPulse(seenCount = 0)

/** A live tile on screen. It shows its still unless it has a [run]. */
internal class LiveThumbnailTile(val artwork: ChatArtwork, val isLight: Boolean, bounds: State<IntRect?>) {
    /** In root coordinates, not cut to the viewport. Null while none of the tile is in the window. */
    val bounds by bounds

    var run by mutableStateOf<LiveThumbnailRun?>(null)
}

/** Everything a tile holds while it is live. */
internal class LiveThumbnailRun(val shader: LiveWallpaperShader, val plate: LiveWallpaperPlate?, stillTime: Float) {
    val clock = LiveWallpaperClock(stillTime)
    var hasDrawn by mutableStateOf(false)
}

/**
 * Animates the live tiles of one screen that are at least half visible.
 *
 * They start one at a time and only while nothing scrolls, because a shader's first draw builds its GPU program on the render thread.
 * A running tile keeps going through a scroll. Once less than half of it is visible it holds its frame, and it lets go of its run only when
 * none of it shows.
 */
@Stable
class LiveThumbnails internal constructor(
    private val motion: () -> WallpaperMotion,
    private val isScrolling: () -> Boolean,
    private val isRtl: () -> Boolean,
    private val load: suspend (LiveThumbnailTile) -> LiveThumbnailRun?,
) {
    /** The part of the screen that shows the tiles, in root coordinates. */
    internal var viewport by mutableStateOf<IntRect?>(null)

    private val tiles = mutableStateListOf<LiveThumbnailTile>()
    private var watchdog = WallpaperFrameWatchdog(LIVE_THUMBNAIL_FPS)

    /** The artworks of the tiles to animate, in the order they start. */
    @get:VisibleForTesting
    val artworksToAnimate: List<ChatArtwork> get() = tilesToAnimate().map { it.artwork }

    @get:VisibleForTesting
    val canStart: Boolean get() = motion() == WallpaperMotion.Animating && !isScrolling()

    /** The frames the loop has drawn the tiles on. */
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

    /** The tiles that may keep their run. */
    private fun tilesShowing(): List<LiveThumbnailTile> {
        val viewport = viewport
        if (viewport == null || motion() == WallpaperMotion.Still) return emptyList()
        return tiles.filter { LiveWallpaperSession.isAvailable(it.artwork) && it.bounds?.overlaps(viewport) == true }
    }

    private fun tilesToAnimate(): List<LiveThumbnailTile> {
        val viewport = viewport ?: return emptyList()
        val inView = liveThumbnailsInView(tilesShowing(), viewport, isRtl()) { it.bounds }
        // The nearest tiles change all the time while scrolling, which must not stop a running one.
        return if (isScrolling()) inView else inView.take(MAX_LIVE_THUMBNAILS)
    }

    /** The other tiles with a run hold their frame. During a scroll held ones can come back, so the limit applies here too. */
    private fun movingTiles(): List<LiveThumbnailTile> = tilesToAnimate().filter { it.run != null }.take(MAX_LIVE_THUMBNAILS)

    private suspend fun start(tile: LiveThumbnailTile) {
        // Another tile may just have shown that the artwork cannot run.
        if (!LiveWallpaperSession.isAvailable(tile.artwork)) return
        val run = load(tile) ?: return
        tile.run = run
        // The first draw can hold up the next frame, which must not count as a slow one.
        watchdog = WallpaperFrameWatchdog(LIVE_THUMBNAIL_FPS)
        snapshotFlow { run.hasDrawn }.first { it }
    }

    /** One loop for every tile, so they all draw on the same frame of the display. */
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
            // The time a tile holds its frame does not count.
            if (tile in moving) clock?.onFrame(frameTimeNanos, NO_SENDS) else clock?.resume()
        }
        if (watchdog.onFrame(frameTimeNanos) && !LiveWallpaperSession.areThumbnailsOverFrameBudget) {
            Timber.w("The live thumbnails are too slow on this device; showing stills until the app restarts")
            LiveWallpaperSession.areThumbnailsOverFrameBudget = true
        }
    }
}

/**
 * The [tiles] with at least half of their area in [viewport], nearest its centre first. Tiles at the same distance keep the gallery's
 * order: from the top, then from the leading edge.
 */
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

/** Between the centres. In whole half pixels, so tiles on either side of the centre tie exactly. */
private fun IntRect.doubledDistanceSquared(other: IntRect): Long {
    val x = (left + right - other.left - other.right).toLong()
    val y = (top + bottom - other.top - other.bottom).toLong()
    return x * x + y * y
}

/**
 * For a screen's [ChatBackgroundCanvas] tiles and its [liveThumbnailViewport]. Null where tiles only show stills: below Android 13, in
 * previews and in UI tests.
 *
 * @param isCovered a dialog covers the screen. The tiles also pause while the window has lost its focus.
 * @param isScrolling reads whether the screen or one of its rows scrolls.
 */
@Composable
fun rememberLiveThumbnails(isCovered: Boolean, isScrolling: () -> Boolean): LiveThumbnails? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || LocalInspectionMode.current || LocalUiTestMode.current) return null
    val context = LocalContext.current
    val motion by rememberUpdatedState(
        rememberWallpaperMotion(
            // The notification shade, Quick Settings and the window of another app take the focus but leave the activity resumed.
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
        // A test harness that stops infinite animations cancels it, so tests see the stills; one that drives the clock runs it.
        val policy = coroutineContext[InfiniteAnimationPolicy]
        if (policy == null) thumbnails.run() else policy.onInfiniteOperation { thumbnails.run() }
    }
    return thumbnails
}

/** Marks the area that scrolls the tiles of [thumbnails], inside any bars: a tile counts as visible only there. */
fun Modifier.liveThumbnailViewport(thumbnails: LiveThumbnails?): Modifier {
    thumbnails ?: return this
    return this
        .onLayoutRectChanged(throttleMillis = 0, debounceMillis = 0) { thumbnails.viewport = it.boundsInRoot }
        .semantics { liveThumbnails = thumbnails }
}

/** Lets tests read the thumbnails a screen animates; accessibility services ignore it. */
val LiveThumbnailsKey = SemanticsPropertyKey<LiveThumbnails>("LiveThumbnails")

private var SemanticsPropertyReceiver.liveThumbnails by LiveThumbnailsKey

/** Null if the shader or the plate fails, which also makes the artwork unavailable. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal suspend fun loadLiveThumbnailRun(context: Context, tile: LiveThumbnailTile): LiveThumbnailRun? {
    val artwork = tile.artwork
    val shader = LiveWallpaperShaders.get(context, artwork) ?: return null
    if (!artwork.hasPlate) return LiveThumbnailRun(shader, plate = null, stillTime = artwork.stillTime)
    val size = tile.bounds?.size ?: return null
    val frame = liveWallpaperFrame(size.halfResolution().toSize(), artwork.anchor)
    val plate = loadLiveWallpaperPlate(context, artwork, tile.isLight, frame.size) ?: return null
    return LiveThumbnailRun(shader, plate, stillTime = artwork.stillTime)
}
