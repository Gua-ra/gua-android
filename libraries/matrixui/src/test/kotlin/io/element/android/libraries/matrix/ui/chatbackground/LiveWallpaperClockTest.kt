/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.compose.ui.geometry.Offset
import com.google.common.truth.Truth.assertThat
import org.junit.Test

private const val FRAME = LIVE_WALLPAPER_FRAME_NANOS
private const val VSYNC_60_HZ = 16_666_667L
private const val MS = 1_000_000L

class LiveWallpaperClockTest {
    @Test
    fun `u_time starts at the still's time and wraps every 30 minutes`() {
        assertThat(liveWallpaperTime(stillTime = 24f, elapsedSeconds = 0.0)).isEqualTo(24f)
        assertThat(liveWallpaperTime(stillTime = 24f, elapsedSeconds = 6.5)).isEqualTo(30.5f)
        assertThat(liveWallpaperTime(stillTime = 48f, elapsedSeconds = 1752.0)).isEqualTo(0f)
        assertThat(liveWallpaperTime(stillTime = 48f, elapsedSeconds = 1762.25)).isEqualTo(10.25f)
        assertThat(liveWallpaperTime(stillTime = 0f, elapsedSeconds = 3600.0 * 24 + 1)).isEqualTo(1f)
    }

    @Test
    fun `the live view fades through the still where the time wraps, and not at the start`() {
        assertThat(liveWallpaperRestartOpacity(stillTime = 0f, elapsedSeconds = 0.0)).isEqualTo(1f)
        assertThat(liveWallpaperRestartOpacity(stillTime = 0f, elapsedSeconds = 1799.0)).isEqualTo(1f)
        assertThat(liveWallpaperRestartOpacity(stillTime = 0f, elapsedSeconds = 1799.75)).isEqualTo(0.25f)
        assertThat(liveWallpaperRestartOpacity(stillTime = 0f, elapsedSeconds = 1800.0)).isEqualTo(0f)
        assertThat(liveWallpaperRestartOpacity(stillTime = 0f, elapsedSeconds = 1800.5)).isEqualTo(0.5f)
        assertThat(liveWallpaperRestartOpacity(stillTime = 0f, elapsedSeconds = 1801.0)).isEqualTo(1f)
        assertThat(liveWallpaperRestartOpacity(stillTime = 0f, elapsedSeconds = 3599.5)).isEqualTo(0.5f)
        assertThat(liveWallpaperRestartOpacity(stillTime = 48f, elapsedSeconds = 1752.0)).isEqualTo(0f)
    }

    @Test
    fun `the first frame is the still`() {
        val clock = LiveWallpaperClock(stillTime = 14f)
        assertThat(clock.time).isEqualTo(14f)
        assertThat(clock.onFrame(5_000_000_000L)).isTrue()
        assertThat(clock.time).isEqualTo(14f)
    }

    @Test
    fun `frames hold 30 fps on a 60 Hz display`() {
        val clock = LiveWallpaperClock(stillTime = 0f)
        val drawn = (0..12).map { vsync -> clock.onFrame(vsync * VSYNC_60_HZ) }
        assertThat(drawn).isEqualTo(List(13) { vsync -> vsync % 2 == 0 })
        assertThat(clock.time).isWithin(1e-4f).of(12 * VSYNC_60_HZ / 1e9f)
    }

    @Test
    fun `frames hold 30 fps on 90 and 120 Hz displays`() {
        listOf(11_111_111L to 3, 8_333_333L to 4).forEach { (vsync, vsyncsPerFrame) ->
            val clock = LiveWallpaperClock(stillTime = 0f)
            val drawn = (0..24).map { index -> clock.onFrame(index * vsync) }
            assertThat(drawn).isEqualTo(List(25) { index -> index % vsyncsPerFrame == 0 })
        }
    }

    @Test
    fun `a pause stops the time and resuming continues from where it paused`() {
        val clock = LiveWallpaperClock(stillTime = 24f)
        clock.onFrame(0)
        clock.onFrame(FRAME)
        clock.onFrame(2 * FRAME)
        val pausedAt = clock.time
        clock.resume()
        clock.onFrame(60_000_000_000L)
        assertThat(clock.time).isEqualTo(pausedAt)
        clock.onFrame(60_000_000_000L + FRAME)
        assertThat(clock.time).isWithin(1e-4f).of(24f + 3 * FRAME / 1e9f)
    }

    @Test
    fun `a stall moves the time by a tenth of a second at most, so the scene goes on from where it stopped`() {
        val clock = LiveWallpaperClock(stillTime = 48f)
        clock.onFrame(0)
        clock.onFrame(100 * MS)
        assertThat(clock.time).isWithin(1e-4f).of(48.1f)
        clock.onFrame(5_100 * MS)
        assertThat(clock.time).isWithin(1e-4f).of(48.2f)
        clock.onFrame(5_100 * MS + FRAME)
        assertThat(clock.time).isWithin(1e-4f).of(48.2f + FRAME / 1e9f)
    }

    @Test
    fun `each drawn frame takes the device's tilt at its vsync`() {
        val clock = LiveWallpaperClock(stillTime = 0f)
        clock.onFrame(0, tilt = Offset(0.2f, -0.1f))
        assertThat(clock.tilt).isEqualTo(Offset(0.2f, -0.1f))
        clock.onFrame(VSYNC_60_HZ, tilt = Offset(0.3f, 0f))
        assertThat(clock.tilt).isEqualTo(Offset(0.2f, -0.1f))
        clock.onFrame(2 * VSYNC_60_HZ, tilt = Offset(0.3f, 0f))
        assertThat(clock.tilt).isEqualTo(Offset(0.3f, 0f))
    }

    @Test
    fun `the frame loop sleeps until shortly before the next frame is due`() {
        assertThat(liveWallpaperWakeDelayMillis(frameTimeNanos = 0, nowNanos = 2 * MS)).isEqualTo(21)
        assertThat(liveWallpaperWakeDelayMillis(frameTimeNanos = 1_000 * MS, nowNanos = 1_000 * MS)).isEqualTo(23)
        assertThat(liveWallpaperWakeDelayMillis(frameTimeNanos = 0, nowNanos = 30 * MS)).isEqualTo(0)
        assertThat(liveWallpaperWakeDelayMillis(frameTimeNanos = 0, nowNanos = 2 * MS, frameNanos = 2 * FRAME)).isEqualTo(54)
    }
}
