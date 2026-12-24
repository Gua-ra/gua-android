/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl

import io.element.android.features.servicecards.api.card.ServiceCardCodec
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.json.parseJsonObject
import io.element.android.features.servicecards.impl.net.ApiResult
import io.element.android.features.servicecards.impl.net.CardAnswer
import io.element.android.features.servicecards.impl.store.StoredAnswer
import io.element.android.features.servicecards.impl.store.StoredConnection
import io.element.android.features.servicecards.impl.store.stored
import io.element.android.features.servicecards.test.A_SERVICE
import io.element.android.features.servicecards.test.aServiceCardSource

internal const val A_TOKEN = "token-one-0123456789"
internal const val ANOTHER_TOKEN = "token-two-0123456789"

internal fun aStoredConnection(
    service: String = A_SERVICE,
    token: String = A_TOKEN,
    expiresAt: Long = Long.MAX_VALUE,
    sources: List<ServiceCardSource> = listOf(aServiceCardSource()),
    answers: Map<String, StoredAnswer> = emptyMap(),
) = StoredConnection(
    service = service,
    token = token,
    expiresAt = expiresAt,
    sources = sources.map { it.stored() }.toSet(),
    answers = answers,
)

/** An answer whose title tells it from the others. */
internal fun aCardJson(title: String = "Pottery", refreshAfter: Int = 60): String {
    return """{"v": 1, "as_of": 1000, "refresh_after": $refreshAfter, "pay": "sheet", "title": "$title"}"""
}

internal fun aCardAnswer(title: String = "Pottery", refreshAfter: Int = 60): ApiResult.Success<CardAnswer> {
    val json = aCardJson(title, refreshAfter)
    return ApiResult.Success(CardAnswer(json = json, card = checkNotNull(ServiceCardCodec.decodeLiveCard(checkNotNull(parseJsonObject(json))))))
}
