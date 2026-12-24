/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.sheet

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetEvent
import io.element.android.features.servicecards.impl.R
import io.element.android.features.servicecards.impl.connectquestion.ConnectQuestionEvent
import io.element.android.features.servicecards.impl.connectquestion.aConnectQuestionState
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.EnsureCalledOnceWithTwoParams
import io.element.android.tests.testutils.EnsureNeverCalledWithParam
import io.element.android.tests.testutils.EnsureNeverCalledWithTwoParams
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.ensureCalledOnceWithParam
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
class ServiceCardSheetViewTest : RobolectricTest() {
    private val events = EventsRecorder<ServiceCardSheetEvent>()

    @Test
    fun `each action runs once and is then done`() {
        ensureCalledOnceWithParam("https://craft.example.org/pay") { callback ->
            runAndroidComposeUiTest<ComponentActivity> {
                setSheet(action = SheetAction.OpenUrl("https://craft.example.org/pay"), onOpenUrl = callback)
                waitForIdle()
            }
        }
        EnsureCalledOnceWithTwoParams<String, String?>("https://craft.example.org/connect", "pt-BR").let { callback ->
            runAndroidComposeUiTest<ComponentActivity> {
                setSheet(action = SheetAction.OpenConnectPage("https://craft.example.org/connect", "pt-BR"), onOpenConnectPage = callback)
                waitForIdle()
            }
            callback.assertSuccess()
        }
        ensureCalledOnceWithParam<ServiceLocale?>(ServiceLocale.BrazilianPortuguese) { callback ->
            runAndroidComposeUiTest<ComponentActivity> {
                setSheet(action = SheetAction.SendReceipt, locale = ServiceLocale.BrazilianPortuguese, onSendReceipt = callback)
                waitForIdle()
            }
        }
        events.assertList(List(3) { InternalServiceCardSheetEvent.ActionDone })
    }

    @Test
    fun `the question is drawn in the sheet`() = runAndroidComposeUiTest<ComponentActivity> {
        val questionEvents = EventsRecorder<ConnectQuestionEvent>()
        setSheet(content = SheetContent.ConnectQuestion(aConnectQuestionState(eventSink = questionEvents)))
        clickOn(R.string.gua_service_connect_sign_in)
        clickOn(R.string.gua_service_connect_open_portal)
        clickOn(CommonStrings.action_not_now)
        questionEvents.assertList(listOf(ConnectQuestionEvent.SignIn, ConnectQuestionEvent.OpenPortal, ConnectQuestionEvent.Dismiss))
    }

    /** The sheet is a window of its own, which would start again from the app's language. */
    @Test
    @Config(qualifiers = "+en")
    fun `the sheet speaks the language of the card's approval`() = runAndroidComposeUiTest<ComponentActivity> {
        setSheet(
            content = SheetContent.ConnectQuestion(aConnectQuestionState(serviceName = "Craft", canPay = true)),
            locale = ServiceLocale.BrazilianPortuguese,
        )
        onNodeWithText("Conectar ao Craft").assertExists()
        onNodeWithText("Entre para consultar seu saldo atualizado e pagar diretamente pelo Gua.").assertExists()
        onNodeWithText("Entrar").assertExists()
        onNodeWithText("Abrir portal").assertExists()
        onNodeWithText("Agora não").assertExists()
    }

    @Test
    @Config(qualifiers = "+pt-rBR")
    fun `without a language the sheet follows the app`() = runAndroidComposeUiTest<ComponentActivity> {
        setSheet(content = SheetContent.ConnectQuestion(aConnectQuestionState()))
        onNodeWithText("Entrar").assertExists()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setSheet(
        content: SheetContent = SheetContent.None,
        action: SheetAction? = null,
        locale: ServiceLocale? = null,
        onOpenUrl: (String) -> Unit = EnsureNeverCalledWithParam(),
        onOpenConnectPage: (String, String?) -> Unit = EnsureNeverCalledWithTwoParams(),
        onSendReceipt: (ServiceLocale?) -> Unit = EnsureNeverCalledWithParam(),
    ) {
        setSafeContent(clearAndroidUiDispatcher = true) {
            ServiceCardSheetView(
                state = InternalServiceCardSheetState(content = content, action = action, eventSink = events, locale = locale),
                onOpenUrl = onOpenUrl,
                onOpenConnectPage = onOpenConnectPage,
                onSendReceipt = onSendReceipt,
            )
        }
    }
}
