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

/** The calls a service answers. Nothing about them is logged: no token, code, body, amount or ref. */
interface ServiceCardApi {
    suspend fun connect(service: ServiceOrigin, code: String, verifier: String): ApiResult<IssuedToken>

    /** Asks the service to end a connection. There is one attempt and no result: the app has already forgotten the token. */
    suspend fun disconnect(service: ServiceOrigin, token: String)

    suspend fun card(service: ServiceOrigin, token: String, ref: String): ApiResult<CardAnswer>

    suspend fun paymentOffer(service: ServiceOrigin, token: String, ref: String): ApiResult<PaymentOffer>

    suspend fun paymentCode(service: ServiceOrigin, token: String, ref: String, optionId: String, minor: Long): ApiResult<PaymentCodeAnswer>

    /** An answer that breaks a rule counts as not found, since asking again would bring the same one. */
    suspend fun paymentSheet(service: ServiceOrigin, token: String): ApiResult<PaymentSheet>
}

sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>

    data object Unauthorized : ApiResult<Nothing>

    data object NotFound : ApiResult<Nothing>

    /** No answer, a refusal, or an answer that broke a rule. [retryAfter] is only set for 429. */
    data class Failed(val retryAfter: Duration? = null) : ApiResult<Nothing>
}

data class IssuedToken(val token: String, val expiresIn: Duration) {
    override fun toString(): String = "IssuedToken(redacted)"
}

/** [json] is the answer as received, which is what gets saved: it is checked again each time it is read back. */
data class CardAnswer(val json: String, val card: LiveCard) {
    override fun toString(): String = "CardAnswer(redacted)"
}
