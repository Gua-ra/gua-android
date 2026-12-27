/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.expressions.impl.editor

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.element.android.features.expressions.impl.panel.StickerEditorState
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.annotation.GraphicsMode

@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorCanvasTest : RobolectricTest() {
    @Test
    fun `the preview has the picture where the saved sticker has it, at every zoom and position`() = runAndroidComposeUiTest<ComponentActivity> {
        checkPreview(LayoutDirection.Ltr, someEditorFrames)
    }

    @Test
    fun `a right-to-left layout moves the picture to the same side as the saved sticker`() = runAndroidComposeUiTest<ComponentActivity> {
        checkPreview(LayoutDirection.Rtl, someEditorFrames.filter { it.scale <= 1f })
    }

    private fun AndroidComposeUiTest<ComponentActivity>.checkPreview(layoutDirection: LayoutDirection, frames: List<EditorFrame>) {
        val picture = aQuarteredPicture(width = 120, height = 80)
        var frame by mutableStateOf(EditorFrame.Initial)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                Box(modifier = Modifier.size(100.dp).testTag(CANVAS_TAG)) {
                    EditorCanvas(
                        editor = StickerEditorState(picture = picture, cutOut = null, isCutOutOn = false, text = "", isSaving = false, showsNote = false),
                        frame = frame,
                        onFrameChange = {},
                    )
                }
            }
        }
        frames.forEach {
            frame = it
            val preview = onNodeWithTag(CANVAS_TAG).captureToImage().asAndroidBitmap()

            assertDrawnAt("$it", preview, picture, EditorGeometry.destination(picture.width, picture.height, preview.width.toFloat(), it))
        }
    }

    private companion object {
        const val CANVAS_TAG = "canvas"
    }
}
