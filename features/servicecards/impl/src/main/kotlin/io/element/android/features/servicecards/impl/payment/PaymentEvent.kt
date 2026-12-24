/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import io.element.android.features.servicecards.api.payment.PaymentApp
import io.element.android.features.servicecards.api.payment.PaymentOption
import io.element.android.features.servicecards.api.payment.PaymentTarget

sealed interface PaymentEvent {
    data class SelectOption(val option: PaymentOption) : PaymentEvent

    data class ChangeAmount(val text: String) : PaymentEvent

    data object ConfirmAmount : PaymentEvent

    /** Another card has to be paid first. */
    data object PayFirstCard : PaymentEvent

    data object CopyCode : PaymentEvent

    data object ToggleCode : PaymentEvent

    data class OpenApp(val app: PaymentApp) : PaymentEvent

    data class ChooseTarget(val target: PaymentTarget) : PaymentEvent

    /** Asks again which of two apps to open. */
    data class ChangeTarget(val app: PaymentApp) : PaymentEvent

    data object DismissTargetQuestion : PaymentEvent

    data object OpenStore : PaymentEvent

    data object PayWithOtherDevice : PaymentEvent

    data object NotPaid : PaymentEvent

    data object RequestNewCode : PaymentEvent

    data object SendReceipt : PaymentEvent

    data object OpenPortal : PaymentEvent

    data object Retry : PaymentEvent

    data object Back : PaymentEvent
}
