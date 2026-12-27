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

/**
 * Slack for a vsync that lands just short of a frame boundary, so 60, 90 and 120 Hz displays all draw every 33 ms, and a frame one 60 Hz
 * vsync late (50 ms, 1.5 times the budget) is not a slow frame.
 */
internal const val FRAME_TOLERANCE_NANOS = 4_000_000L

// The frame loop wakes this long before the next frame is due, so it skips the vsyncs in between but not the one it draws on.
private const val FRAME_WAKE_MARGIN_NANOS = 10_000_000L
private const val NANOS_PER_MILLI = 1_000_000L
private const val NANOS_PER_SECOND = 1_000_000_000.0
private const val NO_TIME = Long.MIN_VALUE

private const val TIME_PERIOD_SECONDS = 1800.0

/** How long a wallpaper takes to fade out before its time wraps, and to fade back in after it. */
private const val RESTART_FADE_SECONDS = 1.0

/** The still is composed this long before the fade, so its picture has loaded by then. */
private const val RESTART_LEAD_SECONDS = 5.0

/** The most one frame moves the time, as for the tilt: after a stall the scene goes on from where it stopped instead of jumping ahead. */
private const val MAX_FRAME_STEP_NANOS = 100_000_000L

/** The shader's `u_time`. It starts at the still's time, so the first frame is the still, and wraps every 30 minutes to keep precision. */
internal fun liveWallpaperTime(stillTime: Float, elapsedSeconds: Double): Float {
    return ((stillTime + elapsedSeconds) % TIME_PERIOD_SECONDS).toFloat()
}

/** The time to or from the nearest wrap. The start is not one. */
private fun secondsFromRestart(stillTime: Float, elapsedSeconds: Double): Double {
    val total = stillTime + elapsedSeconds
    val sinceWrap = total % TIME_PERIOD_SECONDS
    return if (total < TIME_PERIOD_SECONDS) TIME_PERIOD_SECONDS - total else min(sinceWrap, TIME_PERIOD_SECONDS - sinceWrap)
}

/** The live view's opacity over its still: 0 where the time wraps, which would be a jump in most artworks. */
internal fun liveWallpaperRestartOpacity(stillTime: Float, elapsedSeconds: Double): Float {
    return min(1.0, secondsFromRestart(stillTime, elapsedSeconds) / RESTART_FADE_SECONDS).toFloat()
}

internal fun liveWallpaperWakeDelayMillis(frameTimeNanos: Long, nowNanos: Long, frameNanos: Long = LIVE_WALLPAPER_FRAME_NANOS): Long {
    return max(0L, frameTimeNanos + frameNanos - FRAME_WAKE_MARGIN_NANOS - nowNanos) / NANOS_PER_MILLI
}

/**
 * Advances only through [onFrame], at most 30 times a second, so a pause freezes the frame. Read [time] and [tilt] only while drawing, so a
 * new frame redraws without recomposing.
 */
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

    /** The time spent paused does not count. */
    fun resume() {
        lastFrameNanos = NO_TIME
    }

    /** Moves to [frameTimeNanos] if a 30 fps frame has passed since the last one drawn; returns whether it did. */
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
