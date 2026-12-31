/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.messages.impl.messagecomposer

import android.content.ClipData
import android.content.ClipDescription
import android.net.Uri
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.core.view.ContentInfoCompat
import androidx.core.view.ViewCompat
import com.google.common.truth.Truth.assertThat
import io.element.android.features.messages.api.timeline.voicemessages.composer.aVoiceMessageComposerState
import io.element.android.features.messages.api.timeline.voicemessages.composer.aVoiceMessagePreviewState
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.textcomposer.model.RichContent
import io.element.android.libraries.textcomposer.model.VoiceMessageState
import io.element.android.libraries.textcomposer.model.aTextEditorStateMarkdown
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test

class MessageComposerViewTest : RobolectricTest() {
    private val received = mutableListOf<RichContent>()
    private val sentUris = mutableListOf<Uri>()
    private var onReceiveContent by mutableStateOf<((RichContent) -> Unit)?>(null)
    private var voiceMessageState by mutableStateOf<VoiceMessageState>(VoiceMessageState.Idle)

    @Test
    fun `passes inserted content to a callback set after the text field is created`() = runAndroidComposeUiTest<ComponentActivity> {
        setComposer()
        onReceiveContent = { received += it }
        waitForIdle()

        insertContent(CONTENT)

        assertThat(received).containsExactly(RichContent(CONTENT, "image/png", isFromInputMethod = true))
        assertThat(sentUris).isEmpty()
    }

    @Test
    fun `passes inserted content to the latest callback`() = runAndroidComposeUiTest<ComponentActivity> {
        onReceiveContent = { error("This callback was replaced") }
        setComposer()
        onReceiveContent = { received += it }
        waitForIdle()

        insertContent(CONTENT)

        assertThat(received.map { it.uri }).containsExactly(CONTENT)
    }

    @Test
    fun `emits SendUri for inserted content after the callback is removed`() = runAndroidComposeUiTest<ComponentActivity> {
        onReceiveContent = { error("This callback was removed") }
        setComposer()
        onReceiveContent = null
        waitForIdle()

        insertContent(CONTENT)

        assertThat(sentUris).containsExactly(CONTENT)
    }

    @Test
    fun `passes inserted content to the callback after a voice message is deleted`() = runAndroidComposeUiTest<ComponentActivity> {
        setComposer()
        onReceiveContent = { received += it }
        waitForIdle()
        voiceMessageState = aVoiceMessagePreviewState()
        waitForIdle()
        voiceMessageState = VoiceMessageState.Idle
        waitForIdle()

        insertContent(CONTENT)

        assertThat(received.map { it.uri }).containsExactly(CONTENT)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setComposer() {
        val state = aMessageComposerState(
            textEditorState = aTextEditorStateMarkdown(),
            eventSink = { event -> if (event is MessageComposerEvent.SendUri) sentUris += event.uri },
        )
        setSafeContent {
            MessageComposerView(
                state = state,
                voiceMessageState = aVoiceMessageComposerState(voiceMessageState = voiceMessageState),
                onReceiveContent = onReceiveContent,
            )
        }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.insertContent(uri: Uri) {
        val clip = ClipData(ClipDescription("", arrayOf("image/png")), ClipData.Item(uri))
        runOnUiThread {
            val textField = activity!!.window.decorView.findViewWithTag<View>(TestTags.plainTextEditor.value)
            ViewCompat.performReceiveContent(textField, ContentInfoCompat.Builder(clip, ContentInfoCompat.SOURCE_INPUT_METHOD).build())
        }
    }
}

private val CONTENT = Uri.parse("content://keyboard/picture")
