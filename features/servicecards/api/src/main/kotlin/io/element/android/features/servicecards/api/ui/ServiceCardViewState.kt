/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.ui

import androidx.compose.runtime.Immutable
import io.element.android.features.servicecards.api.card.CardContent
import io.element.android.features.servicecards.api.card.ServiceCard

@Immutable
data class ServiceCardViewState(
    /** What the message says. */
    val card: ServiceCard,
    /** The last answer of the service, or the content of [card] before the first one. */
    val content: CardContent,
    /** Null for a card that never refreshes: it says nothing about its age. */
    val freshness: CardFreshness?,
    val payAction: CardPayAction,
    val eventSink: (ServiceCardViewEvent) -> Unit,
)

sealed interface ServiceCardViewEvent {
    data object TryAgain : ServiceCardViewEvent
}

@Immutable
sealed interface CardFreshness {
    val age: CardAge

    /** The values are the ones of the message, and the person can ask for the current ones. */
    data class NotConnected(override val age: CardAge) : CardFreshness

    data class Connected(
        override val age: CardAge,
        val isReading: Boolean,
        val hasFailed: Boolean,
    ) : CardFreshness

    data class NotAvailable(override val age: CardAge) : CardFreshness
}

/** When the values on the card were true. */
@Immutable
sealed interface CardAge {
    /** On the day of the message. */
    data class MessageDate(val date: String) : CardAge

    data class Today(val time: String) : CardAge

    data class Yesterday(val time: String) : CardAge

    data class Earlier(val date: String) : CardAge
}

/** What the pay button does now. */
enum class CardPayAction {
    /** Asks to connect first. */
    Connect,
    OpenSheet,
    OpenUrl,

    /** The button is not shown. */
    None,
}
