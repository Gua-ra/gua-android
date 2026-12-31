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

@Immutable
data class MessageServiceCard(
    val source: ServiceCardSource,
    val card: ServiceCard,
    /** Milliseconds since the epoch. */
    val sentAt: Long,
    /** Message text without the quote that the card replaces. Null when no other text remains or the card replaces the whole body. */
    val textAbove: TimelineItemTextContent?,
    val locale: ServiceLocale? = null,
    val senderDisplayName: String? = null,
)

val TimelineItemEventContent.serviceCard: MessageServiceCard?
    get() = (this as? TimelineItemTextContent)?.serviceCard
