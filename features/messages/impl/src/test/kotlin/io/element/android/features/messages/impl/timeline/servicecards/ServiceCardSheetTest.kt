/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.servicecards

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.features.messages.impl.MessagesState
import io.element.android.features.messages.impl.aMessagesState
import io.element.android.features.messages.impl.aUserEventPermissions
import io.element.android.features.messages.impl.messagecomposer.MessageComposerEvent
import io.element.android.features.messages.impl.messagecomposer.aMessageComposerState
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetRenderer
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetState
import io.element.android.libraries.matrix.api.room.tombstone.SuccessorRoom
import io.element.android.libraries.matrix.test.A_ROOM_ID_2
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class ServiceCardSheetTest : RobolectricTest() {
    @Test
    fun `a receipt starts with the attachments of the composer, in the language of its card`() {
        val composerEvents = EventsRecorder<MessageComposerEvent>()
        val sendReceipt = checkNotNull(sendReceiptOf(aMessagesState(composerState = aMessageComposerState(eventSink = composerEvents))))
        sendReceipt(ServiceLocale.BrazilianPortuguese)
        sendReceipt(null)
        composerEvents.assertList(
            listOf(MessageComposerEvent.AddReceipt(ServiceLocale.BrazilianPortuguese), MessageComposerEvent.AddReceipt(null))
        )
    }

    @Test
    fun `where there is no composer there is no receipt to send`() {
        assertThat(sendReceiptOf(aMessagesState(userEventPermissions = aUserEventPermissions(canSendMessage = false)))).isNull()
        assertThat(sendReceiptOf(aMessagesState(successorRoom = SuccessorRoom(roomId = A_ROOM_ID_2, reason = null)))).isNull()
    }

    private fun sendReceiptOf(state: MessagesState): ((ServiceLocale?) -> Unit)? {
        val renderer = object : ServiceCardSheetRenderer {
            var onSendReceipt: ((ServiceLocale?) -> Unit)? = null

            @Composable
            override fun Render(state: ServiceCardSheetState, onOpenUrl: (String) -> Unit, onSendReceipt: ((ServiceLocale?) -> Unit)?, modifier: Modifier) {
                this.onSendReceipt = onSendReceipt
            }
        }
        runAndroidComposeUiTest<ComponentActivity> {
            setSafeContent(clearAndroidUiDispatcher = true) { ServiceCardSheet(renderer = renderer, state = state, onOpenUrl = {}) }
        }
        return renderer.onSendReceipt
    }
}
