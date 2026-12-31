/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.messagecomposer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
class AttachmentsBottomSheetTest : RobolectricTest() {
    @Test
    @Config(qualifiers = "+en")
    fun `shows only photo and file sources for a receipt, in the service locale`() = runAndroidComposeUiTest<ComponentActivity> {
        val events = EventsRecorder<MessageComposerEvent>()
        setSheet(
            aMessageComposerState(
                showAttachmentSourcePicker = true,
                receipt = ComposerReceipt(ServiceLocale.BrazilianPortuguese),
                eventSink = events,
            )
        )
        onNodeWithText("Tirar foto").assertExists()
        onNodeWithText("Biblioteca de fotos e vídeos").assertExists()
        onNodeWithText("Gravar vídeo").assertDoesNotExist()
        onNodeWithText("Enquete").assertDoesNotExist()
        onNodeWithText("Record video").assertDoesNotExist()
        onNodeWithText("Anexo").performClick()
        events.assertSingle(MessageComposerEvent.PickAttachmentSource.FromFiles)
    }

    @Test
    @Config(qualifiers = "+en")
    fun `shows all attachment sources in the app language without a receipt`() = runAndroidComposeUiTest<ComponentActivity> {
        setSheet(aMessageComposerState(showAttachmentSourcePicker = true, eventSink = EventsRecorder(expectEvents = false)))
        onNodeWithText("Take photo").assertExists()
        onNodeWithText("Record video").assertExists()
        onNodeWithText("Poll").assertExists()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setSheet(state: MessageComposerState) {
        setSafeContent(clearAndroidUiDispatcher = true) {
            AttachmentsBottomSheet(
                state = state,
                onSendLocationClick = {},
                onCreatePollClick = {},
                enableTextFormatting = true,
            )
        }
    }
}
