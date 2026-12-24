/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.payment

import io.element.android.features.servicecards.api.card.ServiceCardCodec.MAX_LABEL
import io.element.android.features.servicecards.api.card.ServiceCardCodec.MAX_TEXT
import io.element.android.features.servicecards.api.card.ServiceCardCodec.MAX_TITLE
import io.element.android.features.servicecards.api.card.ServiceCardCodec.icon
import io.element.android.features.servicecards.api.json.InvalidFieldException
import io.element.android.features.servicecards.api.json.StrictFields
import io.element.android.features.servicecards.api.json.readStrictly
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.serialization.json.JsonObject
import kotlin.time.Duration.Companion.seconds

/** Reads the answers about a payment. One field that breaks a rule refuses the whole answer. */
object PaymentCodec {
    private const val MAX_OPTIONS = 20
    private const val MAX_CODE = 4096
    private const val MAX_SHOW_SECONDS = 3600L
    private val AMOUNTS = 1L..999_999_999_999L

    // The service chooses the ids; the app only sends them back, in a JSON body.
    private val OPTION_ID = Regex("""[\x21-\x7E]{1,64}""")
    private val CODE = Regex("""[\x20-\x7E]{1,$MAX_CODE}""")

    fun decodeOffer(answer: JsonObject): PaymentOffer? = answer.readStrictly { offer() }

    /** [minor] is the amount the person saw: a code for any other amount is refused. */
    fun decodeCode(answer: JsonObject, minor: Long): PaymentCodeAnswer.Issued? = answer.readStrictly {
        val payee = fields("payee")
        PaymentCodeAnswer.Issued(
            code = string("code").takeIf(CODE::matches) ?: throw InvalidFieldException("code"),
            minor = whole("minor", minor..minor),
            payeeName = payee.text("name", MAX_TEXT),
            payeeBank = payee.text("bank", MAX_TEXT),
            reference = text("reference", MAX_TEXT),
            balance = balance(minor),
            // A longer time is shortened rather than refused, since the code only leaves the screen earlier.
            showFor = whole("show_for", 1..Int.MAX_VALUE.toLong()).coerceAtMost(MAX_SHOW_SECONDS).seconds,
            note = optionalText("note", MAX_TEXT),
        )
    }

    fun decodeChange(answer: JsonObject): PaymentCodeAnswer.Changed? = answer.readStrictly {
        if (string("error") != "changed") throw InvalidFieldException("error")
        PaymentCodeAnswer.Changed(message = text("message", MAX_TEXT), offer = fields("payment").offer())
    }

    /** The two amounts stand beside the one to pay, so they have to add up. Without both there is nothing to show. */
    private fun StrictFields.balance(minor: Long): PaymentBalance? {
        val open = optionalWhole("open", AMOUNTS)
        val after = optionalWhole("after", AMOUNTS)
        return when {
            open == null && after == null -> null
            open != null && after == open - minor -> PaymentBalance(open = open, after = after)
            else -> throw InvalidFieldException("after")
        }
    }

    private fun StrictFields.offer(): PaymentOffer {
        val standing = when (string("state")) {
            "open" -> PaymentStanding.Open
            "paid" -> PaymentStanding.Paid
            "review" -> PaymentStanding.Review
            else -> throw InvalidFieldException("state")
        }
        return PaymentOffer(
            standing = standing,
            title = text("title", MAX_TITLE),
            message = optionalText("message", MAX_TEXT),
            detail = optionalText("detail", MAX_TEXT),
            notice = optionalFields("notice")?.run { PaymentNotice(icon = icon(), text = text("text", MAX_TEXT)) },
            warning = optionalFields("warning")?.run {
                PaymentWarning(text = text("text", MAX_TEXT), action = optionalText("action", MAX_TEXT))
            },
            options = options(isOpen = standing == PaymentStanding.Open),
            payFirst = optionalFields("oldest_open")?.run {
                CardToPayFirst(ref = ref("ref"), text = text("text", MAX_TEXT), action = text("action", MAX_TEXT))
            },
        )
    }

    private fun StrictFields.options(isOpen: Boolean): ImmutableList<PaymentOption> {
        val options = fieldsList("options", MAX_OPTIONS).map { option -> option.toOption() }
        val isValid = options.isNotEmpty() == isOpen && options.distinctBy { it.id }.size == options.size
        return if (isValid) options.toImmutableList() else throw InvalidFieldException("options")
    }

    private fun StrictFields.toOption() = PaymentOption(
        id = string("id").takeIf(OPTION_ID::matches) ?: throw InvalidFieldException("id"),
        label = text("label", MAX_LABEL),
        detail = optionalText("detail", MAX_TEXT),
        amount = amount(),
        note = optionalText("note", MAX_TEXT),
    )

    private fun StrictFields.amount(): OptionAmount {
        val minor = optionalWhole("minor", AMOUNTS)
        val min = optionalWhole("min", AMOUNTS)
        val max = optionalWhole("max", AMOUNTS)
        return when {
            minor != null && min == null && max == null -> OptionAmount.Fixed(minor)
            minor == null && min != null && max != null && min <= max -> OptionAmount.Chosen(min, max)
            else -> throw InvalidFieldException("minor")
        }
    }
}
