/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.designsystem.utils.LocalUiTestMode

/** How long the thermal status has to stay below moderate before the wallpapers move again. */
private const val THERMAL_COOL_DOWN_MILLIS = 60_000L

/** Whether [artwork] animates here once nothing covers or pauses it. */
@Composable
fun rememberLiveWallpaperCanAnimate(artwork: ChatArtwork): Boolean {
    // The preview and screenshot hosts cannot register the platform listeners below.
    if (LocalInspectionMode.current || LocalUiTestMode.current) return false
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        artwork.isLive &&
        LiveWallpaperSession.isAvailable(artwork) &&
        rememberWallpaperMotion(isCovered = false) != WallpaperMotion.Still
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun rememberWallpaperMotion(
    isCovered: Boolean,
    isOverFrameBudget: Boolean = LiveWallpaperSession.isOverFrameBudget,
): WallpaperMotion {
    val context = LocalContext.current
    val powerManager = remember(context) { context.getSystemService(PowerManager::class.java) }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val animationsEnabled by rememberAnimatorsEnabled()
    val isPowerSaveMode by rememberPowerSaveMode(context, powerManager)
    val isThermalThrottled = rememberThermalThrottling(context)
    val isHidden = LocalLiveWallpaperHidden.current
    return WallpaperMotionPolicy(
        isOnScreen = lifecycleState.isAtLeast(Lifecycle.State.RESUMED) && !isHidden,
        isCovered = isCovered,
        animationsEnabled = animationsEnabled,
        isPowerSaveMode = isPowerSaveMode,
        isThermalThrottled = isThermalThrottled,
        isOverFrameBudget = isOverFrameBudget,
    ).motion
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun rememberAnimatorsEnabled(): State<Boolean> {
    val enabled = remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(Unit) {
        val listener = ValueAnimator.DurationScaleChangeListener { scale -> enabled.value = scale > 0f }
        ValueAnimator.registerDurationScaleChangeListener(listener)
        onDispose { ValueAnimator.unregisterDurationScaleChangeListener(listener) }
    }
    return enabled
}

@Composable
private fun rememberPowerSaveMode(context: Context, powerManager: PowerManager?): State<Boolean> {
    val isPowerSaveMode = remember(powerManager) { mutableStateOf(powerManager?.isPowerSaveMode == true) }
    DisposableEffect(context, powerManager) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                isPowerSaveMode.value = powerManager?.isPowerSaveMode == true
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    return isPowerSaveMode
}

@RequiresApi(Build.VERSION_CODES.Q)
@Composable
private fun rememberThermalThrottling(context: Context): Boolean {
    val throttling = remember(context) {
        context.applicationContext.getSystemService(PowerManager::class.java)?.let(WallpaperThermalThrottling::of)
    }
    return throttling?.isThrottled == true
}

/**
 * Throttled from the moment the thermal status reaches moderate until it has stayed below for [THERMAL_COOL_DOWN_MILLIS]. Stopping the
 * shader cools a warm phone and running it warms it again, so without the wait a phone near the limit would stop and start it over and over.
 * One for the app, which follows the status from the first wallpaper on, so a wallpaper that opens during the wait also waits for the rest.
 */
@RequiresApi(Build.VERSION_CODES.Q)
private class WallpaperThermalThrottling(private val powerManager: PowerManager) {
    var isThrottled by mutableStateOf(isThermalThrottling(powerManager.currentThermalStatus))
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val endCoolDown = Runnable { isThrottled = false }

    init {
        // Called on the main thread.
        powerManager.addThermalStatusListener { status -> follow(status) }
    }

    /** Changes below moderate do not start the wait again. */
    private fun follow(status: Int) {
        if (isThermalThrottling(status)) {
            handler.removeCallbacks(endCoolDown)
            isThrottled = true
        } else if (isThrottled && !handler.hasCallbacks(endCoolDown)) {
            handler.postDelayed(endCoolDown, THERMAL_COOL_DOWN_MILLIS)
        }
    }

    companion object {
        private var current: WallpaperThermalThrottling? = null

        /** Shared for the application's [powerManager]: its listener lasts as long as the app, so it must not hold a screen. Main thread only. */
        fun of(powerManager: PowerManager): WallpaperThermalThrottling {
            val shared = current?.takeIf { it.powerManager === powerManager }
            // A missed callback would otherwise last until the status changes again.
            shared?.follow(powerManager.currentThermalStatus)
            return shared ?: WallpaperThermalThrottling(powerManager).also { current = it }
        }
    }
}
