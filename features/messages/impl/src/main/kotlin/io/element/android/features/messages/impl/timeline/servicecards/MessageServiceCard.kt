/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.servicecards

import androidx.compose.runtime.Immutable
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemEventContent
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextContent
import io.element.android.features.servicecards.api.card.ServiceCard
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceLocale

/** A card that passed every check. The message keeps its own text for copy, reply preview, search and notifications. */
@Immutable
data class MessageServiceCard(
    val source: ServiceCardSource,
    val card: ServiceCard,
    /** When the message was sent, in milliseconds since the epoch. */
    val sentAt: Long,
    /** What to show above the card in place of the whole text, or null when the card stands alone. */
    val textAbove: TimelineItemTextContent?,
    /** The language its approval names, or null for the app language. */
    val locale: ServiceLocale? = null,
    /** The sender's name in the room, by which the sign-in question names the service. */
    val senderDisplayName: String? = null,
)

val TimelineItemEventContent.serviceCard: MessageServiceCard?
    get() = (this as? TimelineItemTextContent)?.serviceCard
