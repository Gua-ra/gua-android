/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.test

import io.element.android.features.servicecards.api.LiveCardState
import io.element.android.features.servicecards.api.OpenedPaymentApps
import io.element.android.features.servicecards.api.ServiceAnswer
import io.element.android.features.servicecards.api.ServiceCardService
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.payment.PaymentCodeAnswer
import io.element.android.features.servicecards.api.payment.PaymentOffer
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.tests.testutils.lambda.lambdaError
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onEach

class FakeServiceCardService(
    private val startResult: () -> Unit = {},
    private val liveCardResult: ((ServiceCardSource, String) -> Flow<LiveCardState>)? = null,
    private val refreshResult: suspend (ServiceCardSource, String) -> Unit = { _, _ -> },
    private val cardSeenResult: (ServiceCardSource, Long) -> Unit = { _, _ -> },
    private val paymentOfferResult: suspend (ServiceCardSource, String) -> ServiceAnswer<PaymentOffer> = { _, _ -> lambdaError() },
    private val paymentCodeResult: suspend (ServiceCardSource, String, String, Long) -> ServiceAnswer<PaymentCodeAnswer> = { _, _, _, _ -> lambdaError() },
    private val paymentSheetResult: suspend (ServiceCardSource) -> ServiceAnswer<PaymentSheet> = { lambdaError() },
    var openedPaymentApps: OpenedPaymentApps = OpenedPaymentApps(),
) : ServiceCardService {
    val liveCards = MutableStateFlow<LiveCardState>(LiveCardState.NotConnected)

    override fun start() = startResult()

    private val lastLiveCards = mutableMapOf<String, LiveCardState>()

    override fun liveCard(source: ServiceCardSource, ref: String): Flow<LiveCardState> {
        return (liveCardResult?.invoke(source, ref) ?: liveCards).onEach { lastLiveCards[ref] = it }
    }

    override fun lastLiveCard(source: ServiceCardSource, ref: String): LiveCardState = lastLiveCards[ref] ?: LiveCardState.NotConnected

    override suspend fun refresh(source: ServiceCardSource, ref: String) = refreshResult(source, ref)

    override fun cardSeen(source: ServiceCardSource, sentAt: Long) = cardSeenResult(source, sentAt)

    override suspend fun paymentOffer(source: ServiceCardSource, ref: String): ServiceAnswer<PaymentOffer> = paymentOfferResult(source, ref)

    override suspend fun paymentCode(
        source: ServiceCardSource,
        ref: String,
        optionId: String,
        minor: Long,
    ): ServiceAnswer<PaymentCodeAnswer> = paymentCodeResult(source, ref, optionId, minor)

    override suspend fun paymentSheet(source: ServiceCardSource): ServiceAnswer<PaymentSheet> = paymentSheetResult(source)

    override suspend fun openedPaymentApps(source: ServiceCardSource): OpenedPaymentApps = openedPaymentApps

    override suspend fun setPaymentAppOpened(source: ServiceCardSource, appId: String, chosenTargetId: String?) {
        val chosenTargetIds = openedPaymentApps.chosenTargetIds
        openedPaymentApps = OpenedPaymentApps(
            lastAppId = appId,
            chosenTargetIds = if (chosenTargetId == null) chosenTargetIds else chosenTargetIds + (appId to chosenTargetId),
        )
    }
}
