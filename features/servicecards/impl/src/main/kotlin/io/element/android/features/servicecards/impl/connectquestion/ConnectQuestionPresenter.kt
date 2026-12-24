/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.connectquestion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import io.element.android.features.servicecards.api.LiveCardState
import io.element.android.features.servicecards.api.ServiceCardService
import io.element.android.features.servicecards.api.ServiceConnectFailure
import io.element.android.features.servicecards.api.ServiceConnectState
import io.element.android.features.servicecards.api.ServiceConnector
import io.element.android.features.servicecards.api.card.CardTextRules
import io.element.android.features.servicecards.api.card.PayMode
import io.element.android.features.servicecards.api.sheet.ConnectReason
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetTarget
import io.element.android.features.servicecards.impl.sheet.ServiceCardSheetNavigator
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.matrix.api.MatrixClient
import kotlinx.coroutines.flow.first

@AssistedInject
class ConnectQuestionPresenter(
    @Assisted private val target: ServiceCardSheetTarget,
    @Assisted private val reason: ConnectReason,
    @Assisted private val navigator: ServiceCardSheetNavigator,
    private val matrixClient: MatrixClient,
    private val connector: ServiceConnector,
    private val service: ServiceCardService,
) : Presenter<ConnectQuestionState> {
    @AssistedFactory
    interface Factory {
        fun create(target: ServiceCardSheetTarget, reason: ConnectReason, navigator: ServiceCardSheetNavigator): ConnectQuestionPresenter
    }

    /** A name that is too long, hides characters or looks like an address names no service, and the title stays neutral. */
    private val serviceName = target.senderDisplayName?.trim()?.takeIf { name ->
        name.isNotEmpty() && name.codePointCount(0, name.length) <= MAX_SERVICE_NAME && CardTextRules.isAllowed(name)
    }

    private val portalUrl = when (reason) {
        ConnectReason.SeeCurrentValues -> target.detailsUrl ?: target.payUrl
        ConnectReason.Pay -> target.payUrl
    }

    @Composable
    override fun present(): ConnectQuestionState {
        // What the connector says before the person signs in from here belongs to an earlier question.
        var hasStarted by remember { mutableStateOf(false) }
        var hasNoPage by remember { mutableStateOf(false) }
        val connectorState by connector.state.collectAsState()
        val state = connectorState.takeIf { hasStarted } ?: ServiceConnectState.Idle
        val isConnected = state is ServiceConnectState.Connected

        DisposableEffect(Unit) {
            onDispose { connector.reset() }
        }
        LaunchedEffect(isConnected) {
            if (isConnected) onConnected()
        }

        fun signIn() {
            val page = connector.start(matrixClient.sessionId, target.source)
            hasStarted = page != null
            hasNoPage = page == null
            page?.let(navigator::openConnectPage)
        }

        fun handleEvent(event: ConnectQuestionEvent) {
            when (event) {
                ConnectQuestionEvent.SignIn -> signIn()
                ConnectQuestionEvent.OpenPortal -> navigator.leaveTo(portalUrl)
                ConnectQuestionEvent.Dismiss -> navigator.close()
            }
        }

        return ConnectQuestionState(
            reason = reason,
            address = target.source.service.address,
            serviceName = serviceName,
            canPay = target.payUrl != null,
            canOpenPortal = portalUrl != null,
            isConnecting = isConnected || state is ServiceConnectState.Connecting,
            // Somebody who refused on the service's page knows why nothing happened.
            hasFailed = hasNoPage || state is ServiceConnectState.Failed && state.reason != ServiceConnectFailure.Declined,
            eventSink = ::handleEvent,
        )
    }

    private suspend fun onConnected() {
        if (reason == ConnectReason.SeeCurrentValues) return navigator.close()
        service.refresh(target.source, target.ref)
        when (val card = service.liveCard(target.source, target.ref).first()) {
            is LiveCardState.Connected -> when (card.card?.payMode) {
                PayMode.Portal -> navigator.leaveTo(target.payUrl)
                PayMode.None -> navigator.close()
                // The payment sheet reads for itself, and says so when that fails.
                PayMode.Sheet,
                null -> navigator.showPayment(target)
            }
            LiveCardState.NotConnected,
            LiveCardState.NotAvailable -> navigator.close()
        }
    }
}

/** As long as a label of a card. */
private const val MAX_SERVICE_NAME = 40
