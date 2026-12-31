/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.payment

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.features.servicecards.api.card.CardIcon
import io.element.android.features.servicecards.api.json
import io.element.android.features.servicecards.api.with
import kotlinx.collections.immutable.persistentListOf
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class PaymentCodecTest {
    private val offer = json(
        """
        {
          "state": "open", "title": "Pottery",
          "notice": {"icon": "check", "text": "Child tickets are paid."},
          "warning": {"text": "You made a code today.", "action": "Send receipt"},
          "options": [
            {"id": "adults", "label": "Adult tickets", "detail": "Ages 13 and up", "minor": 84000, "note": "Checked by hand"},
            {"id": "other", "label": "Another amount", "min": 1, "max": 84000}
          ],
          "oldest_open": {"ref": "drawing", "text": "Drawing class fills up first.", "action": "Open Drawing class"}
        }
        """.trimIndent()
    )

    private val code = json(
        """
        {
          "code": "00020126580014EXAMPLE", "minor": 50000, "payee": {"name": "Craft Studio", "bank": "Example Bank"},
          "reference": "pottery", "open": 84000, "after": 34000, "show_for": 600, "note": "Checked by hand"
        }
        """.trimIndent()
    )

    @Test
    fun `decodes every field of an offer`() {
        assertThat(PaymentCodec.decodeOffer(offer)).isEqualTo(
            PaymentOffer(
                standing = PaymentStanding.Open,
                title = "Pottery",
                message = null,
                detail = null,
                notice = PaymentNotice(icon = CardIcon.Check, text = "Child tickets are paid."),
                warning = PaymentWarning(text = "You made a code today.", action = "Send receipt"),
                options = persistentListOf(
                    PaymentOption("adults", "Adult tickets", "Ages 13 and up", OptionAmount.Fixed(84_000), "Checked by hand"),
                    PaymentOption("other", "Another amount", null, OptionAmount.Chosen(min = 1, max = 84_000), null),
                ),
                payFirst = CardToPayFirst(ref = "drawing", text = "Drawing class fills up first.", action = "Open Drawing class"),
            )
        )
    }

    @Test
    fun `requires options in an open offer and rejects them in any other state`() {
        val paid = json("""{"state": "paid", "title": "Pottery", "message": "Nothing to pay", "detail": "All booked."}""")
        assertThat(PaymentCodec.decodeOffer(paid)?.standing).isEqualTo(PaymentStanding.Paid)
        assertThat(PaymentCodec.decodeOffer(paid.with("state", "\"review\""))?.standing).isEqualTo(PaymentStanding.Review)
        assertThat(PaymentCodec.decodeOffer(paid.with("state", "\"open\""))).isNull()
        assertThat(PaymentCodec.decodeOffer(offer.with("state", "\"paid\""))).isNull()
        assertThat(PaymentCodec.decodeOffer(offer.with("state", "\"done\""))).isNull()
    }

    @Test
    fun `rejects options with an invalid amount, ID or label`() {
        listOf(
            """{"id": "a", "label": "A"}""",
            """{"id": "a", "label": "A", "minor": 1, "min": 1, "max": 2}""",
            """{"id": "a", "label": "A", "min": 1}""",
            """{"id": "a", "label": "A", "min": 2, "max": 1}""",
            """{"id": "a", "label": "A", "minor": 0}""",
            """{"id": "a", "label": "A", "minor": -5}""",
            """{"id": "a", "label": "A", "minor": 1.5}""",
            """{"id": "a", "label": "A", "minor": "100"}""",
            """{"id": "a", "label": "A", "minor": 1000000000000}""",
            """{"id": "", "label": "A", "minor": 1}""",
            """{"id": "a b", "label": "A", "minor": 1}""",
            """{"id": "a", "minor": 1}""",
            """{"id": "a", "label": "A", "minor": 1}, {"id": "a", "label": "B", "minor": 2}""",
        ).forEach { options ->
            assertWithMessage(options).that(PaymentCodec.decodeOffer(offer.with("options", "[$options]"))).isNull()
        }
    }

    @Test
    fun `rejects an offer with disallowed text, an invalid ref or a missing action`() {
        listOf(
            "title" to "\"pay@craft.example\"",
            "message" to "\"See https://craft.example\"",
            "detail" to "\"111.222.333-44\"",
            "notice" to """{"text": "pay@craft.example"}""",
            "warning" to """{"text": "Again", "action": "pay@craft.example"}""",
            "oldest_open" to """{"ref": "../a", "text": "Drawing class fills up first.", "action": "Open"}""",
            "oldest_open" to """{"ref": "drawing", "text": "Drawing class fills up first."}""",
        ).forEach { (key, value) ->
            assertWithMessage("$key: $value").that(PaymentCodec.decodeOffer(offer.with(key, value))).isNull()
        }
    }

    @Test
    fun `decodes every field of a payment code response`() {
        val decoded = checkNotNull(PaymentCodec.decodeCode(code, minor = 50_000))
        assertThat(decoded.code).isEqualTo("00020126580014EXAMPLE")
        assertThat(decoded.minor).isEqualTo(50_000)
        assertThat(decoded.payeeName).isEqualTo("Craft Studio")
        assertThat(decoded.payeeBank).isEqualTo("Example Bank")
        assertThat(decoded.reference).isEqualTo("pottery")
        assertThat(decoded.balance).isEqualTo(PaymentBalance(open = 84_000, after = 34_000))
        assertThat(decoded.showFor).isEqualTo(10.minutes)
        assertThat(decoded.note).isEqualTo("Checked by hand")
    }

    @Test
    fun `redacts the payment code response in toString`() {
        assertThat(PaymentCodec.decodeCode(code, minor = 50_000).toString()).isEqualTo("Issued(redacted)")
    }

    @Test
    fun `rejects a payment code for a different amount`() {
        assertThat(PaymentCodec.decodeCode(code, minor = 50_001)).isNull()
    }

    @Test
    fun `rejects a payment code response with a missing or invalid field`() {
        listOf(
            "code" to "\"\"",
            "code" to "\"000201\\n26\"",
            "code" to "\"000201\\u200b26\"",
            "code" to "\"${"0".repeat(4097)}\"",
            "code" to null,
            "payee" to null,
            "payee" to """{"name": "Craft Studio"}""",
            "payee" to """{"name": "pay@craft.example", "bank": "Example Bank"}""",
            "reference" to null,
            "minor" to null,
            "open" to "\"84000\"",
            "show_for" to null,
            "show_for" to "0",
        ).forEach { (key, value) ->
            assertWithMessage("$key: $value").that(PaymentCodec.decodeCode(code.with(key, value), minor = 50_000)).isNull()
        }
    }

    @Test
    fun `decodes a null balance when the open and after amounts are absent or null`() {
        val whole = code.with("open", null).with("after", null)
        assertThat(checkNotNull(PaymentCodec.decodeCode(whole, minor = 50_000)).balance).isNull()
        assertThat(checkNotNull(PaymentCodec.decodeCode(whole.with("open", "null").with("after", "null"), minor = 50_000)).balance).isNull()
    }

    @Test
    fun `rejects an inconsistent or incomplete balance`() {
        listOf(
            "84000" to null,
            null to "34000",
            "84000" to "34001",
            "84000" to "33999",
            "84000" to "84000",
            "84000" to "\"34000\"",
            "84000" to "34000.0",
            "50000" to "0",
            "50000" to null,
            "40000" to "-10000",
        ).forEach { (open, after) ->
            val answer = code.with("open", open).with("after", after)
            assertWithMessage("open $open, after $after").that(PaymentCodec.decodeCode(answer, minor = 50_000)).isNull()
        }
    }

    @Test
    fun `caps the display time of a payment code at one hour`() {
        assertThat(PaymentCodec.decodeCode(code.with("show_for", "86400"), minor = 50_000)?.showFor).isEqualTo(1.hours)
    }

    @Test
    fun `decodes a changed response only with a valid updated offer`() {
        val change = json("""{"error": "changed", "message": "The amount changed."}""").with("payment", offer.toString())
        val decoded = checkNotNull(PaymentCodec.decodeChange(change))
        assertThat(decoded.message).isEqualTo("The amount changed.")
        assertThat(decoded.offer).isEqualTo(PaymentCodec.decodeOffer(offer))
        assertThat(PaymentCodec.decodeChange(change.with("error", "\"other\""))).isNull()
        assertThat(PaymentCodec.decodeChange(change.with("payment", null))).isNull()
        assertThat(PaymentCodec.decodeChange(change.with("payment", "{}"))).isNull()
    }
}
