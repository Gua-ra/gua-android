/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import kotlin.math.max
import kotlin.math.min

internal const val LIVE_WALLPAPER_FPS = 30
internal const val LIVE_WALLPAPER_FRAME_NANOS = 1_000_000_000L / LIVE_WALLPAPER_FPS

/** Vsync jitter tolerance. Keeps 60, 90 and 120 Hz displays at 33 ms per frame, and one missed 60 Hz vsync below the slow-frame limit. */
internal const val FRAME_TOLERANCE_NANOS = 4_000_000L

// Wakes the frame loop before the next frame is due, in time to receive its vsync callback.
private const val FRAME_WAKE_MARGIN_NANOS = 10_000_000L
private const val NANOS_PER_MILLI = 1_000_000L
private const val NANOS_PER_SECOND = 1_000_000_000.0
private const val NO_TIME = Long.MIN_VALUE

private const val TIME_PERIOD_SECONDS = 1800.0

private const val RESTART_FADE_SECONDS = 1.0

/** Seconds before and after the time wrap during which the still is rendered under the live view. Must exceed [RESTART_FADE_SECONDS]. */
private const val RESTART_LEAD_SECONDS = 5.0

private const val MAX_FRAME_STEP_NANOS = 100_000_000L

/** The shader's `u_time`, which wraps every 30 minutes to preserve float precision. */
internal fun liveWallpaperTime(stillTime: Float, elapsedSeconds: Double): Float {
    return ((stillTime + elapsedSeconds) % TIME_PERIOD_SECONDS).toFloat()
}

/** Seconds to the nearest time wrap. The start of the animation is not treated as a wrap. */
private fun secondsFromRestart(stillTime: Float, elapsedSeconds: Double): Double {
    val total = stillTime + elapsedSeconds
    val sinceWrap = total % TIME_PERIOD_SECONDS
    return if (total < TIME_PERIOD_SECONDS) TIME_PERIOD_SECONDS - total else min(sinceWrap, TIME_PERIOD_SECONDS - sinceWrap)
}

/** Fades the live view to the still around the time wrap, which is a visible discontinuity in most artworks. */
internal fun liveWallpaperRestartOpacity(stillTime: Float, elapsedSeconds: Double): Float {
    return min(1.0, secondsFromRestart(stillTime, elapsedSeconds) / RESTART_FADE_SECONDS).toFloat()
}

internal fun liveWallpaperWakeDelayMillis(frameTimeNanos: Long, nowNanos: Long, frameNanos: Long = LIVE_WALLPAPER_FRAME_NANOS): Long {
    return max(0L, frameTimeNanos + frameNanos - FRAME_WAKE_MARGIN_NANOS - nowNanos) / NANOS_PER_MILLI
}

/** Do not read [time] or [tilt] in composition. They change on every frame. */
@Stable
internal class LiveWallpaperClock(private val stillTime: Float) {
    var time by mutableFloatStateOf(liveWallpaperTime(stillTime, 0.0))
        private set
    var tilt by mutableStateOf(Offset.Zero)
        private set
    var opacity by mutableFloatStateOf(1f)
        private set
    var isNearRestart by mutableStateOf(false)
        private set

    private var elapsedNanos = 0L
    private var lastFrameNanos = NO_TIME

    /** Call after a pause to exclude it from the elapsed time. */
    fun resume() {
        lastFrameNanos = NO_TIME
    }

    fun onFrame(frameTimeNanos: Long, tilt: Offset = Offset.Zero): Boolean {
        if (lastFrameNanos != NO_TIME) {
            val delta = frameTimeNanos - lastFrameNanos
            if (delta < LIVE_WALLPAPER_FRAME_NANOS - FRAME_TOLERANCE_NANOS) return false
            elapsedNanos += min(delta, MAX_FRAME_STEP_NANOS)
        }
        lastFrameNanos = frameTimeNanos
        val elapsedSeconds = elapsedNanos / NANOS_PER_SECOND
        time = liveWallpaperTime(stillTime, elapsedSeconds)
        opacity = liveWallpaperRestartOpacity(stillTime, elapsedSeconds)
        isNearRestart = secondsFromRestart(stillTime, elapsedSeconds) < RESTART_LEAD_SECONDS
        this.tilt = tilt
        return true
    }
}
