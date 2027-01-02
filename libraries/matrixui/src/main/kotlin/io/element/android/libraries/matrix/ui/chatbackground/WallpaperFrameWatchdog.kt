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

/** Excludes shader compilation and the layout work after a screen opens. */
internal const val WATCHDOG_WARM_UP_NANOS = 2_000_000_000L

/** Must exceed the window length, because a short burst of slow frames keeps the window slow for up to 2 s. */
internal const val WATCHDOG_SUSTAIN_NANOS = 3_000_000_000L

/** Below this count a single slow frame determines the 90th percentile. */
private const val WATCHDOG_MINIMUM_FRAMES = 10

/** The median of two frames is the shorter one, which ignores a single stall. */
private const val WATCHDOG_MINIMUM_MEDIAN_FRAMES = 2

/** Use a new instance for each animation run. A pause within a run would be measured as a slow frame. */
internal class WallpaperFrameWatchdog(fps: Int = LIVE_WALLPAPER_FPS) {
    private val limitNanos = 1_000_000_000L * 3 / (2 * fps) + FRAME_TOLERANCE_NANOS
    private val frames = ArrayDeque<Frame>()
    private var lastFrameNanos = NO_FRAME
    private var startNanos = NO_FRAME
    private var windowStartNanos = NO_FRAME
    private var slowSinceNanos = NO_FRAME

    var hasTripped = false
        private set

    fun onFrame(frameTimeNanos: Long): Boolean {
        if (hasTripped) return true
        val previousFrameNanos = lastFrameNanos
        lastFrameNanos = frameTimeNanos
        if (startNanos == NO_FRAME) startNanos = frameTimeNanos
        if (windowStartNanos == NO_FRAME) {
            if (frameTimeNanos - startNanos >= WATCHDOG_WARM_UP_NANOS) windowStartNanos = frameTimeNanos
            return false
        }
        frames.addLast(Frame(endNanos = frameTimeNanos, durationNanos = frameTimeNanos - previousFrameNanos))
        while (frames.first().endNanos <= frameTimeNanos - WINDOW_NANOS) {
            frames.removeFirst()
        }
        val isFullWindow = frameTimeNanos - windowStartNanos >= WINDOW_NANOS
        val isSlow = when {
            frames.size >= WATCHDOG_MINIMUM_FRAMES -> percentile(0.9) > limitNanos
            frames.size >= WATCHDOG_MINIMUM_MEDIAN_FRAMES && isFullWindow -> percentile(0.5) > limitNanos
            else -> false
        }
        slowSinceNanos = when {
            !isSlow -> NO_FRAME
            slowSinceNanos == NO_FRAME -> frameTimeNanos
            else -> slowSinceNanos
        }
        hasTripped = isSlow && frameTimeNanos - slowSinceNanos >= WATCHDOG_SUSTAIN_NANOS
        return hasTripped
    }

    private fun percentile(share: Double): Long {
        val sorted = frames.map { it.durationNanos }.sorted()
        return sorted[ceil(sorted.size * share).toInt() - 1]
    }

    private data class Frame(val endNanos: Long, val durationNanos: Long)
}
