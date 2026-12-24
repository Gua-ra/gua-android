/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.test

import io.element.android.features.servicecards.api.card.CardContent
import io.element.android.features.servicecards.api.card.CardEyebrow
import io.element.android.features.servicecards.api.card.CardReplaces
import io.element.android.features.servicecards.api.card.CardRow
import io.element.android.features.servicecards.api.card.CardStatus
import io.element.android.features.servicecards.api.card.CardValue
import io.element.android.features.servicecards.api.card.LiveCard
import io.element.android.features.servicecards.api.card.PayMode
import io.element.android.features.servicecards.api.card.ServiceCard
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceOrigin
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.UserId
import kotlinx.collections.immutable.toImmutableList
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

const val A_SERVICE = "https://craft.example.org"
const val A_CARD_REF = "pottery"

fun aServiceOrigin(value: String = A_SERVICE): ServiceOrigin = checkNotNull(ServiceOrigin.parse(value))

fun aServiceCardSource(
    sender: UserId = UserId("@craft:example.org"),
    service: ServiceOrigin = aServiceOrigin(),
    roomId: RoomId = RoomId("!room:example.org"),
) = ServiceCardSource(
    sender = sender,
    service = service,
    roomId = roomId,
)

fun aServiceCard(
    service: ServiceOrigin = aServiceOrigin(),
    ref: String? = A_CARD_REF,
    replaces: CardReplaces = CardReplaces.Body,
    eyebrow: CardEyebrow? = null,
    content: CardContent = aCardContent(),
    payUrl: String? = null,
) = ServiceCard(
    service = service,
    ref = ref,
    replaces = replaces,
    eyebrow = eyebrow,
    content = content,
    payUrl = payUrl,
)

fun aCardContent(
    title: String = "Pottery",
    caption: String? = null,
    value: CardValue? = CardValue(label = "To pay", prefix = "R$", text = "1.500,00", detail = null),
    status: CardStatus? = null,
    progress: Int? = null,
    progressText: String? = null,
    rows: List<CardRow> = emptyList(),
    note: String? = null,
) = CardContent(
    title = title,
    caption = caption,
    value = value,
    status = status,
    progress = progress,
    progressText = progressText,
    rows = rows.toImmutableList(),
    note = note,
)

fun aLiveCard(
    asOf: Long = 1_000,
    refreshAfter: Duration = 1.minutes,
    payMode: PayMode = PayMode.Sheet,
    content: CardContent = aCardContent(),
) = LiveCard(
    asOf = asOf,
    refreshAfter = refreshAfter,
    payMode = payMode,
    content = content,
)
