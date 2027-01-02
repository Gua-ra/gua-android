/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.servicecards

import io.element.android.features.messages.impl.timeline.actions.MessageAction
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemTextContent
import io.element.android.features.servicecards.api.card.ServiceCard
import io.element.android.features.servicecards.test.aServiceCard
import io.element.android.features.servicecards.test.aServiceCardSource
import kotlinx.collections.immutable.toImmutableList

internal val A_PAY_ACTION = MessageAction(label = "Pay", url = "https://craft.example.org/pottery/pay")
internal val A_DETAILS_ACTION = MessageAction(label = "See details", url = "https://craft.example.org/pottery")

internal fun aContentWithServiceCard(
    card: ServiceCard = aServiceCard(payUrl = A_PAY_ACTION.url),
    sentAt: Long = 0,
    textAbove: TimelineItemTextContent? = null,
    actions: List<MessageAction> = listOf(A_PAY_ACTION, A_DETAILS_ACTION),
) = aTimelineItemTextContent(body = "The text of the message").copy(
    actions = actions.toImmutableList(),
    serviceCard = MessageServiceCard(source = aServiceCardSource(), card = card, sentAt = sentAt, textAbove = textAbove),
)
