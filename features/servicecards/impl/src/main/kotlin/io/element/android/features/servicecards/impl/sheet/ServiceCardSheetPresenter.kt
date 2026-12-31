/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.sheet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Inject
import io.element.android.features.servicecards.api.ServiceConnector
import io.element.android.features.servicecards.api.sheet.ConnectReason
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetEvent
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetState
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetTarget
import io.element.android.features.servicecards.impl.connectquestion.ConnectQuestionPresenter
import io.element.android.features.servicecards.impl.payment.PaymentPresenter
import io.element.android.libraries.architecture.Presenter

@Inject
class ServiceCardSheetPresenter(
    private val connector: ServiceConnector,
    private val connectQuestionPresenterFactory: ConnectQuestionPresenter.Factory,
    private val paymentPresenterFactory: PaymentPresenter.Factory,
) : Presenter<ServiceCardSheetState> {
    @Composable
    override fun present(): ServiceCardSheetState {
        val sheet = remember { Sheet(connector) }
        val request = sheet.request
        val content = key(request) {
            when (request) {
                null -> SheetContent.None
                is SheetRequest.ConnectQuestion -> SheetContent.ConnectQuestion(
                    remember { connectQuestionPresenterFactory.create(request.target, request.reason, Navigator(sheet, request)) }.present()
                )
                is SheetRequest.Payment -> SheetContent.Payment(
                    remember { paymentPresenterFactory.create(request.target, Navigator(sheet, request)) }.present()
                )
            }
        }

        fun handleEvent(event: ServiceCardSheetEvent) {
            when (event) {
                is ServiceCardSheetEvent.AskToConnect -> sheet.show(SheetRequest.ConnectQuestion(event.target, event.reason))
                is ServiceCardSheetEvent.Pay -> sheet.show(SheetRequest.Payment(event.target))
                InternalServiceCardSheetEvent.Dismiss -> sheet.show(null)
                InternalServiceCardSheetEvent.ActionDone -> sheet.action = null
            }
        }

        return InternalServiceCardSheetState(
            content = content,
            action = sheet.action,
            eventSink = ::handleEvent,
            locale = request?.target?.locale,
        )
    }

    private sealed interface SheetRequest {
        val target: ServiceCardSheetTarget

        data class ConnectQuestion(override val target: ServiceCardSheetTarget, val reason: ConnectReason) : SheetRequest

        data class Payment(override val target: ServiceCardSheetTarget) : SheetRequest
    }

    private class Sheet(private val connector: ServiceConnector) {
        var request by mutableStateOf<SheetRequest?>(null)
            private set
        var action by mutableStateOf<SheetAction?>(null)

        /**
         * Leaving the connect question cancels its sign-in. Do not reset the connector on dispose, because Android can recreate the
         * screen while the browser is open.
         */
        fun show(next: SheetRequest?) {
            if (request is SheetRequest.ConnectQuestion) connector.reset()
            request = next
        }
    }

    /** Ignores calls after [request] is no longer shown, because a response can arrive after the user closed or changed the sheet. */
    private class Navigator(private val sheet: Sheet, private val request: SheetRequest) : ServiceCardSheetNavigator {
        override fun askToConnect(target: ServiceCardSheetTarget, reason: ConnectReason) = ifShown {
            sheet.show(SheetRequest.ConnectQuestion(target, reason))
        }

        override fun showPayment(target: ServiceCardSheetTarget) = ifShown {
            sheet.show(SheetRequest.Payment(target))
        }

        override fun openConnectPage(url: String) = ifShown {
            sheet.action = SheetAction.OpenConnectPage(url, request.target.locale?.languageTag)
        }

        override fun leaveTo(url: String?) = ifShown {
            sheet.show(null)
            sheet.action = url?.let(SheetAction::OpenUrl)
        }

        override fun sendReceipt() = ifShown {
            sheet.show(null)
            sheet.action = SheetAction.SendReceipt
        }

        override fun close() = ifShown {
            sheet.show(null)
        }

        private fun ifShown(move: () -> Unit) {
            if (sheet.request == request) move()
        }
    }
}
