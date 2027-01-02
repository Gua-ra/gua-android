/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.UnitPoint
import io.element.android.libraries.core.extensions.runCatchingExceptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap

internal const val LIVE_STILL_WIDTH = 1290f
internal const val LIVE_STILL_HEIGHT = 2796f

/** Declared only by the shaders of artworks with a plate. */
private const val PLATE_UNIFORM = "u_plate"

/** Component count of each float uniform. */
internal val LIVE_WALLPAPER_UNIFORMS = mapOf(
    "u_res" to 2,
    "u_time" to 1,
    "u_dark" to 1,
    "u_pulse" to 1,
    "u_tilt" to 2,
    "u_origin" to 2,
)

private val STILL_FADE = tween<Float>(durationMillis = 1_000, easing = LinearEasing)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun LiveArt(
    artwork: ChatArtwork,
    viewSize: Size,
    motion: WallpaperMotion,
    parallax: WallpaperParallax?,
    still: @Composable () -> Unit,
) {
    // Plate loading can fail after the shader has compiled, which marks the artwork unavailable.
    val shader = rememberLiveWallpaperShader(artwork)?.takeIf { LiveWallpaperSession.isAvailable(artwork) }
    val isStill = motion == WallpaperMotion.Still
    val fade = remember { LiveStillFade(isStill) }
    val keepsLiveView = !isStill || !fade.hasEnded
    val plate = if (shader != null && keepsLiveView && artwork.hasPlate) {
        val frame = liveWallpaperFrame(viewSize, artwork.anchor, shift = (parallax?.shift ?: 0).toFloat())
        rememberLiveWallpaperPlate(shader = shader, artwork = artwork, frame = frame.size)
    } else {
        null
    }
    val showsShader = shader != null && keepsLiveView && (plate != null || !artwork.hasPlate)
    var hasDrawn by remember(showsShader) { mutableStateOf(false) }
    // Restarts at the still's time, because the first live frame must match the still.
    val clock = remember(showsShader) { LiveWallpaperClock(artwork.stillTime) }
    val isLiveOnScreen by rememberUpdatedState(showsShader && hasDrawn)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(isStill) {
        // The frame clock is paused below STARTED, which would delay the fade until the app returns to the foreground.
        val animates = isLiveOnScreen && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && ValueAnimator.areAnimatorsEnabled()
        if (isStill) fade.toStill(animates) else fade.toLive()
    }
    val showsStill = liveArtShowsStill(motion, hasDrawn, isNearRestart = clock.isNearRestart, isFading = fade.isFading)
    Box(modifier = Modifier.fillMaxSize()) {
        // Remains composed while hidden to retain the decoded image.
        Box(modifier = Modifier.placedIf(showsStill)) { still() }
        if (shader != null && showsShader) {
            LiveArtLayer(
                shader = shader,
                plate = plate,
                clock = clock,
                fade = fade,
                anchor = artwork.anchor,
                animates = motion == WallpaperMotion.Animating,
                parallax = parallax,
                onDraw = { hasDrawn = true },
            )
        }
    }
}

internal fun liveArtShowsStill(motion: WallpaperMotion, hasDrawn: Boolean, isNearRestart: Boolean = false, isFading: Boolean = false): Boolean {
    return motion == WallpaperMotion.Still || !hasDrawn || isNearRestart || isFading
}

/** Remains `null` in test harnesses that disable infinite animations. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun rememberLiveWallpaperShader(artwork: ChatArtwork): LiveWallpaperShader? {
    val context = LocalContext.current
    val stopsInfiniteAnimations = rememberCoroutineScope().coroutineContext[InfiniteAnimationPolicy] != null
    val shader by produceState(initialValue = LiveWallpaperShaders.compiled(artwork).takeUnless { stopsInfiniteAnimations }, artwork) {
        if (!stopsInfiniteAnimations) value = LiveWallpaperShaders.get(context, artwork)
    }
    return shader
}

/** Do not read [opacity] in composition. It changes on every frame of a fade. */
@Stable
private class LiveStillFade(isStill: Boolean) {
    var opacity by mutableFloatStateOf(1f)
        private set

    var isFading by mutableStateOf(false)
        private set

    var hasEnded by mutableStateOf(isStill)
        private set

    suspend fun toStill(animates: Boolean) {
        if (animates) {
            isFading = true
            animate(initialValue = opacity, targetValue = 0f, animationSpec = STILL_FADE) { value, _ -> opacity = value }
        }
        hasEnded = true
        isFading = false
        opacity = 1f
    }

    suspend fun toLive() {
        hasEnded = false
        if (opacity < 1f) {
            isFading = true
            animate(initialValue = opacity, targetValue = 1f, animationSpec = STILL_FADE) { value, _ -> opacity = value }
        }
        isFading = false
    }
}

