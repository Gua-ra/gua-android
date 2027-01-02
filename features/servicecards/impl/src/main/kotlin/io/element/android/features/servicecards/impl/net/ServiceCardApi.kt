/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.net

import io.element.android.features.servicecards.api.card.LiveCard
import io.element.android.features.servicecards.api.card.ServiceOrigin
import io.element.android.features.servicecards.api.payment.PaymentCodeAnswer
import io.element.android.features.servicecards.api.payment.PaymentOffer
import io.element.android.features.servicecards.api.payment.PaymentSheet
import kotlin.time.Duration

/** Do not log tokens, codes, bodies, amounts or refs. */
interface ServiceCardApi {
    suspend fun connect(service: ServiceOrigin, code: String, verifier: String): ApiResult<IssuedToken>

    /** Errors are ignored and the request is not retried. */
    suspend fun disconnect(service: ServiceOrigin, token: String)

    suspend fun card(service: ServiceOrigin, token: String, ref: String): ApiResult<CardAnswer>

    suspend fun paymentOffer(service: ServiceOrigin, token: String, ref: String): ApiResult<PaymentOffer>

    suspend fun paymentCode(service: ServiceOrigin, token: String, ref: String, optionId: String, minor: Long): ApiResult<PaymentCodeAnswer>

    /** Returns [ApiResult.NotFound] for an invalid response, because a retry would return the same sheet. */
    suspend fun paymentSheet(service: ServiceOrigin, token: String): ApiResult<PaymentSheet>
}

sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>

    data object Unauthorized : ApiResult<Nothing>

    data object NotFound : ApiResult<Nothing>

    /** [retryAfter] is only set for HTTP status 429. */
    data class Failed(val retryAfter: Duration? = null) : ApiResult<Nothing>
}

data class IssuedToken(val token: String, val expiresIn: Duration) {
    override fun toString(): String = "IssuedToken(redacted)"
}

/** [json] is the unmodified response body, which is stored and revalidated each time it is read. */
data class CardAnswer(val json: String, val card: LiveCard) {
    override fun toString(): String = "CardAnswer(redacted)"
}
