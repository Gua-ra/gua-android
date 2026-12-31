/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun LiveArt(
    artwork: ChatArtwork,
    viewSize: Size,
    motion: WallpaperMotion,
    parallax: WallpaperParallax?,
    still: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val shader by produceState<LiveWallpaperShader?>(initialValue = null, artwork) {
        // Test harnesses that disable infinite animations show only the still.
        if (coroutineContext[InfiniteAnimationPolicy] != null) return@produceState
        value = LiveWallpaperShaders.get(context, artwork)
    }
    val readyShader = shader
    // Plate loading can fail after the shader has compiled, which marks the artwork unavailable.
    if (readyShader == null || !LiveWallpaperSession.isAvailable(artwork)) {
        still()
    } else {
        RunningLiveArt(
            shader = readyShader,
            artwork = artwork,
            viewSize = viewSize,
            motion = motion,
            parallax = parallax,
            still = still,
        )
    }
}

internal fun liveArtShowsStill(motion: WallpaperMotion, hasDrawn: Boolean, isNearRestart: Boolean = false): Boolean {
    return motion == WallpaperMotion.Still || !hasDrawn || isNearRestart
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun RunningLiveArt(
    shader: LiveWallpaperShader,
    artwork: ChatArtwork,
    viewSize: Size,
    motion: WallpaperMotion,
    parallax: WallpaperParallax?,
    still: @Composable () -> Unit,
) {
    val plate = if (artwork.hasPlate && motion != WallpaperMotion.Still) {
        val frame = liveWallpaperFrame(viewSize, artwork.anchor, shift = (parallax?.shift ?: 0).toFloat())
        rememberLiveWallpaperPlate(shader = shader, artwork = artwork, frame = frame.size)
    } else {
        null
    }
    val showsShader = motion != WallpaperMotion.Still && (plate != null || !artwork.hasPlate)
    var hasDrawn by remember(showsShader) { mutableStateOf(false) }
    // Restarts at the still's time, because the first live frame must match the still.
    val clock = remember(showsShader) { LiveWallpaperClock(artwork.stillTime) }
    val showsStill = liveArtShowsStill(motion, hasDrawn, clock.isNearRestart)
    Box(modifier = Modifier.fillMaxSize()) {
        if (artwork.hasPlate || showsStill) {
            Box(modifier = Modifier.placedIf(showsStill)) { still() }
        }
        if (showsShader) {
            LiveArtLayer(
                shader = shader,
                plate = plate,
                clock = clock,
                anchor = artwork.anchor,
                animates = motion == WallpaperMotion.Animating,
                parallax = parallax,
                onDraw = { hasDrawn = true },
            )
        }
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
                alpha = clock.opacity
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
