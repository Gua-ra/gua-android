/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.sheet

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.impl.connectquestion.ConnectQuestionStatePreviewParam
import io.element.android.features.servicecards.impl.payment.PaymentStatePreviewParam
import io.element.android.features.servicecards.impl.payment.aPaymentStateWithQuestion
import io.element.android.features.servicecards.impl.payment.inPortuguese
import io.element.android.tests.testutils.AppLanguageCheck
import io.element.android.tests.testutils.DrawnLanguageReport
import io.element.android.tests.testutils.drawnTexts
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
class SheetLanguageOnAnEnglishPhoneTest : RobolectricTest() {
    /** For a card approved in Portuguese, every text and label of its sheets is Portuguese while the phone and the app are in English. */
    @Test
    @Config(qualifiers = "+en")
    fun `the sign-in question and every payment step are drawn in the language of the card`() = runAndroidComposeUiTest<ComponentActivity> {
        val questions = ConnectQuestionStatePreviewParam().values.mapIndexed { index, state ->
            "sign-in question ${index + 1}" to SheetContent.ConnectQuestion(state.copy(serviceName = state.serviceName?.let { "Ateliê" }))
        }
        val payments = (PaymentStatePreviewParam().values + aPaymentStateWithQuestion()).mapIndexed { index, state ->
            "payment ${index + 1}, ${state.step}" to SheetContent.Payment(state.inPortuguese())
        }
        var content: SheetContent by mutableStateOf(SheetContent.None)
        setSafeContent(clearAndroidUiDispatcher = true) {
            ServiceCardSheetView(
                state = InternalServiceCardSheetState(content = content, action = null, eventSink = {}, locale = ServiceLocale.BrazilianPortuguese),
                onOpenUrl = {},
                onOpenConnectPage = { _, _ -> },
                onSendReceipt = {},
            )
        }
        val report = DrawnLanguageReport(AppLanguageCheck.brazilianPortuguese)
        for ((case, caseContent) in questions + payments) {
            content = caseContent
            waitForIdle()
            report.add(case, drawnTexts())
        }
        report.assertNoEnglish()
    }
}
