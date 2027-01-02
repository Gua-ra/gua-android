/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api

import androidx.compose.runtime.Immutable
import io.element.android.features.servicecards.api.card.LiveCard
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.payment.PaymentCodeAnswer
import io.element.android.features.servicecards.api.payment.PaymentOffer
import io.element.android.features.servicecards.api.payment.PaymentSheet
import kotlinx.coroutines.flow.Flow
import kotlin.time.Duration

/** Card requests run in the session scope. They outlive the timeline item that triggered them and are shared by all copies of a card. */
interface ServiceCardService {
    /** Call once per session. */
    fun start()

    /**
     * Collect only while the card is on screen. Collection fetches the card if its cached response is missing or expired. A collected card
     * is also refetched each time the app returns to the foreground.
     */
    fun liveCard(source: ServiceCardSource, ref: String): Flow<LiveCardState>

    fun lastLiveCard(source: ServiceCardSource, ref: String): LiveCardState

    /** Concurrent calls for the same card share one request. */
    suspend fun refresh(source: ServiceCardSource, ref: String)

    /**
     * Reports a card message shown in the timeline. Visible cards of the same service are refetched if their values predate it.
     * [sentAt] is the `origin_server_ts` of the message, in milliseconds.
     */
    fun cardSeen(source: ServiceCardSource, sentAt: Long)

    suspend fun paymentOffer(source: ServiceCardSource, ref: String): ServiceAnswer<PaymentOffer>

    /** [minor] is the amount displayed to the user, in minor units. */
    suspend fun paymentCode(source: ServiceCardSource, ref: String, optionId: String, minor: Long): ServiceAnswer<PaymentCodeAnswer>

    /**
     * Fetch the sheet each time it opens and do not persist it.
     * On [ServiceAnswer.NotAvailable], which includes an invalid response, open the payment page of the service instead.
     */
    suspend fun paymentSheet(source: ServiceCardSource): ServiceAnswer<PaymentSheet>

    suspend fun openedPaymentApps(source: ServiceCardSource): OpenedPaymentApps

    /**
     * Stores the last opened app and the user's choice between two installed targets, which is reused for later payments.
     * A null [chosenTargetId] leaves the stored selection unchanged.
     */
    suspend fun setPaymentAppOpened(source: ServiceCardSource, appId: String, chosenTargetId: String?)
}

@Immutable
sealed interface LiveCardState {
    data object NotConnected : LiveCardState

    data class Connected(
        /** The last successful response, or null before the first one. */
        val card: LiveCard?,
        val isReading: Boolean,
        val hasFailed: Boolean,
    ) : LiveCardState

    /** The service returned 404. The card does not exist or is not accessible to the connected user. */
    data object NotAvailable : LiveCardState
}

@Immutable
sealed interface ServiceAnswer<out T> {
    data class Success<T>(val value: T) : ServiceAnswer<T>

    /** The source is not approved, there is no connection, or the service rejected the token. */
    data object NotConnected : ServiceAnswer<Nothing>

    data object NotAvailable : ServiceAnswer<Nothing>

    /** The request failed or the response was invalid. [retryAfter] is the rate-limit delay, or null if the request was not rate limited. */
    data class Failed(val retryAfter: Duration?) : ServiceAnswer<Nothing>
}

@Immutable
data class OpenedPaymentApps(
    val lastAppId: String? = null,
    /** Keyed by app ID. */
    val chosenTargetIds: Map<String, String> = emptyMap(),
)
