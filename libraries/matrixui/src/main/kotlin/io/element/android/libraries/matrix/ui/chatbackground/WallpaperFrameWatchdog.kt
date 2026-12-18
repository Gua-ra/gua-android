/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import kotlin.math.ceil

private const val NO_FRAME = Long.MIN_VALUE
private const val WINDOW_NANOS = 2_000_000_000L

/** With fewer frames than this in the window, one stray frame would decide the percentile. */
internal const val WATCHDOG_MINIMUM_FRAMES = 10

/** With fewer frames than this, one long stall would decide the median. */
private const val WATCHDOG_MINIMUM_MEDIAN_FRAMES = 3

/**
 * Trips once the 90th percentile of the intervals between drawn frames over a rolling 2 s window is over the limit: 54 ms at 30 [fps],
 * 104 ms at 15. Drawing too slow to get enough frames for that into a full window trips by the median instead.
 * Each animation run gets a new instance, so a pause is never read as a slow frame.
 */
internal class WallpaperFrameWatchdog(fps: Int = LIVE_WALLPAPER_FPS) {
    private val limitNanos = 1_000_000_000L * 3 / (2 * fps) + FRAME_TOLERANCE_NANOS
    private val frames = ArrayDeque<Frame>()
    private var lastFrameNanos = NO_FRAME
    private var windowStartNanos = NO_FRAME

    // The shader's first draw compiles its GPU program and can hold up the next frame, so the window starts at the second drawn frame.
    private var framesBeforeWindow = 2

    var hasTripped = false
        private set

    fun onFrame(frameTimeNanos: Long): Boolean {
        if (hasTripped) return true
        val previousFrameNanos = lastFrameNanos
        lastFrameNanos = frameTimeNanos
        if (framesBeforeWindow > 0) {
            framesBeforeWindow--
            windowStartNanos = frameTimeNanos
            return false
        }
        frames.addLast(Frame(endNanos = frameTimeNanos, durationNanos = frameTimeNanos - previousFrameNanos))
        while (frames.first().endNanos <= frameTimeNanos - WINDOW_NANOS) {
            frames.removeFirst()
        }
        val isFullWindow = frameTimeNanos - windowStartNanos >= WINDOW_NANOS
        hasTripped = when {
            frames.size >= WATCHDOG_MINIMUM_FRAMES -> percentile(0.9) > limitNanos
            frames.size >= WATCHDOG_MINIMUM_MEDIAN_FRAMES && isFullWindow -> percentile(0.5) > limitNanos
            else -> false
        }
        return hasTripped
    }

    private fun percentile(share: Double): Long {
        val sorted = frames.map { it.durationNanos }.sorted()
        return sorted[ceil(sorted.size * share).toInt() - 1]
    }

    private data class Frame(val endNanos: Long, val durationNanos: Long)
}
