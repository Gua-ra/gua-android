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

/** What the service offers to pay now. Amounts are whole minor units, computed by the service; the app shows none that it worked out itself. */
@Immutable
data class PaymentOffer(
    val standing: PaymentStanding,
    val title: String,
    val message: String?,
    val detail: String?,
    val notice: PaymentNotice?,
    val warning: PaymentWarning?,
    /** Never empty while the standing is [PaymentStanding.Open], in the order to list them. */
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

/** Another card has to be paid first; [ref] names it. */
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

    /** The person types an amount between these two. */
    data class Chosen(val min: Long, val max: Long) : OptionAmount
}

/** What is open before a smaller payment, and what stays open once it is recorded. */
@Immutable
data class PaymentBalance(
    val open: Long,
    val after: Long,
)

@Immutable
sealed interface PaymentCodeAnswer {
    /** A payment code. It is only kept in memory, and its printed form hides everything. */
    data class Issued(
        val code: String,
        val minor: Long,
        val payeeName: String,
        val payeeBank: String,
        val reference: String,
        /** Null when the payment settles all that is open. */
        val balance: PaymentBalance?,
        /** How long the code may stay on screen. */
        val showFor: Duration,
        val note: String?,
    ) : PaymentCodeAnswer {
        override fun toString(): String = "Issued(redacted)"
    }

    /** The option or the amount no longer matches. No code was issued. */
    data class Changed(
        val message: String,
        val offer: PaymentOffer,
    ) : PaymentCodeAnswer
}
