/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.connectquestion

import app.cash.turbine.ReceiveTurbine
import com.google.common.truth.Truth.assertThat
import io.element.android.features.servicecards.api.LiveCardState
import io.element.android.features.servicecards.api.ServiceConnectFailure
import io.element.android.features.servicecards.api.ServiceConnectState
import io.element.android.features.servicecards.api.card.PayMode
import io.element.android.features.servicecards.api.sheet.ConnectReason
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetTarget
import io.element.android.features.servicecards.impl.sheet.A_DETAILS_URL
import io.element.android.features.servicecards.impl.sheet.A_PAY_URL
import io.element.android.features.servicecards.impl.sheet.FakeServiceCardSheetNavigator
import io.element.android.features.servicecards.impl.sheet.FakeServiceCardSheetNavigator.Step
import io.element.android.features.servicecards.impl.sheet.aServiceCardSheetTarget
import io.element.android.features.servicecards.test.FakeServiceCardService
import io.element.android.features.servicecards.test.FakeServiceConnector
import io.element.android.features.servicecards.test.aLiveCard
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import io.element.android.tests.testutils.test
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ConnectQuestionPresenterTest {
    private val target = aServiceCardSheetTarget()
    private val navigator = FakeServiceCardSheetNavigator()
    private var page: String? = A_PAGE
    private val connector = FakeServiceConnector(
        startResult = { sessionId, source ->
            assertThat(sessionId).isEqualTo(A_SESSION_ID)
            assertThat(source).isEqualTo(target.source)
            page
        },
    )
    private val refreshedRefs = mutableListOf<String>()
    private val service = FakeServiceCardService(refreshResult = { _, ref -> refreshedRefs += ref })

    @Test
    fun `the connect prompt displays the service address and closes when dismissed`() = runTest {
        createPresenter().test {
            val state = awaitItem()
            assertThat(state.address).isEqualTo("craft.example.org")
            assertThat(state.reason).isEqualTo(ConnectReason.Pay)
            assertThat(state.isConnecting).isFalse()
            assertThat(state.hasFailed).isFalse()
            state.eventSink(ConnectQuestionEvent.Dismiss)
            assertThat(navigator.steps).containsExactly(Step.Close)
        }
    }

    @Test
    fun `the service name is omitted when the sender display name is not allowed`() = runTest {
        mapOf(
            "Craft" to "Craft",
            "  Craft  " to "Craft",
            null to null,
            "" to null,
            "   " to null,
            "@craft:example.org" to null,
            "https://craft.example.org" to null,
            "Craft 123456789012" to null,
            "Cra\u200Bft" to null,
            "B".repeat(41) to null,
        ).forEach { (name, expected) ->
            createPresenter(target = target.copy(senderDisplayName = name)).test {
                assertThat(awaitItem().serviceName).isEqualTo(expected)
            }
        }
    }

    @Test
    fun `payment is offered only when the card has a pay URL`() = runTest {
        createPresenter().test { assertThat(awaitItem().canPay).isTrue() }
        createPresenter(target = target.copy(payUrl = null)).test { assertThat(awaitItem().canPay).isFalse() }
    }

    @Test
    fun `the result of an earlier attempt is not displayed`() = runTest {
        connector.state.value = ServiceConnectState.Failed(target.source, ServiceConnectFailure.Unavailable)
        createPresenter().test {
            assertThat(awaitItem().hasFailed).isFalse()
            expectNoEvents()
        }
    }

    @Test
    fun `signing in opens the service page and displays progress`() = runTest {
        createPresenter().test {
            awaitItem().eventSink(ConnectQuestionEvent.SignIn)
            connector.state.value = ServiceConnectState.Connecting(target.source)
            assertThat(awaitConnecting().isConnecting).isTrue()
            assertThat(navigator.steps).containsExactly(Step.OpenConnectPage(A_PAGE))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `signing in fails when the attempt cannot be started`() = runTest {
        page = null
        createPresenter().test {
            awaitItem().eventSink(ConnectQuestionEvent.SignIn)
            assertThat(awaitItem().hasFailed).isTrue()
            assertThat(navigator.steps).isEmpty()
        }
    }

    @Test
    fun `a failed sign-in displays an error but a declined one does not`() = runTest {
        createPresenter().test {
            awaitItem().eventSink(ConnectQuestionEvent.SignIn)
            connector.state.value = ServiceConnectState.Connecting(target.source)
            assertThat(awaitConnecting().isConnecting).isTrue()
            connector.state.value = ServiceConnectState.Failed(target.source, ServiceConnectFailure.Declined)
            val declined = consumeItemsUntilPredicate { !it.isConnecting }.last()
            assertThat(declined.isConnecting).isFalse()
            assertThat(declined.hasFailed).isFalse()

            connector.state.value = ServiceConnectState.Failed(target.source, ServiceConnectFailure.Unavailable)
            assertThat(awaitItem().hasFailed).isTrue()
        }
    }

    @Test
    fun `connecting to see current values closes the sheet`() = runTest {
        connect(ConnectReason.SeeCurrentValues)
        assertThat(navigator.steps).containsExactly(Step.OpenConnectPage(A_PAGE), Step.Close).inOrder()
    }

    @Test
    fun `connecting to pay continues according to the pay mode`() = runTest {
        val expectedSteps = mapOf(
            PayMode.Sheet to Step.ShowPayment(target),
            PayMode.Portal to Step.LeaveTo(A_PAY_URL),
            PayMode.None to Step.Close,
        )
        for ((payMode, step) in expectedSteps) {
            service.liveCards.value = LiveCardState.Connected(aLiveCard(payMode = payMode), isReading = false, hasFailed = false)
            connect(ConnectReason.Pay)
            assertThat(navigator.steps.last()).isEqualTo(step)
        }
        assertThat(refreshedRefs).containsExactly(target.ref, target.ref, target.ref)
    }

    @Test
    fun `connecting to pay opens the payment sheet when the card cannot be read`() = runTest {
        service.liveCards.value = LiveCardState.Connected(card = null, isReading = false, hasFailed = true)
        connect(ConnectReason.Pay)
        assertThat(navigator.steps.last()).isEqualTo(Step.ShowPayment(target))
    }

    @Test
    fun `the portal URL depends on the connect reason`() = runTest {
        for ((reason, url) in mapOf(ConnectReason.Pay to A_PAY_URL, ConnectReason.SeeCurrentValues to A_DETAILS_URL)) {
            createPresenter(reason).test {
                val state = awaitItem()
                assertThat(state.canOpenPortal).isTrue()
                state.eventSink(ConnectQuestionEvent.OpenPortal)
                assertThat(navigator.steps.last()).isEqualTo(Step.LeaveTo(url))
            }
        }
        createPresenter(target = aServiceCardSheetTarget(payUrl = null, detailsUrl = null)).test {
            assertThat(awaitItem().canOpenPortal).isFalse()
        }
    }

    private suspend fun ReceiveTurbine<ConnectQuestionState>.awaitConnecting() = consumeItemsUntilPredicate { it.isConnecting }.last()

    private suspend fun connect(reason: ConnectReason) {
        connector.reset()
        createPresenter(reason).test {
            awaitItem().eventSink(ConnectQuestionEvent.SignIn)
            connector.state.value = ServiceConnectState.Connected(target.source)
            // The prompt displays progress until the sheet is closed or replaced.
            assertThat(awaitConnecting().isConnecting).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun createPresenter(
        reason: ConnectReason = ConnectReason.Pay,
        target: ServiceCardSheetTarget = this.target,
    ) = ConnectQuestionPresenter(
        target = target,
        reason = reason,
        navigator = navigator,
        matrixClient = FakeMatrixClient(sessionId = A_SESSION_ID),
        connector = connector,
        service = service,
    )

    private companion object {
        const val A_PAGE = "https://craft.example.org/connect"
    }
}
