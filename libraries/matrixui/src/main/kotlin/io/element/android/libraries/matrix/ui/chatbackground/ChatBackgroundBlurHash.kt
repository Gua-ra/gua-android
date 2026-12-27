/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import io.element.android.libraries.designsystem.components.blurhash.rememberBlurHashImage
import kotlin.math.max

/** A loading photo's blurhash, cropped and aligned as the [width] x [height] photo will be. */
@Composable
fun ChatBackgroundBlurHash(
    blurhash: String?,
    width: Int,
    height: Int,
    alignX: Int,
    alignY: Int,
    modifier: Modifier = Modifier,
) {
    val image = rememberBlurHashImage(blurhash) ?: return
    Image(
        bitmap = image,
        contentDescription = null,
        modifier = modifier.fillMaxSize(),
        alignment = chatBackgroundPhotoAlignment(alignX, alignY),
        contentScale = PhotoShapeCrop(width, height),
    )
}

/** Stretches a blurhash to its photo's shape while drawing, as a layout cannot be as long as a 1 x 8192 photo covering the screen. */
internal data class PhotoShapeCrop(private val width: Int, private val height: Int) : ContentScale {
    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
        val scale = max(dstSize.width / width, dstSize.height / height)
        return ScaleFactor(scaleX = width * scale / srcSize.width, scaleY = height * scale / srcSize.height)
    }
}
