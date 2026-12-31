/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.os.PowerManager

enum class WallpaperMotion {
    Animating,

    Paused,

    Still,
}

data class WallpaperMotionPolicy(
    val isOnScreen: Boolean,
    val isCovered: Boolean,
    val animationsEnabled: Boolean,
    val isPowerSaveMode: Boolean,
    val thermalStatus: Int,
    val isOverFrameBudget: Boolean,
) {
    val motion: WallpaperMotion
        get() = when {
            asksForStill() -> WallpaperMotion.Still
            !isOnScreen || isCovered -> WallpaperMotion.Paused
            else -> WallpaperMotion.Animating
        }

    private fun asksForStill(): Boolean {
        val isThermalThrottled = thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
        return !animationsEnabled || isPowerSaveMode || isThermalThrottled || isOverFrameBudget
    }
}
