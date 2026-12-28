/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.sheet

import app.cash.turbine.ReceiveTurbine
import com.google.common.truth.Truth.assertThat
import io.element.android.features.servicecards.api.LiveCardState
import io.element.android.features.servicecards.api.ServiceAnswer
import io.element.android.features.servicecards.api.ServiceConnectState
import io.element.android.features.servicecards.api.card.PayMode
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.sheet.ConnectReason
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetEvent
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetState
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetTarget
import io.element.android.features.servicecards.impl.connectquestion.ConnectQuestionEvent
import io.element.android.features.servicecards.impl.connectquestion.ConnectQuestionPresenter
import io.element.android.features.servicecards.impl.payment.FakePaymentCodeClipboard
import io.element.android.features.servicecards.impl.payment.PaymentEvent
import io.element.android.features.servicecards.impl.payment.PaymentPresenter
import io.element.android.features.servicecards.impl.payment.PaymentStep
import io.element.android.features.servicecards.impl.payment.aPaymentOffer
import io.element.android.features.servicecards.impl.payment.aPaymentSheet
import io.element.android.features.servicecards.test.FakePaymentAppLauncher
import io.element.android.features.servicecards.test.FakeServiceCardService
import io.element.android.features.servicecards.test.FakeServiceConnector
import io.element.android.features.servicecards.test.aLiveCard
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.services.appnavstate.test.FakeAppForegroundStateService
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import io.element.android.tests.testutils.consumeItemsUntilTimeout
import io.element.android.tests.testutils.test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ServiceCardSheetPresenterTest {
    private val target = aServiceCardSheetTarget()
    private val connector = FakeServiceConnector(startResult = { _, _ -> "https://craft.example.org/connect" })
    private val service = FakeServiceCardService(
        paymentOfferResult = { _, _ -> ServiceAnswer.Success(aPaymentOffer()) },
        paymentSheetResult = { ServiceAnswer.Success(aPaymentSheet()) },
    )

    /** What each payment was given, in order. */
    private val navigators = mutableListOf<ServiceCardSheetNavigator>()

    @Test
    fun `the sheet stays closed until a card asks for it, and closes again`() = runTest {
        createPresenter().test {
            val closed = awaitItem()
            assertThat(closed.content).isEqualTo(SheetContent.None)
            closed.eventSink(ServiceCardSheetEvent.AskToConnect(target, ConnectReason.Pay))
            val question = awaitItem()
            assertThat((question.content as SheetContent.ConnectQuestion).state.reason).isEqualTo(ConnectReason.Pay)

            question.eventSink(InternalServiceCardSheetEvent.Dismiss)
            assertThat(awaitItem().content).isEqualTo(SheetContent.None)
        }
    }

    @Test
    fun `signing in opens the page once and keeps the question open`() = runTest {
        createPresenter().test {
            awaitItem().eventSink(ServiceCardSheetEvent.AskToConnect(target, ConnectReason.Pay))
            (awaitItem().content as SheetContent.ConnectQuestion).state.eventSink(ConnectQuestionEvent.SignIn)
            val signingIn = awaitAction()
            assertThat(signingIn.action).isEqualTo(SheetAction.OpenConnectPage("https://craft.example.org/connect"))
            assertThat(signingIn.content).isInstanceOf(SheetContent.ConnectQuestion::class.java)

            signingIn.eventSink(InternalServiceCardSheetEvent.ActionDone)
            assertThat(awaitItem().action).isNull()
        }
    }

    @Test
    fun `leaving the question ends the sign in, and a screen that is drawn again does not`() = runTest {
        val waiting = ServiceConnectState.Waiting(target.source)
        createPresenter().test {
            awaitItem().eventSink(ServiceCardSheetEvent.AskToConnect(target, ConnectReason.Pay))
            awaitItem()
            connector.state.value = waiting
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(connector.state.value).isEqualTo(waiting)

        createPresenter().test {
            awaitItem().eventSink(ServiceCardSheetEvent.AskToConnect(target, ConnectReason.Pay))
            awaitItem().eventSink(InternalServiceCardSheetEvent.Dismiss)
            consumeItemsUntilPredicate { it.content == SheetContent.None }
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Idle)
    }

    @Test
    fun `the sheet and the sign-in page take the language of the card's approval`() = runTest {
        val portuguese = target.copy(locale = ServiceLocale.BrazilianPortuguese)
        createPresenter().test {
            awaitItem().eventSink(ServiceCardSheetEvent.AskToConnect(portuguese, ConnectReason.Pay))
            val question = awaitItem()
            assertThat(question.locale).isEqualTo(ServiceLocale.BrazilianPortuguese)
            (question.content as SheetContent.ConnectQuestion).state.eventSink(ConnectQuestionEvent.SignIn)
            assertThat(awaitAction().action).isEqualTo(SheetAction.OpenConnectPage("https://craft.example.org/connect", "pt-BR"))
        }
    }

    @Test
    fun `the payment follows the sign in`() = runTest {
        service.liveCards.value = LiveCardState.Connected(aLiveCard(payMode = PayMode.Sheet), isReading = false, hasFailed = false)
        createPresenter().test {
            awaitItem().eventSink(ServiceCardSheetEvent.AskToConnect(target, ConnectReason.Pay))
            (awaitItem().content as SheetContent.ConnectQuestion).state.eventSink(ConnectQuestionEvent.SignIn)
            connector.state.value = ServiceConnectState.Connected(target.source)
            val payment = consumeItemsUntilPredicate { it.paymentStep() == PaymentStep.Choose }.last()
            assertThat(payment.paymentStep()).isEqualTo(PaymentStep.Choose)
        }
    }

    @Test
    fun `leaving for a page or for a receipt closes the sheet first`() = runTest {
        createPresenter().test {
            awaitItem().eventSink(ServiceCardSheetEvent.AskToConnect(target, ConnectReason.Pay))
            (awaitItem().content as SheetContent.ConnectQuestion).state.eventSink(ConnectQuestionEvent.OpenPortal)
            val leaving = awaitAction()
            assertThat(leaving.content).isEqualTo(SheetContent.None)
            assertThat(leaving.action).isEqualTo(SheetAction.OpenUrl(A_PAY_URL))
            leaving.eventSink(InternalServiceCardSheetEvent.ActionDone)
            assertThat(awaitItem().action).isNull()

            leaving.eventSink(ServiceCardSheetEvent.Pay(target))
            val payment = consumeItemsUntilPredicate { it.paymentStep() == PaymentStep.Choose }.last()
            (payment.content as SheetContent.Payment).state.eventSink(PaymentEvent.SendReceipt)
            val sending = awaitAction()
            assertThat(sending.content).isEqualTo(SheetContent.None)
            assertThat(sending.action).isEqualTo(SheetAction.SendReceipt)
        }
    }

    @Test
    fun `an answer that arrives as the sheet closes or goes on changes nothing`() = runTest {
        val late = listOf<ServiceCardSheetNavigator.() -> Unit>(
            { askToConnect(target, ConnectReason.Pay) },
            { showPayment(target) },
            { openConnectPage(A_PAY_URL) },
            { leaveTo(A_PAY_URL) },
            { sendReceipt() },
            { close() },
        )
        val drawing = target.copy(ref = "drawing")
        for (answer in late) {
            createPresenter().test {
                awaitItem().eventSink(ServiceCardSheetEvent.Pay(target))
                val shown = consumeItemsUntilPredicate { it.paymentStep() == PaymentStep.Choose }.last()
                val navigator = navigators.last()
                // Both before the content is drawn again.
                shown.eventSink(ServiceCardSheetEvent.Pay(drawing))
                navigator.answer()
                val drawingShown = consumeItemsUntilPredicate { it.paymentStep() == PaymentStep.Choose }.last()
                assertThat(drawingShown.action).isNull()

                drawingShown.eventSink(InternalServiceCardSheetEvent.Dismiss)
                navigators.last().answer()
                val end = consumeItemsUntilTimeout().last()
                assertThat(end.content).isEqualTo(SheetContent.None)
                assertThat(end.action).isNull()
            }
        }
    }

    private suspend fun ReceiveTurbine<ServiceCardSheetState>.awaitAction() = consumeItemsUntilPredicate { it.action != null }.last()

    private val ServiceCardSheetState.content get() = (this as InternalServiceCardSheetState).content
    private val ServiceCardSheetState.action get() = (this as InternalServiceCardSheetState).action
    private val ServiceCardSheetState.locale get() = (this as InternalServiceCardSheetState).locale

    private fun ServiceCardSheetState.paymentStep(): PaymentStep? = (content as? SheetContent.Payment)?.state?.step

    private fun TestScope.createPresenter() = ServiceCardSheetPresenter(
        connector = connector,
        connectQuestionPresenterFactory = object : ConnectQuestionPresenter.Factory {
            override fun create(target: ServiceCardSheetTarget, reason: ConnectReason, navigator: ServiceCardSheetNavigator) =
                ConnectQuestionPresenter(target, reason, navigator, FakeMatrixClient(), connector, service)
        },
        paymentPresenterFactory = object : PaymentPresenter.Factory {
            override fun create(target: ServiceCardSheetTarget, navigator: ServiceCardSheetNavigator): PaymentPresenter {
                navigators += navigator
                return createPaymentPresenter(target, navigator, backgroundScope)
            }
        },
    )

    private fun createPaymentPresenter(target: ServiceCardSheetTarget, navigator: ServiceCardSheetNavigator, scope: CoroutineScope) = PaymentPresenter(
        target = target,
        navigator = navigator,
        service = service,
        launcher = FakePaymentAppLauncher(),
        clipboard = FakePaymentCodeClipboard(),
        clock = FakeSystemClock(),
        appForegroundStateService = FakeAppForegroundStateService(),
        sessionCoroutineScope = scope,
    )
}
