/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.sheet

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceLocale

/** The sheet of the open conversation. It asks to connect, or takes a payment, for one card at a time. */
@Stable
interface ServiceCardSheetState {
    val eventSink: (ServiceCardSheetEvent) -> Unit
}

interface ServiceCardSheetEvent {
    data class AskToConnect(val target: ServiceCardSheetTarget, val reason: ConnectReason) : ServiceCardSheetEvent

    data class Pay(val target: ServiceCardSheetTarget) : ServiceCardSheetEvent
}

/** What the person wants to do once the account is connected. */
enum class ConnectReason { SeeCurrentValues, Pay }

/** The card a sheet is about. */
@Immutable
data class ServiceCardSheetTarget(
    val source: ServiceCardSource,
    val ref: String,
    /** The title of the card, shown until the service's own texts arrive. */
    val title: String,
    /** The service's own page that takes the payment. */
    val payUrl: String?,
    /** The service's own page with the details of the card. */
    val detailsUrl: String?,
    /** The language of the card's approval, or null for the app language. */
    val locale: ServiceLocale? = null,
    /** The sender's name in the room, which may name the service. */
    val senderDisplayName: String? = null,
)

/** Null where no sheet can open: the pay button then opens its URL. */
val LocalServiceCardSheetSink = compositionLocalOf<((ServiceCardSheetEvent) -> Unit)?> { null }
