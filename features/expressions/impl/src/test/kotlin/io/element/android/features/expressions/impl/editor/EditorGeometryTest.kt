/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.editor

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EditorGeometryTest {
    @Test
    fun `fits and centres the image in the canvas`() {
        assertThat(EditorGeometry.destination(sourceWidth = 1000, sourceHeight = 500, canvasSide = 512f, frame = EditorFrame.Initial))
            .isEqualTo(FrameRect(left = 0f, top = 128f, right = 512f, bottom = 384f))
    }

    @Test
    fun `applies zoom around the centre and offsets as fractions of the canvas side`() {
        val frame = EditorFrame(scale = 2f, offsetX = 0.25f, offsetY = -0.125f)

        assertThat(EditorGeometry.destination(sourceWidth = 100, sourceHeight = 100, canvasSide = 512f, frame = frame))
            .isEqualTo(FrameRect(left = -128f, top = -320f, right = 896f, bottom = 704f))
    }

    @Test
    fun `scales the destination proportionally to the canvas side`() {
        val frame = EditorFrame(scale = 1.5f, offsetX = 0.1f, offsetY = 0.2f)
        val preview = EditorGeometry.destination(800, 600, canvasSide = 1024f, frame = frame)
        val output = EditorGeometry.destination(800, 600, canvasSide = 512f, frame = frame)

        assertThat(preview.left / 2).isWithin(0.001f).of(output.left)
        assertThat(preview.width / 2).isWithin(0.001f).of(output.width)
    }

    @Test
    fun `converts pan gestures from preview pixels to canvas fractions and clamps zoom and offset`() {
        val moved = EditorGeometry.transformed(EditorFrame.Initial, zoom = 2f, panX = 100f, panY = -50f, canvasSide = 400f)
        assertThat(moved).isEqualTo(EditorFrame(scale = 2f, offsetX = 0.25f, offsetY = -0.125f))

        val clamped = EditorGeometry.transformed(moved, zoom = 100f, panX = 10_000f, panY = 0f, canvasSide = 400f)
        assertThat(clamped.scale).isEqualTo(EditorGeometry.MAX_SCALE)
        assertThat(clamped.offsetX).isEqualTo(1f)
    }

    @Test
    fun `scales the 6 px output outline to source pixels`() {
        assertThat(EditorGeometry.outlineWidth(1024, 512)).isEqualTo(12f)
    }

    @Test
    fun `reduces the text size when the text exceeds the available width`() {
        assertThat(EditorGeometry.textSize(measuredWidthAtFullSize = 200f)).isEqualTo(EditorGeometry.TEXT_SIZE)
        assertThat(EditorGeometry.textSize(measuredWidthAtFullSize = 928f)).isEqualTo(EditorGeometry.TEXT_SIZE / 2)
    }

    @Test
    fun `truncates long text at a grapheme cluster boundary`() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        val flag = "\uD83C\uDDE7\uD83C\uDDF7"

        assertThat(EditorGeometry.limitText("a".repeat(41))).isEqualTo("a".repeat(40))
        assertThat(EditorGeometry.limitText("a".repeat(38) + "\uD83D\uDE00")).isEqualTo("a".repeat(38) + "\uD83D\uDE00")
        assertThat(EditorGeometry.limitText("a".repeat(39) + "\uD83D\uDE00")).isEqualTo("a".repeat(39))
        assertThat(EditorGeometry.limitText("a".repeat(35) + family)).isEqualTo("a".repeat(35))
        assertThat(EditorGeometry.limitText("a".repeat(37) + flag)).isEqualTo("a".repeat(37))
    }
}
