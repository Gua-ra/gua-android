/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.times
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

class ChatBackgroundBlurHashTest : RobolectricTest() {
    @Test
    fun `the blurhash of a photo with an extreme aspect ratio keeps the frame size`() = runAndroidComposeUiTest<ComponentActivity> {
        val photo = aChatBackgroundPhoto()
        val shapes = listOf(1 to 8192, 8192 to 1)
        setContent {
            // Inspection mode decodes the blurhash synchronously.
            CompositionLocalProvider(LocalInspectionMode provides true) {
                Column {
                    shapes.forEach { (width, height) ->
                        ChatBackgroundBlurHash(
                            blurhash = photo.blurhash,
                            width = width,
                            height = height,
                            alignX = photo.alignX,
                            alignY = photo.alignY,
                            modifier = Modifier.size(90.dp, 160.dp).testTag("$width x $height"),
                        )
                    }
                }
            }
        }
        shapes.forEach { (width, height) ->
            onNodeWithTag("$width x $height").assertWidthIsEqualTo(90.dp).assertHeightIsEqualTo(160.dp)
        }
    }

    @Test
    fun `the blurhash is scaled to the photo's aspect ratio and covers the frame`() {
        val blurhash = Size(10f, 10f)
        val frame = Size(100f, 200f)
        assertThat(blurhash * PhotoShapeCrop(width = 400, height = 100).computeScaleFactor(blurhash, frame)).isEqualTo(Size(800f, 200f))
        assertThat(blurhash * PhotoShapeCrop(width = 100, height = 400).computeScaleFactor(blurhash, frame)).isEqualTo(Size(100f, 400f))
    }
}
