/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.expressions.impl.editor

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.features.expressions.impl.R
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.annotation.Config

class StickerEditorViewTest : RobolectricTest() {
    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `the reason why a sticker could not be saved shows together with the buttons to try again`() = runAndroidComposeUiTest<ComponentActivity> {
        val picture = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        setContent {
            StickerEditorView(
                editor = aStickerEditorState(picture = picture, cutOut = picture, showsNote = true, errorResId = R.string.gua_sticker_limit_reached),
                eventSink = {},
            )
        }

        onNodeWithText(activity!!.getString(R.string.gua_sticker_limit_reached)).assertIsDisplayed()
        onNodeWithText(activity!!.getString(CommonStrings.action_save)).assertIsDisplayed()
    }
}
