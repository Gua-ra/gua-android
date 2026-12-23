/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class LiveWallpaperVisibleAreaTest : RobolectricTest() {
    @Test
    fun `a chat screen's area runs from its top bar to its composer and follows the keyboard, while the canvas stays put`() =
        runAndroidComposeUiTest<ComponentActivity> {
            val area = LiveWallpaperVisibleArea()
            var composerHeight by mutableStateOf(56.dp)
            var keyboardHeight by mutableStateOf(0.dp)
            var canvas = Rect.Zero
            setContent {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().padding(top = TOP_BAR).onGloballyPositioned { canvas = it.boundsInRoot() })
                    Column(Modifier.fillMaxSize().padding(bottom = keyboardHeight)) {
                        Spacer(Modifier.height(TOP_BAR))
                        Box(Modifier.weight(1f).fillMaxWidth().liveWallpaperChatArea(area))
                        Box(Modifier.height(composerHeight).fillMaxWidth())
                    }
                }
            }
            val closedCanvas = runOnIdle { canvas }
            assertChat(area, closedCanvas, top = 0.dp, aboveCanvasBottom = 56.dp)

            composerHeight = 120.dp
            assertChat(area, closedCanvas, top = 0.dp, aboveCanvasBottom = 120.dp)

            keyboardHeight = 260.dp
            assertChat(area, closedCanvas, top = 0.dp, aboveCanvasBottom = 380.dp)
            runOnIdle { assertThat(canvas).isEqualTo(closedCanvas) }
        }

    private fun AndroidComposeUiTest<ComponentActivity>.assertChat(area: LiveWallpaperVisibleArea, canvas: Rect, top: Dp, aboveCanvasBottom: Dp) {
        runOnIdle {
            assertThat(area.top!! - canvas.top).isWithin(0.5f).of(with(density) { top.toPx() })
            assertThat(area.bottom!! - canvas.top).isWithin(0.5f).of(canvas.height - with(density) { aboveCanvasBottom.toPx() })
        }
    }
}

private val TOP_BAR = 64.dp
