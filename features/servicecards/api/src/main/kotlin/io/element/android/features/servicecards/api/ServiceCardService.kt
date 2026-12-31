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

/** Card reads run in the session scope: they continue when a card scrolls off screen, and copies of the same card share them. */
interface ServiceCardService {
    /** Call once per session. */
    fun start()

    /**
     * Collect the flow only while the card is on screen: collection triggers a read when the values are missing or expired, and each
     * time the app returns to the foreground.
     */
    fun liveCard(source: ServiceCardSource, ref: String): Flow<LiveCardState>

    fun lastLiveCard(source: ServiceCardSource, ref: String): LiveCardState

    /** Concurrent calls for the same card share one read. */
    suspend fun refresh(source: ServiceCardSource, ref: String)

    /** A card newer than the saved values triggers a new read. [sentAt] is homeserver time, in milliseconds. */
    fun cardSeen(source: ServiceCardSource, sentAt: Long)

    suspend fun paymentOffer(source: ServiceCardSource, ref: String): ServiceAnswer<PaymentOffer>

    /** [minor] is the amount displayed to the user, in minor units. */
    suspend fun paymentCode(source: ServiceCardSource, ref: String, optionId: String, minor: Long): ServiceAnswer<PaymentCodeAnswer>

    /**
     * Call it each time the sheet opens and do not save the result.
     * With [ServiceAnswer.NotAvailable], the app must open the payment page of the service instead.
     */
    suspend fun paymentSheet(source: ServiceCardSource): ServiceAnswer<PaymentSheet>

    suspend fun openedPaymentApps(source: ServiceCardSource): OpenedPaymentApps

    /** Saves [chosenTargetId] to ask the user only once which of two installed apps to open. Null when there was no choice. */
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

    /** The service no longer has this card for the connected user. */
    data object NotAvailable : LiveCardState
}

@Immutable
sealed interface ServiceAnswer<out T> {
    data class Success<T>(val value: T) : ServiceAnswer<T>

    /** There is no connection, or the service rejected its token. */
    data object NotConnected : ServiceAnswer<Nothing>

    data object NotAvailable : ServiceAnswer<Nothing>

    /** The request failed or the response was invalid. [retryAfter] is the delay requested by the service, or null. */
    data class Failed(val retryAfter: Duration?) : ServiceAnswer<Nothing>
}

@Immutable
data class OpenedPaymentApps(
    val lastAppId: String? = null,
    /** Keyed by app id. */
    val chosenTargetIds: Map<String, String> = emptyMap(),
)
