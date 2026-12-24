/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

private const val MS = 1_000_000L
private const val VSYNC_60_HZ = 16_666_667L

/** Frames on budget until just past the warm-up; the next interval is the first one judged. */
private val WARM_UP = List((WATCHDOG_WARM_UP_NANOS / (33 * MS) + 1).toInt()) { 33 * MS }

/** A full window of frames on budget. */
private val CALM = List(60) { 33 * MS }

class WallpaperFrameWatchdogTest {
    @Test
    fun `frames on budget never trip it`() {
        assertThat(WallpaperFrameWatchdog().drawFrames(List(300) { 33 * MS })).isFalse()
    }

    @Test
    fun `slow frames trip it once the window has been over the limit for 3 seconds after the warm-up`() {
        // The 10th slow frame makes the window slow, at 600 ms; 3 s later is the 60th.
        val watchdog = WallpaperFrameWatchdog()
        assertThat(watchdog.drawFrames(WARM_UP + List(59) { 60 * MS })).isFalse()
        assertThat(watchdog.onFrame(WARM_UP.sum() + 60 * 60 * MS)).isTrue()
    }

    @Test
    fun `frames in the warm-up after each start are not judged`() {
        val opening = listOf(400 * MS) + List(4) { 60 * MS } + List(8) { 33 * MS } + List(6) { 120 * MS }
        assertThat(opening.sum()).isLessThan(WATCHDOG_WARM_UP_NANOS)
        assertThat(WallpaperFrameWatchdog().drawFrames(opening + List(300) { 33 * MS })).isFalse()
        // A run that starts slow and stays slow still trips it.
        assertThat(WallpaperFrameWatchdog().drawFrames(opening + List(150) { 60 * MS })).isTrue()
        // Slow from its first frame, it is judged from the first frame at 2 s on, 2040 ms; the window is slow from its 10th slow frame,
        // 2640 ms, and 3 s later it trips.
        val watchdog = WallpaperFrameWatchdog()
        assertThat(watchdog.drawFrames(List(93) { 60 * MS })).isFalse()
        assertThat(watchdog.onFrame(94 * 60 * MS)).isTrue()
    }

    @Test
    fun `a burst of slow frames lasting 1500 ms does not trip it, slowness that goes on does`() {
        assertThat(WallpaperFrameWatchdog().drawFrames(WARM_UP + CALM + List(25) { 60 * MS } + List(300) { 33 * MS })).isFalse()
        assertThat(WallpaperFrameWatchdog().drawFrames(WARM_UP + CALM + List(40) { 60 * MS } + List(300) { 33 * MS })).isTrue()
    }

    @Test
    fun `a break in the slowness starts the 3 seconds again`() {
        val burst = List(25) { 60 * MS }
        val calm = List(90) { 33 * MS }
        assertThat(WallpaperFrameWatchdog().drawFrames(WARM_UP + CALM + burst + calm + burst + calm + burst + calm)).isFalse()
    }

    @Test
    fun `a single long stall does not trip it`() {
        listOf(500 * MS, 1_500 * MS, 3_000 * MS).forEach { stall ->
            val frames = WARM_UP + List(30) { 33 * MS } + stall + List(60) { 33 * MS }
            assertThat(WallpaperFrameWatchdog().drawFrames(frames)).isFalse()
        }
    }

    @Test
    fun `one long stall among good frames does not trip it with too few frames for the percentile`() {
        listOf(1_500 * MS, 1_900 * MS).forEach { stall ->
            val watchdog = WallpaperFrameWatchdog(fps = 15)
            assertThat(watchdog.drawFrames(List(60) { 67 * MS } + stall + List(60) { 67 * MS })).isFalse()
        }
    }

