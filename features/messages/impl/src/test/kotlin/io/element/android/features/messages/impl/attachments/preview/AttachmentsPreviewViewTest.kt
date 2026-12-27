/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.ui.ProvideServiceLocale
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
class AttachmentsPreviewViewTest : RobolectricTest() {
    /** The dialogs open in windows of their own, which take the app language unless their texts are resolved before. */
    @Test
    @Config(qualifiers = "+en")
    fun `a receipt is previewed in the language of its card, dialogs included`() = runAndroidComposeUiTest<ComponentActivity> {
        setPreview(ServiceLocale.BrazilianPortuguese)
        onNodeWithText("Adicionar mídia").assertExists()
        onNodeWithText("Enviando…").assertExists()
        onNodeWithText("Cancelar").assertExists()
        onNodeWithText("Cancel").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+en")
    fun `other attachments are previewed in the app language`() = runAndroidComposeUiTest<ComponentActivity> {
        setPreview(serviceLocale = null)
        onNodeWithText("Add media").assertExists()
        onNodeWithText("Sending…").assertExists()
        onNodeWithText("Cancel").assertExists()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setPreview(serviceLocale: ServiceLocale?) {
        setSafeContent(clearAndroidUiDispatcher = true) {
            ProvideServiceLocale(serviceLocale) {
                AttachmentsPreviewView(
                    state = anAttachmentsPreviewState(sendActionState = SendActionState.Sending.Uploading(emptyList())),
                    localMediaRenderer = SampleMediaRenderer(),
                )
            }
        }
    }
}
