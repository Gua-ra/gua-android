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
import io.element.android.features.servicecards.api.sheet.ConnectReason
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetEvent
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetState
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetTarget
import io.element.android.features.servicecards.impl.connectquestion.ConnectQuestionPresenter
import io.element.android.features.servicecards.impl.payment.PaymentPresenter
import io.element.android.libraries.architecture.Presenter

@Inject
class ServiceCardSheetPresenter(
    private val connectQuestionPresenterFactory: ConnectQuestionPresenter.Factory,
    private val paymentPresenterFactory: PaymentPresenter.Factory,
) : Presenter<ServiceCardSheetState> {
    @Composable
    override fun present(): ServiceCardSheetState {
        val sheet = remember { Sheet() }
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
                is ServiceCardSheetEvent.AskToConnect -> sheet.request = SheetRequest.ConnectQuestion(event.target, event.reason)
                is ServiceCardSheetEvent.Pay -> sheet.request = SheetRequest.Payment(event.target)
                InternalServiceCardSheetEvent.Dismiss -> sheet.request = null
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

    private class Sheet {
        var request by mutableStateOf<SheetRequest?>(null)
        var action by mutableStateOf<SheetAction?>(null)
    }

    /** For what [request] shows, and only while it does: an answer may arrive just after the person closed the sheet or went on. */
    private class Navigator(private val sheet: Sheet, private val request: SheetRequest) : ServiceCardSheetNavigator {
        override fun askToConnect(target: ServiceCardSheetTarget, reason: ConnectReason) = ifShown {
            sheet.request = SheetRequest.ConnectQuestion(target, reason)
        }

        override fun showPayment(target: ServiceCardSheetTarget) = ifShown {
            sheet.request = SheetRequest.Payment(target)
        }

        override fun openConnectPage(url: String) = ifShown {
            sheet.action = SheetAction.OpenConnectPage(url, request.target.locale?.languageTag)
        }

        override fun leaveTo(url: String?) = ifShown {
            sheet.request = null
            sheet.action = url?.let(SheetAction::OpenUrl)
        }

        override fun sendReceipt() = ifShown {
            sheet.request = null
            sheet.action = SheetAction.SendReceipt
        }

        override fun close() = ifShown {
            sheet.request = null
        }

        private fun ifShown(move: () -> Unit) {
            if (sheet.request == request) move()
        }
    }
}
