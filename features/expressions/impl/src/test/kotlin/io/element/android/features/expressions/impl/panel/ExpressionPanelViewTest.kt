/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.expressions.impl.panel

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.common.truth.Truth.assertThat
import io.element.android.emojibasebindings.Emoji
import io.element.android.features.expressions.api.panel.ExpressionPanelEvent
import io.element.android.features.expressions.impl.R
import io.element.android.libraries.emoji.api.picker.EmojiPickerRenderer
import io.element.android.libraries.emoji.api.picker.EmojiPickerState
import io.element.android.libraries.matrixmedia.test.RecordingImageLoader
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.collections.immutable.ImmutableSet
import org.junit.Test
import org.robolectric.RuntimeEnvironment

class ExpressionPanelViewTest : RobolectricTest() {
    @Test
    fun `the keyboard of the emoji search does not close the panel`() = runAndroidComposeUiTest<ComponentActivity> {
        val events = mutableListOf<ExpressionPanelEvent>()
        searchEmojis(heightAboveKeyboard = 400.dp, events)

        onNode(hasSetTextAction()).assertIsFocused()
        assertThat(events).isEmpty()
        tabs().assertExists()
    }

    @Test
    fun `the tabs make room for the emoji search where the keyboard leaves too little, as in landscape`() = runAndroidComposeUiTest<ComponentActivity> {
        searchEmojis(heightAboveKeyboard = 80.dp)

        onNode(hasSetTextAction()).assertIsFocused().assertHeightIsAtLeast(SEARCH_FIELD_HEIGHT)
        tabs().assertDoesNotExist()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.tabs() = onNodeWithText(activity!!.getString(R.string.gua_expressions_tab_emoji))

    private fun AndroidComposeUiTest<ComponentActivity>.searchEmojis(heightAboveKeyboard: Dp, events: MutableList<ExpressionPanelEvent> = mutableListOf()) {
        var height by mutableStateOf(400.dp)
        setContent {
            ExpressionPanelView(
                state = aDefaultExpressionPanelState(tab = ExpressionTab.Emoji).copy(emojiPickerState = ReadyEmojiPicker, eventSink = events::add),
                heights = PanelHeights(opening = height, expanded = height),
                emojiPickerRenderer = SearchOnlyEmojiPickerRenderer,
                gifImageLoader = RecordingImageLoader(RuntimeEnvironment.getApplication()).imageLoader,
            )
        }

        onNode(hasSetTextAction()).performClick()
        height = heightAboveKeyboard
        runOnIdle {
            ViewCompat.dispatchApplyWindowInsets(
                activity!!.window.decorView,
                WindowInsetsCompat.Builder()
                    .setVisible(WindowInsetsCompat.Type.ime(), true)
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 260))
                    .build()
            )
        }
        waitForIdle()
    }
}

private val SEARCH_FIELD_HEIGHT = 56.dp

private object ReadyEmojiPicker : EmojiPickerState {
    override val isReady = true
}

private object SearchOnlyEmojiPickerRenderer : EmojiPickerRenderer {
    @Composable
    override fun Render(
        state: EmojiPickerState,
        onSelectEmoji: (Emoji) -> Unit,
        selectedEmojis: ImmutableSet<String>,
        modifier: Modifier,
        contentDescription: @Composable (Emoji, Boolean) -> String,
    ) = BasicTextField(rememberTextFieldState(), modifier.heightIn(min = SEARCH_FIELD_HEIGHT))
}
