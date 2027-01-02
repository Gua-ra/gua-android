/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.libraries.textcomposer

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.textcomposer.model.MessageComposerMode
import io.element.android.libraries.textcomposer.model.TextEditorState
import io.element.android.libraries.textcomposer.model.VoiceMessageState
import io.element.android.libraries.textcomposer.model.aTextEditorStateMarkdown
import io.element.android.libraries.textcomposer.model.aTextEditorStateRich
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.wysiwyg.display.TextDisplay
import org.junit.Test

class TextComposerTrailingButtonTest : RobolectricTest() {
    @Test
    fun `the trailing button stays reachable by TalkBack while text formatting is open`() = runAndroidComposeUiTest<ComponentActivity> {
        setTextComposer(aTextEditorStateRich(initialFocus = true))
        assertThat(onTrailingButton().isHiddenFromAccessibility()).isFalse()
    }

    @Test
    fun `the rich editor wrapper stays hidden from TalkBack, as upstream has it`() = runAndroidComposeUiTest<ComponentActivity> {
        setTextComposer(aTextEditorStateRich(initialFocus = true))
        assertThat(onNodeWithTag(TestTags.textEditor.value, useUnmergedTree = true).fetchSemanticsNode().isHiddenFromAccessibility()).isTrue()
    }

    @Test
    fun `the trailing button is reachable by TalkBack in the plain composer`() = runAndroidComposeUiTest<ComponentActivity> {
        setTextComposer(aTextEditorStateMarkdown(initialFocus = true))
        assertThat(onTrailingButton().isHiddenFromAccessibility()).isFalse()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.onTrailingButton(): SemanticsNode =
        onNodeWithContentDescription(TRAILING_BUTTON, useUnmergedTree = true).fetchSemanticsNode()

    // TalkBack skips a node when it or any node above it is hidden.
    private fun SemanticsNode.isHiddenFromAccessibility(): Boolean =
        generateSequence(this) { it.parent }.any { SemanticsProperties.HideFromAccessibility in it.config }

    private fun AndroidComposeUiTest<ComponentActivity>.setTextComposer(state: TextEditorState) {
        setContent {
            // The rich editor loads its native library outside inspection mode, which Robolectric cannot do.
            CompositionLocalProvider(LocalInspectionMode provides true) {
                TextComposer(
                    state = state,
                    voiceMessageState = VoiceMessageState.Idle,
                    composerMode = MessageComposerMode.Normal,
                    onRequestFocus = {},
                    onSendMessage = {},
                    onResetComposerMode = {},
                    onAddAttachment = {},
                    onDismissTextFormatting = {},
                    onVoiceRecorderEvent = {},
                    onVoicePlayerEvent = {},
                    onSendVoiceMessage = {},
                    onDeleteVoiceMessage = {},
                    onError = {},
                    onTyping = {},
                    onReceiveSuggestion = {},
                    onSelectRichContent = null,
                    resolveMentionDisplay = { _, _ -> TextDisplay.Plain },
                    resolveAtRoomMentionDisplay = { TextDisplay.Plain },
                    expressionButton = {
                        Box(Modifier.size(40.dp).semantics { contentDescription = TRAILING_BUTTON })
                    },
                )
            }
        }
    }

    private companion object {
        const val TRAILING_BUTTON = "Emoji and stickers"
    }
}
