/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.payment

import androidx.compose.runtime.Immutable
import io.element.android.features.servicecards.api.card.CardIcon
import kotlinx.collections.immutable.ImmutableList
import kotlin.time.Duration

/** Amounts are in minor units and calculated by the service. The app must not calculate amounts for display. */
@Immutable
data class PaymentOffer(
    val standing: PaymentStanding,
    val title: String,
    val message: String?,
    val detail: String?,
    val notice: PaymentNotice?,
    val warning: PaymentWarning?,
    /** In display order. Empty unless [standing] is [PaymentStanding.Open]. */
    val options: ImmutableList<PaymentOption>,
    val payFirst: CardToPayFirst?,
)

enum class PaymentStanding { Open, Paid, Review }

@Immutable
data class PaymentNotice(
    val icon: CardIcon?,
    val text: String,
)

@Immutable
data class PaymentWarning(
    val text: String,
    val action: String?,
)

@Immutable
data class CardToPayFirst(
    val ref: String,
    val text: String,
    val action: String,
)

@Immutable
data class PaymentOption(
    val id: String,
    val label: String,
    val detail: String?,
    val amount: OptionAmount,
    val note: String?,
)

@Immutable
sealed interface OptionAmount {
    data class Fixed(val minor: Long) : OptionAmount

    data class Chosen(val min: Long, val max: Long) : OptionAmount
}

@Immutable
data class PaymentBalance(
    val open: Long,
    val after: Long,
)

@Immutable
sealed interface PaymentCodeAnswer {
    /** Must not be persisted or logged. */
    data class Issued(
        val code: String,
        val minor: Long,
        val payeeName: String,
        val payeeBank: String,
        val reference: String,
        /** Null when the payment settles the entire outstanding balance. */
        val balance: PaymentBalance?,
        val showFor: Duration,
        val note: String?,
    ) : PaymentCodeAnswer {
        override fun toString(): String = "Issued(redacted)"
    }

    /** No code was issued because the option or its amount has changed. [offer] contains the current options. */
    data class Changed(
        val message: String,
        val offer: PaymentOffer,
    ) : PaymentCodeAnswer
}
