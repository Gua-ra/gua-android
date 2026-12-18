/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.core.extensions.runCatchingExceptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.math.roundToInt

/** A painted picture with the still's framing, which a live artwork's shader samples and moves. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class LiveWallpaperPlate(val bitmap: Bitmap) {
    private val toFrame = Matrix()
    private val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        // The default samples the nearest pixel inside a RuntimeShader.
        filterMode = BitmapShader.FILTER_MODE_LINEAR
    }

    /** The shaders read a plate in the frame's pixels. */
    fun shaderOver(frame: Size): BitmapShader {
        toFrame.setScale(frame.width / bitmap.width, frame.height / bitmap.height)
        shader.setLocalMatrix(toFrame)
        return shader
    }
}

/** The size a plate drawn over [frame] is decoded at: the frame's, but never larger than the picture. */
internal fun liveWallpaperPlateSize(frame: Size) = IntSize(
    width = frame.width.roundToInt().coerceIn(1, LIVE_STILL_WIDTH.toInt()),
    height = frame.height.roundToInt().coerceIn(1, LIVE_STILL_HEIGHT.toInt()),
)

/** Null if the picture cannot be decoded; then [artwork] shows its still until the app restarts. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal suspend fun loadLiveWallpaperPlate(
    context: Context,
    artwork: ChatArtwork,
    isLight: Boolean,
    frame: Size,
): LiveWallpaperPlate? = withContext(Dispatchers.IO) {
    val file = artwork.plateFile(isLight) ?: return@withContext null
    runCatchingExceptions {
        val size = liveWallpaperPlateSize(frame)
        val source = ImageDecoder.createSource(context.assets, wallpaperAssetPath(file))
        LiveWallpaperPlate(ImageDecoder.decodeBitmap(source) { decoder, _, _ -> decoder.setTargetSize(size.width, size.height) })
    }
        .onFailure { if (LiveWallpaperSession.reportUnavailable(artwork)) Timber.w(it, "Could not load the plate %s", file) }
        .getOrNull()
}
