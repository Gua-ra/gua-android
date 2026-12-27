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

/**
 * The first frames of a run are not judged: the shader's first draw compiles its GPU program, and opening a screen or coming back to the
 * app lays out and catches up on the main thread, which holds up frames that have nothing to do with the wallpaper.
 */
internal const val WATCHDOG_WARM_UP_NANOS = 2_000_000_000L

/** Slow frames keep the window over the limit for up to 2 s after they end, so this is longer than the window: a burst under 1.5 s cannot trip it. */
internal const val WATCHDOG_SUSTAIN_NANOS = 3_000_000_000L

/** With fewer frames than this in the window, one stray frame would decide the percentile. */
private const val WATCHDOG_MINIMUM_FRAMES = 10

/**
 * With fewer frames than this, one long stall would decide the median. Two are enough, as the median of two is the shorter one, and
 * frames 1 s or more apart never put three in the window.
 */
private const val WATCHDOG_MINIMUM_MEDIAN_FRAMES = 2

/**
 * Trips once the 90th percentile of the intervals between drawn frames over a rolling 2 s window has been over the limit at every frame
 * for [WATCHDOG_SUSTAIN_NANOS]: 54 ms at 30 [fps], 104 ms at 15. Drawing too slow to get enough frames for that into a full window is
 * judged by the median instead. The window starts after [WATCHDOG_WARM_UP_NANOS].
 * Each animation run gets a new instance, so a pause is never read as a slow frame.
 */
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
        // The interval that ends the warm-up is not judged either.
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
