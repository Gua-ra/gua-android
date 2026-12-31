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

/** Ends just after the warm-up. The next interval is the first one measured. */
private val WARM_UP = List((WATCHDOG_WARM_UP_NANOS / (33 * MS) + 1).toInt()) { 33 * MS }

private val CALM = List(60) { 33 * MS }

class WallpaperFrameWatchdogTest {
    @Test
    fun `frames within the budget do not trip the watchdog`() {
        assertThat(WallpaperFrameWatchdog().drawFrames(List(300) { 33 * MS })).isFalse()
    }

    @Test
    fun `slow frames trip the watchdog after the window stays over the limit for 3 seconds`() {
        // The window becomes slow at the 10th slow frame (600 ms). The 60th slow frame is 3 s later.
        val watchdog = WallpaperFrameWatchdog()
        assertThat(watchdog.drawFrames(WARM_UP + List(59) { 60 * MS })).isFalse()
        assertThat(watchdog.onFrame(WARM_UP.sum() + 60 * 60 * MS)).isTrue()
    }

    @Test
    fun `frames during the warm-up are not measured`() {
        val opening = listOf(400 * MS) + List(4) { 60 * MS } + List(8) { 33 * MS } + List(6) { 120 * MS }
        assertThat(opening.sum()).isLessThan(WATCHDOG_WARM_UP_NANOS)
        assertThat(WallpaperFrameWatchdog().drawFrames(opening + List(300) { 33 * MS })).isFalse()
        assertThat(WallpaperFrameWatchdog().drawFrames(opening + List(150) { 60 * MS })).isTrue()
        // Measurement starts at 2040 ms, the window becomes slow at the 10th measured frame (2640 ms) and the watchdog trips 3 s later.
        val watchdog = WallpaperFrameWatchdog()
        assertThat(watchdog.drawFrames(List(93) { 60 * MS })).isFalse()
        assertThat(watchdog.onFrame(94 * 60 * MS)).isTrue()
    }

    @Test
    fun `a short burst of slow frames does not trip the watchdog but sustained slow frames do`() {
        assertThat(WallpaperFrameWatchdog().drawFrames(WARM_UP + CALM + List(25) { 60 * MS } + List(300) { 33 * MS })).isFalse()
        assertThat(WallpaperFrameWatchdog().drawFrames(WARM_UP + CALM + List(40) { 60 * MS } + List(300) { 33 * MS })).isTrue()
    }

    @Test
    fun `a recovery between bursts of slow frames resets the 3-second period`() {
        val burst = List(25) { 60 * MS }
        val calm = List(90) { 33 * MS }
        assertThat(WallpaperFrameWatchdog().drawFrames(WARM_UP + CALM + burst + calm + burst + calm + burst + calm)).isFalse()
    }

    @Test
    fun `a single long stall does not trip the watchdog`() {
        listOf(500 * MS, 1_500 * MS, 3_000 * MS).forEach { stall ->
            val frames = WARM_UP + List(30) { 33 * MS } + stall + List(60) { 33 * MS }
            assertThat(WallpaperFrameWatchdog().drawFrames(frames)).isFalse()
        }
    }

    @Test
    fun `a single stall does not trip the watchdog when the window has too few frames for the percentile`() {
        listOf(1_500 * MS, 1_900 * MS).forEach { stall ->
            val watchdog = WallpaperFrameWatchdog(fps = 15)
            assertThat(watchdog.drawFrames(List(60) { 67 * MS } + stall + List(60) { 67 * MS })).isFalse()
        }
    }

    @Test
    fun `steady slow frames below the minimum count trip the watchdog 3 seconds after the first full window`() {
        // The warm-up ends and the first window is full after 2 s and 4 s (250, 500 and 1000 ms), 2.66 s and 5.33 s (666 ms),
        // or 3 s and 6 s (1500 ms).
        listOf(250 * MS to 28, 500 * MS to 14, 666 * MS to 13, 1_000 * MS to 7, 1_500 * MS to 6).forEach { (duration, framesToTrip) ->
            listOf(LIVE_WALLPAPER_FPS, LIVE_THUMBNAIL_FPS).forEach { fps ->
                assertWithMessage("$duration").that(WallpaperFrameWatchdog(fps).drawFrames(List(framesToTrip - 1) { duration })).isFalse()
                assertWithMessage("$duration").that(WallpaperFrameWatchdog(fps).drawFrames(List(framesToTrip) { duration })).isTrue()
            }
        }
    }

    @Test
    fun `a window with a single frame is not evaluated`() {
        assertThat(WallpaperFrameWatchdog().drawFrames(List(10) { 2_000 * MS })).isFalse()
    }

    @Test
    fun `the watchdog trips when more than 10 percent of the frames in the window are slow`() {
        val rarelySlow = List(20) { index -> if (index == 0) VSYNC_60_HZ * 4 else VSYNC_60_HZ * 2 }
        assertThat(WallpaperFrameWatchdog().drawFrames(List(10) { rarelySlow }.flatten())).isFalse()
        val oftenSlow = List(4) { index -> if (index == 0) VSYNC_60_HZ * 4 else VSYNC_60_HZ * 2 }
        assertThat(WallpaperFrameWatchdog().drawFrames(List(50) { oftenSlow }.flatten())).isTrue()
    }

    @Test
    fun `frames delayed by one vsync on a 60 Hz display do not trip the watchdog`() {
        listOf(VSYNC_60_HZ, 16_683_350L, 16_700_000L).forEach { vsync ->
            assertThat(WallpaperFrameWatchdog().drawFrames(List(150) { vsync * 3 })).isFalse()
        }
        assertThat(WallpaperFrameWatchdog().drawFrames(List(150) { 50_040_000L })).isFalse()
    }

    @Test
    fun `frames delayed by two vsyncs on a 60 Hz display trip the watchdog`() {
        assertThat(WallpaperFrameWatchdog().drawFrames(List(150) { VSYNC_60_HZ * 4 })).isTrue()
    }

    @Test
    fun `only frames longer than 54 ms trip the watchdog at 30 fps`() {
        assertThat(WallpaperFrameWatchdog().drawFrames(List(150) { 53_999_999L })).isFalse()
        assertThat(WallpaperFrameWatchdog().drawFrames(List(150) { 54_000_000L })).isFalse()
        assertThat(WallpaperFrameWatchdog().drawFrames(List(150) { 54_000_001L })).isTrue()
    }

    @Test
    fun `only frames longer than 104 ms trip the watchdog at 15 fps`() {
        assertThat(WallpaperFrameWatchdog(fps = 15).drawFrames(List(150) { VSYNC_60_HZ * 4 })).isFalse()
        assertThat(WallpaperFrameWatchdog(fps = 15).drawFrames(List(150) { 104_000_000L })).isFalse()
        assertThat(WallpaperFrameWatchdog(fps = 15).drawFrames(List(150) { 104_000_001L })).isTrue()
    }

    @Test
    fun `the watchdog stays tripped after the frame rate recovers`() {
        val watchdog = WallpaperFrameWatchdog()
        watchdog.drawFrames(List(80) { 100 * MS })
        assertThat(watchdog.hasTripped).isTrue()
        assertThat(watchdog.drawFrames(List(300) { 33 * MS }, startNanos = 9_000 * MS)).isTrue()
    }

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
