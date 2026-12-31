/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import kotlin.math.ceil

private const val NO_FRAME = Long.MIN_VALUE
private const val PERCENTILE = 0.9
private const val WINDOW_NANOS = 2_000_000_000L

private const val LIMIT_NANOS = 1_000_000_000L * 3 / (2 * LIVE_WALLPAPER_FPS) + FRAME_TOLERANCE_NANOS

/** Below this count a single slow frame determines the 90th percentile. */
internal const val WATCHDOG_MINIMUM_FRAMES = 10

/** Use a new instance for each animation run. A pause within a run would be measured as a slow frame. */
internal class WallpaperFrameWatchdog {
    private val frames = ArrayDeque<Frame>()
    private var lastFrameNanos = NO_FRAME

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
            return false
        }
        frames.addLast(Frame(endNanos = frameTimeNanos, durationNanos = frameTimeNanos - previousFrameNanos))
        while (frames.first().endNanos <= frameTimeNanos - WINDOW_NANOS) {
            frames.removeFirst()
        }
        hasTripped = frames.size >= WATCHDOG_MINIMUM_FRAMES && percentile90() > LIMIT_NANOS
        return hasTripped
    }

    private fun percentile90(): Long {
        val sorted = frames.map { it.durationNanos }.sorted()
        return sorted[ceil(sorted.size * PERCENTILE).toInt() - 1]
    }

    private data class Frame(val endNanos: Long, val durationNanos: Long)
}
