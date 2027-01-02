/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.sheet

import androidx.compose.runtime.Immutable
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetEvent
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetState
import io.element.android.features.servicecards.impl.connectquestion.ConnectQuestionState
import io.element.android.features.servicecards.impl.payment.PaymentState

data class InternalServiceCardSheetState(
    val content: SheetContent,
    /** One-time action for the view. Cleared by [InternalServiceCardSheetEvent.ActionDone]. */
    val action: SheetAction?,
    override val eventSink: (ServiceCardSheetEvent) -> Unit,
    val locale: ServiceLocale?,
) : ServiceCardSheetState

@Immutable
sealed interface SheetContent {
    data object None : SheetContent

    data class ConnectQuestion(val state: ConnectQuestionState) : SheetContent

    data class Payment(val state: PaymentState) : SheetContent
}

@Immutable
sealed interface SheetAction {
    data class OpenUrl(val url: String) : SheetAction

    /** [language] is the language tag to request, or null for the app language. */
    data class OpenConnectPage(val url: String, val language: String? = null) : SheetAction

    data object SendReceipt : SheetAction
}

sealed interface InternalServiceCardSheetEvent : ServiceCardSheetEvent {
    data object Dismiss : InternalServiceCardSheetEvent

    data object ActionDone : InternalServiceCardSheetEvent
}
