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
    val card: ServiceCard,
    /** The content of the last response, or of [card] when not connected, not available or before the first response. */
    val content: CardContent,
    /** Null for a card that cannot be refreshed. */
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

    data class NotConnected(override val age: CardAge) : CardFreshness

    data class Connected(
        override val age: CardAge,
        val isReading: Boolean,
        val hasFailed: Boolean,
    ) : CardFreshness

    data class NotAvailable(override val age: CardAge) : CardFreshness
}

@Immutable
sealed interface CardAge {
    data class MessageDate(val date: String) : CardAge

    data class Today(val time: String) : CardAge

    data class Yesterday(val time: String) : CardAge

    data class Earlier(val date: String) : CardAge
}

enum class CardPayAction {
    Connect,
    OpenSheet,
    OpenUrl,

    None,
}
