/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.net

import io.element.android.features.servicecards.api.card.ServiceOrigin
import io.element.android.features.servicecards.api.payment.PaymentCodeAnswer
import io.element.android.features.servicecards.api.payment.PaymentOffer
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.tests.testutils.lambda.lambdaError

class FakeServiceCardApi(
    var connectResult: suspend (code: String, verifier: String) -> ApiResult<IssuedToken> = { _, _ -> lambdaError() },
    var cardResult: suspend (token: String, ref: String) -> ApiResult<CardAnswer> = { _, _ -> lambdaError() },
    var paymentOfferResult: suspend (token: String) -> ApiResult<PaymentOffer> = { lambdaError() },
    var paymentCodeResult: suspend (optionId: String, minor: Long) -> ApiResult<PaymentCodeAnswer> = { _, _ -> lambdaError() },
    var paymentSheetResult: suspend () -> ApiResult<PaymentSheet> = { lambdaError() },
    var disconnectResult: suspend () -> Unit = {},
) : ServiceCardApi {
    /** The tokens the services were asked to end. */
    val disconnected = mutableListOf<String>()

    /** The refs that were asked for, in order. */
    val cardRequests = mutableListOf<String>()

    override suspend fun connect(service: ServiceOrigin, code: String, verifier: String) = connectResult(code, verifier)

    override suspend fun disconnect(service: ServiceOrigin, token: String) {
        disconnected += token
        disconnectResult()
    }

    override suspend fun card(service: ServiceOrigin, token: String, ref: String): ApiResult<CardAnswer> {
        cardRequests += ref
        return cardResult(token, ref)
    }

    override suspend fun paymentOffer(service: ServiceOrigin, token: String, ref: String) = paymentOfferResult(token)

    override suspend fun paymentCode(service: ServiceOrigin, token: String, ref: String, optionId: String, minor: Long) = paymentCodeResult(optionId, minor)

    override suspend fun paymentSheet(service: ServiceOrigin, token: String) = paymentSheetResult()
}
