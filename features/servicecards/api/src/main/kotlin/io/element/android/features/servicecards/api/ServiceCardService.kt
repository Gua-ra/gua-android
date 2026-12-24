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

/**
 * Owns the connections of one account and everything read through them. Requests run in the session's scope, so a card that scrolls away
 * or a second copy of it neither stops a request nor sends another one.
 */
interface ServiceCardService {
    /** Starts following the account's rooms and the app's return to the foreground. To be called once per session. */
    fun start()

    /**
     * The state of a card, for as long as it is on screen: collecting this flow is what makes the card visible to the service.
     * It reads the values when they are missing or older than the service allows, and on each return to the foreground.
     */
    fun liveCard(source: ServiceCardSource, ref: String): Flow<LiveCardState>

    /** What [liveCard] said last, for a card that comes back on screen before the flow has said anything. */
    fun lastLiveCard(source: ServiceCardSource, ref: String): LiveCardState

    /** Reads the card now, for when the payment sheet opens or closes. Joins a read of the same card that is already running. */
    suspend fun refresh(source: ServiceCardSource, ref: String)

    /** A card of the service was seen, sent at [sentAt] on the homeserver's clock. Answers read before it may miss a change it reports. */
    fun cardSeen(source: ServiceCardSource, sentAt: Long)

    suspend fun paymentOffer(source: ServiceCardSource, ref: String): ServiceAnswer<PaymentOffer>

    /** Asks for a code for [optionId]; [minor] is the amount the person saw. */
    suspend fun paymentCode(source: ServiceCardSource, ref: String, optionId: String, minor: Long): ServiceAnswer<PaymentCodeAnswer>

    /**
     * Reads the texts and apps of the payment sheet, once per opening. They are never saved. The answer is not available when this version
     * of the app cannot show the sheet: only the service's own page can take the payment then.
     */
    suspend fun paymentSheet(source: ServiceCardSource): ServiceAnswer<PaymentSheet>

    /** The payment apps opened before for this service. */
    suspend fun openedPaymentApps(source: ServiceCardSource): OpenedPaymentApps

    /** [chosenTargetId] is set when the person chose between two installed apps, so that the question is asked once. */
    suspend fun setPaymentAppOpened(source: ServiceCardSource, appId: String, chosenTargetId: String?)
}

@Immutable
sealed interface LiveCardState {
    /** The card shows the values of its message. */
    data object NotConnected : LiveCardState

    data class Connected(
        /** The last answer, kept when a later read fails; null before the first one. */
        val card: LiveCard?,
        val isReading: Boolean,
        /** Whether the latest read failed. */
        val hasFailed: Boolean,
    ) : LiveCardState

    /** The service no longer has this card for the connected person: the pay button is not shown. */
    data object NotAvailable : LiveCardState
}

@Immutable
sealed interface ServiceAnswer<out T> {
    data class Success<T>(val value: T) : ServiceAnswer<T>

    /** There is no connection, or the service ended it. */
    data object NotConnected : ServiceAnswer<Nothing>

    data object NotAvailable : ServiceAnswer<Nothing>

    /** Includes an answer that broke a rule. [retryAfter] is set when the service asked to wait. */
    data class Failed(val retryAfter: Duration?) : ServiceAnswer<Nothing>
}

@Immutable
data class OpenedPaymentApps(
    val lastAppId: String? = null,
    /** The id of the chosen target by the id of its app. */
    val chosenTargetIds: Map<String, String> = emptyMap(),
)