private fun Modifier.placedIf(isPlaced: Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { if (isPlaced) placeable.place(0, 0) }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun rememberLiveWallpaperPlate(shader: LiveWallpaperShader, artwork: ChatArtwork, frame: Size): LiveWallpaperPlate? {
    val context = LocalContext.current
    val isLight = ElementTheme.isLightTheme
    var plate by remember(artwork, isLight) { mutableStateOf<LiveWallpaperPlate?>(null) }
    LaunchedEffect(artwork, isLight, frame) {
        loadLiveWallpaperPlate(context, artwork, isLight, frame)?.let { plate = it }
    }
    ReleasePlateEffect(shader)
    return plate
}

/** Releases the plate when the caller leaves the composition. The cached shader would otherwise retain its bitmap. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun ReleasePlateEffect(shader: LiveWallpaperShader) {
    DisposableEffect(shader) {
        onDispose { shader.releasePlate() }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LiveArtLayer(
    shader: LiveWallpaperShader,
    plate: LiveWallpaperPlate?,
    clock: LiveWallpaperClock,
    fade: LiveStillFade,
    anchor: UnitPoint,
    animates: Boolean,
    parallax: WallpaperParallax?,
    onDraw: () -> Unit,
) {
    val isDark = !ElementTheme.isLightTheme
    val sensor = parallax?.sensor
    LaunchedEffect(clock, animates, sensor) {
        if (!animates) return@LaunchedEffect
        clock.resume()
        val watchdog = WallpaperFrameWatchdog()
        while (isActive) {
            val drawnFrameNanos = withInfiniteAnimationFrameNanos { frameTimeNanos ->
                val isDrawn = clock.onFrame(frameTimeNanos, tilt = sensor?.value ?: Offset.Zero)
                if (isDrawn && watchdog.onFrame(frameTimeNanos) && !LiveWallpaperSession.isOverFrameBudget) {
                    Timber.w("The live wallpaper is too slow on this device; showing stills until the app restarts")
                    LiveWallpaperSession.isOverFrameBudget = true
                }
                if (isDrawn) frameTimeNanos else null
            }
            if (drawnFrameNanos != null) {
                delay(liveWallpaperWakeDelayMillis(drawnFrameNanos, System.nanoTime()))
            }
        }
    }
    val shift = (parallax?.shift ?: 0).toFloat()
    Box(
        modifier = Modifier
            .fillMaxSize()
            // The offscreen layer caches the rendered frame, avoiding shader execution when the timeline scrolls.
            .graphicsLayer {
                alpha = clock.opacity * fade.opacity
                clip = true
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .wallpaperGrain(rememberWallpaperGrain())
            .drawBehind {
                val frame = liveWallpaperFrame(size, anchor, shift)
                drawLiveWallpaper(shader, plate, frame = frame, time = clock.time, tilt = clock.tilt, isDark = isDark)
                onDraw()
            }
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun DrawScope.drawLiveWallpaper(
    shader: LiveWallpaperShader,
    plate: LiveWallpaperPlate?,
    frame: Rect,
    time: Float,
    tilt: Offset,
    isDark: Boolean,
) {
    with(shader.runtimeShader) {
        // fragCoord is relative to the top left of the brush, which covers the whole frame.
        setFloatUniform("u_res", frame.width, frame.height)
        // u_origin (0, 0) selects the shader's default position; u_pulse 0 disables the send effect.
        setFloatUniform("u_origin", 0f, 0f)
        setFloatUniform("u_time", time)
        setFloatUniform("u_dark", if (isDark) 1f else 0f)
        setFloatUniform("u_pulse", 0f)
        setFloatUniform("u_tilt", tilt.x, tilt.y)
        // setInputBuffer bypasses colour management. The shaders expect the stored pixel values.
        if (plate != null) setInputBuffer(PLATE_UNIFORM, plate.shaderOver(frame.size))
    }
    translate(left = frame.left, top = frame.top) {
        drawRect(shader.brush, size = frame.size)
    }
}

/** Returns the still's rectangle in view coordinates. The shaders scale with `u_res` and match the still only over the same rectangle. */
internal fun liveWallpaperFrame(viewSize: Size, anchor: UnitPoint, shift: Float = 0f): Rect {
    val frame = wallpaperStillRect(
        viewWidth = viewSize.width.toDouble(),
        viewHeight = viewSize.height.toDouble(),
        anchorX = anchor.x.toDouble(),
        anchorY = anchor.y.toDouble(),
        shift = shift.toDouble(),
    )
    return Rect(Offset(frame.left.toFloat(), frame.top.toFloat()), Size(frame.width.toFloat(), frame.height.toFloat()))
}

/** Shared by all screens. Set the uniforms and the plate immediately before each draw. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal data class LiveWallpaperShader(val runtimeShader: RuntimeShader, val brush: ShaderBrush) {
    fun releasePlate() = runtimeShader.setInputBuffer(PLATE_UNIFORM, BitmapShader(createBitmap(1, 1), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object LiveWallpaperShaders {
    private val shaders = ConcurrentHashMap<ChatArtwork, LiveWallpaperShader>()
    private val compiling = Mutex()

    suspend fun get(context: Context, artwork: ChatArtwork): LiveWallpaperShader? = shaders[artwork] ?: compiling.withLock {
        shaders[artwork] ?: withContext(Dispatchers.Default) { compile(context, artwork) }
    }

    fun compiled(artwork: ChatArtwork): LiveWallpaperShader? = shaders[artwork]

    private fun compile(context: Context, artwork: ChatArtwork): LiveWallpaperShader? {
        val file = artwork.shaderFile ?: return null
        if (!LiveWallpaperSession.isAvailable(artwork)) return null
        return runCatchingExceptions {
            val source = context.assets.open(wallpaperAssetPath(file)).bufferedReader().use { it.readText() }
            val runtimeShader = RuntimeShader(source)
            LiveWallpaperShader(runtimeShader, ShaderBrush(runtimeShader))
        }
            .onSuccess { shaders[artwork] = it }
            .onFailure { if (LiveWallpaperSession.reportUnavailable(artwork)) Timber.w(it, "Could not create the live wallpaper %s", artwork.id) }
            .getOrNull()
    }
}
