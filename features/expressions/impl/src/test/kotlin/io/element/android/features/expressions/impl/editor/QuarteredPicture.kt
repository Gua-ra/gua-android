/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.editor

import android.graphics.Bitmap
import android.graphics.Color
import com.google.common.truth.Truth.assertWithMessage
import kotlin.math.abs

private const val STEP = 5
private const val COLOR_TOLERANCE = 100
private val quarterColors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.MAGENTA)

internal val someEditorFrames = listOf(
    EditorFrame.Initial,
    EditorFrame(scale = 2f, offsetX = 0f, offsetY = 0f),
    EditorFrame(scale = 3f, offsetX = 0.3f, offsetY = -0.2f),
    EditorFrame(scale = EditorGeometry.MAX_SCALE, offsetX = -0.5f, offsetY = 0.4f),
    EditorFrame(scale = 0.5f, offsetX = 0.25f, offsetY = -0.125f),
)

/** A picture with a colour in each quarter: its pixels tell where it was drawn, how large and which way round. */
internal fun aQuarteredPicture(width: Int, height: Int): Bitmap = aBitmap(width, height) { x, y -> quarterColor(x, y, width, height) }

internal fun quarterColor(x: Int, y: Int, width: Int, height: Int): Int = quarterColors[(if (x < width / 2) 0 else 1) + (if (y < height / 2) 0 else 2)]

internal fun aBitmap(width: Int, height: Int, colorAt: (x: Int, y: Int) -> Int): Bitmap =
    Bitmap.createBitmap(IntArray(width * height) { colorAt(it % width, it / width) }, width, height, Bitmap.Config.ARGB_8888)

/** Compares points all over [drawing], except close to the edges of the quarters, where scaling mixes the colours. */
internal fun assertDrawnAt(name: String, drawing: Bitmap, picture: Bitmap, destination: FrameRect) {
    val margin = 3 + destination.width / picture.width
    val edgesX = listOf(destination.left, destination.left + destination.width / 2, destination.right)
    val edgesY = listOf(destination.top, destination.top + destination.height / 2, destination.bottom)
    val columns = (0 until drawing.width step STEP).filter { x -> edgesX.none { abs(it - x) < margin } }
    val rows = (0 until drawing.height step STEP).filter { y -> edgesY.none { abs(it - y) < margin } }
    columns.forEach { x ->
        rows.forEach { y ->
            val isInside = x > destination.left && x < destination.right && y > destination.top && y < destination.bottom
            val expected = if (isInside) {
                quarterColors[(if (x < edgesX[1]) 0 else 1) + (if (y < edgesY[1]) 0 else 2)]
            } else {
                null
            }
            assertWithMessage("$name at $x, $y").that(quarterColorOf(drawing.getPixel(x, y))).isEqualTo(expected)
        }
    }
}

/** Null for anything that is not a colour of the picture. */
private fun quarterColorOf(pixel: Int): Int? = quarterColors.firstOrNull { color ->
    abs(Color.red(color) - Color.red(pixel)) + abs(Color.green(color) - Color.green(pixel)) + abs(Color.blue(color) - Color.blue(pixel)) < COLOR_TOLERANCE
}