    @Test
    fun `steady frames too slow to reach 10 in the window trip it 3 seconds after they fill a window after the warm-up`() {
        // At 250, 500 and 1000 ms the warm-up ends at 2 s, the first full window at 4 s; at 666 ms they end at 2.66 s and 5.33 s, at
        // 1500 ms at 3 s and 6 s. From 1000 ms on the window holds two frames, judged by the shorter.
        listOf(250 * MS to 28, 500 * MS to 14, 666 * MS to 13, 1_000 * MS to 7, 1_500 * MS to 6).forEach { (duration, framesToTrip) ->
            listOf(LIVE_WALLPAPER_FPS, LIVE_THUMBNAIL_FPS).forEach { fps ->
                assertWithMessage("$duration").that(WallpaperFrameWatchdog(fps).drawFrames(List(framesToTrip - 1) { duration })).isFalse()
                assertWithMessage("$duration").that(WallpaperFrameWatchdog(fps).drawFrames(List(framesToTrip) { duration })).isTrue()
            }
        }
    }

    @Test
    fun `one frame in 2 seconds is too few to judge`() {
        assertThat(WallpaperFrameWatchdog().drawFrames(List(10) { 2_000 * MS })).isFalse()
    }

    @Test
    fun `it trips when more than a tenth of the frames in the window are slow`() {
        val rarelySlow = List(20) { index -> if (index == 0) VSYNC_60_HZ * 4 else VSYNC_60_HZ * 2 }
        assertThat(WallpaperFrameWatchdog().drawFrames(List(10) { rarelySlow }.flatten())).isFalse()
        val oftenSlow = List(4) { index -> if (index == 0) VSYNC_60_HZ * 4 else VSYNC_60_HZ * 2 }
        assertThat(WallpaperFrameWatchdog().drawFrames(List(50) { oftenSlow }.flatten())).isTrue()
    }

    @Test
    fun `frames one 60 Hz vsync late do not trip it, whatever the panel's exact period`() {
        listOf(VSYNC_60_HZ, 16_683_350L, 16_700_000L).forEach { vsync ->
            assertThat(WallpaperFrameWatchdog().drawFrames(List(150) { vsync * 3 })).isFalse()
        }
        assertThat(WallpaperFrameWatchdog().drawFrames(List(150) { 50_040_000L })).isFalse()
    }

    @Test
    fun `frames two 60 Hz vsyncs late trip it`() {
        assertThat(WallpaperFrameWatchdog().drawFrames(List(150) { VSYNC_60_HZ * 4 })).isTrue()
    }

    @Test
    fun `frames of 54 ms do not trip it and frames over 54 ms do`() {
        assertThat(WallpaperFrameWatchdog().drawFrames(List(150) { 53_999_999L })).isFalse()
        assertThat(WallpaperFrameWatchdog().drawFrames(List(150) { 54_000_000L })).isFalse()
        assertThat(WallpaperFrameWatchdog().drawFrames(List(150) { 54_000_001L })).isTrue()
    }

    @Test
    fun `at 15 fps frames of 104 ms do not trip it and frames over 104 ms do`() {
        assertThat(WallpaperFrameWatchdog(fps = 15).drawFrames(List(150) { VSYNC_60_HZ * 4 })).isFalse()
        assertThat(WallpaperFrameWatchdog(fps = 15).drawFrames(List(150) { 104_000_000L })).isFalse()
        assertThat(WallpaperFrameWatchdog(fps = 15).drawFrames(List(150) { 104_000_001L })).isTrue()
    }

    @Test
    fun `once tripped it stays tripped`() {
        val watchdog = WallpaperFrameWatchdog()
        watchdog.drawFrames(List(80) { 100 * MS })
        assertThat(watchdog.hasTripped).isTrue()
        assertThat(watchdog.drawFrames(List(300) { 33 * MS }, startNanos = 9_000 * MS)).isTrue()
    }

    /** Draws a first frame at [startNanos], then one frame after each duration; returns the last verdict. */
    private fun WallpaperFrameWatchdog.drawFrames(durations: List<Long>, startNanos: Long = 0): Boolean {
        var now = startNanos
        var tripped = onFrame(now)
        durations.forEach { duration ->
            now += duration
            tripped = onFrame(now)
        }
        return tripped
    }
}
