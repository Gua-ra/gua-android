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

/** Below this count a single slow frame determines the 90th percentile. */
internal const val WATCHDOG_MINIMUM_FRAMES = 10

/** Minimum number of frames for a meaningful median. */
private const val WATCHDOG_MINIMUM_MEDIAN_FRAMES = 3

/** Use a new instance for each animation run. A pause within a run would be measured as a slow frame. */
internal class WallpaperFrameWatchdog(fps: Int = LIVE_WALLPAPER_FPS) {
    private val limitNanos = 1_000_000_000L * 3 / (2 * fps) + FRAME_TOLERANCE_NANOS
    private val frames = ArrayDeque<Frame>()
    private var lastFrameNanos = NO_FRAME
    private var windowStartNanos = NO_FRAME

    // The first draw compiles the GPU program and can delay the next frame. Measurement starts at the second frame.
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
