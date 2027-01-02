/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.view.Surface
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

private const val TILT_MAX_ANGLE_DEGREES = 20.0
private const val TILT_RECENTRE_SECONDS = 2.0
private const val TILT_SMOOTHING_SECONDS = 0.06
private const val TILT_MAX_STEP_SECONDS = 0.1
private const val PARALLAX_SHIFT_SHARE = 0.015

private val FULL_TILT = sin(TILT_MAX_ANGLE_DEGREES * PI / 180)

/** Components range from -1 to 1. (1, 0) places the viewer to the right of the screen, and (0, 1) above it. */
internal data class WallpaperTiltVector(val x: Double, val y: Double) {
    companion object {
        val Zero = WallpaperTiltVector(0.0, 0.0)
    }
}

/** Tracks the tilt in device coordinates, relative to a reference direction that gradually returns to the screen normal. */
internal class WallpaperTiltTracker {
    var tilt = WallpaperTiltVector.Zero
        private set

    private var viewerX = 0.0
    private var viewerY = 0.0
    private var viewerZ = 1.0
    private var lastSeconds: Double? = null

    /** Rates in rad/s around the device's x (right), y (top) and z (out of the screen) axes, right-hand rule. */
    fun sample(timeSeconds: Double, rateX: Double, rateY: Double, rateZ: Double) {
        val last = lastSeconds
        lastSeconds = timeSeconds
        if (last == null) return
        val dt = min(max(timeSeconds - last, 0.0), TILT_MAX_STEP_SECONDS)
        // v -= (rate × v) dt, in device coordinates.
        setViewer(
            x = viewerX - (rateY * viewerZ - rateZ * viewerY) * dt,
            y = viewerY - (rateZ * viewerX - rateX * viewerZ) * dt,
            z = viewerZ - (rateX * viewerY - rateY * viewerX) * dt,
        )
        val recentre = 1 - exp(-dt / TILT_RECENTRE_SECONDS)
        setViewer(x = viewerX * (1 - recentre), y = viewerY * (1 - recentre), z = viewerZ * (1 - recentre) + recentre)
        val targetX = tanh(viewerX / FULL_TILT)
        val targetY = tanh(viewerY / FULL_TILT)
        val smoothing = 1 - exp(-dt / TILT_SMOOTHING_SECONDS)
        tilt = WallpaperTiltVector(x = tilt.x + (targetX - tilt.x) * smoothing, y = tilt.y + (targetY - tilt.y) * smoothing)
    }

    fun stop() {
        lastSeconds = null
    }

    fun continueFrom(tilt: WallpaperTiltVector) {
        this.tilt = tilt
    }

    fun reset() {
        stop()
        setViewer(0.0, 0.0, 1.0)
        tilt = WallpaperTiltVector.Zero
    }

    private fun setViewer(x: Double, y: Double, z: Double) {
        val length = sqrt(x * x + y * y + z * z)
        viewerX = x / length
        viewerY = y / length
        viewerZ = z / length
    }
}

/** Converts [tilt] from device to interface coordinates. [surfaceRotation] is a `Surface.ROTATION_*` value. */
internal fun wallpaperTiltInInterface(surfaceRotation: Int, tilt: WallpaperTiltVector): WallpaperTiltVector = when (surfaceRotation) {
    Surface.ROTATION_90 -> WallpaperTiltVector(x = -tilt.y, y = tilt.x)
    Surface.ROTATION_180 -> WallpaperTiltVector(x = -tilt.x, y = -tilt.y)
    Surface.ROTATION_270 -> WallpaperTiltVector(x = tilt.y, y = -tilt.x)
    else -> tilt
}

internal fun wallpaperParallaxShift(viewWidth: Double, viewHeight: Double): Double = PARALLAX_SHIFT_SHARE * max(viewWidth, viewHeight)

internal data class WallpaperStillRect(val left: Double, val top: Double, val width: Double, val height: Double)

/** Returns the still's rectangle, aspect-filled over the view plus an overscan of [shift] on every side. Full tilt moves it by [shift]. */
internal fun wallpaperStillRect(
    viewWidth: Double,
    viewHeight: Double,
    anchorX: Double,
    anchorY: Double,
    shift: Double,
    tilt: WallpaperTiltVector = WallpaperTiltVector.Zero,
): WallpaperStillRect {
    val boxWidth = viewWidth + 2 * shift
    val boxHeight = viewHeight + 2 * shift
    val scale = max(boxWidth / LIVE_STILL_WIDTH.toDouble(), boxHeight / LIVE_STILL_HEIGHT.toDouble())
    val width = LIVE_STILL_WIDTH * scale
    val height = LIVE_STILL_HEIGHT * scale
    return WallpaperStillRect(
        left = -shift - (width - boxWidth) * anchorX - tilt.x * shift,
        top = -shift - (height - boxHeight) * anchorY + tilt.y * shift,
        width = width,
        height = height,
    )
}
