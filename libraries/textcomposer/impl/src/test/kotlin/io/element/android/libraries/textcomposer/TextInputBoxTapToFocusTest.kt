/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.libraries.textcomposer

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.textcomposer.model.MessageComposerMode
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

class TextInputBoxTapToFocusTest : RobolectricTest() {
    private var focusRequests = 0
    private var buttonClicks = 0

    @Test
    fun `a tap in the empty space below the text of a tall box focuses the editor`() = runAndroidComposeUiTest<ComponentActivity> {
        setTallTextInputBox()
        onNodeWithTag(BOX).performTouchInput { click(bottomCenter - Offset(0f, 40.dp.toPx())) }
        waitForIdle()
        assertThat(focusRequests).isEqualTo(1)
    }

    @Test
    fun `a tap on the trailing button presses the button only`() = runAndroidComposeUiTest<ComponentActivity> {
        setTallTextInputBox()
        onNodeWithContentDescription(TRAILING_BUTTON).performClick()
        waitForIdle()
        assertThat(buttonClicks).isEqualTo(1)
        assertThat(focusRequests).isEqualTo(0)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setTallTextInputBox() {
        setContent {
            Box(Modifier.size(width = 360.dp, height = 400.dp).testTag(BOX)) {
                TextInputBox(
                    composerMode = MessageComposerMode.Normal,
                    onResetComposerMode = {},
                    isTextEmpty = false,
                    onTapToFocus = { focusRequests++ },
                    trailingContent = {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clickable { buttonClicks++ }
                                .semantics { contentDescription = TRAILING_BUTTON }
                        )
                    },
                ) {
                    Text("One line of text")
                }
            }
        }
    }

    private companion object {
        const val BOX = "tall_text_input_box"
        const val TRAILING_BUTTON = "Emoji and stickers"
    }
}
