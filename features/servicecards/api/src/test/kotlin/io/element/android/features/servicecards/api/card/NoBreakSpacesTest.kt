/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

import com.google.common.truth.Truth.assertThat
import io.element.android.features.servicecards.api.json.parseJsonObject
import io.element.android.features.servicecards.api.payment.PaymentCodec
import org.junit.Test

class NoBreakSpacesTest {
    @Test
    fun `keeps a currency symbol and its amount on the same line`() {
        val expectedTexts = mapOf(
            "of R$ 6.000,00 in all" to "of R$\u00A06.000,00 in all",
            "R$ 1,00 and R$ 2,00" to "R$\u00A01,00 and R$\u00A02,00",
            "−R$ 500,00" to "−R$\u00A0500,00",
            "12,50 € on 5 December" to "12,50\u00A0€ on 5 December",
            "R$\u00A01,00" to "R$\u00A01,00",
        )
        for ((text, expectedText) in expectedTexts) assertThat(text.withNoBreakSpaces()).isEqualTo(expectedText)
    }

    @Test
    fun `prevents a line break before a middle dot used as a separator`() {
        assertThat("Pottery class · Adults".withNoBreakSpaces()).isEqualTo("Pottery class\u00A0· Adults")
        assertThat("a·b ·c".withNoBreakSpaces()).isEqualTo("a·b ·c")
    }

    @Test
    fun `applies to the decoded text of cards and payment offers`() {
        val content = checkNotNull(ServiceCardCodec.decodeCard(checkNotNull(parseJsonObject(CARD)))).content
        assertThat(content.note).isEqualTo("R$\u00A01,00 is left")
        assertThat(content.rows.single().text).isEqualTo("R$\u00A02,00")
        assertThat(content.rows.single().detail).isEqualTo("of R$\u00A03,00")
        val offer = checkNotNull(PaymentCodec.decodeOffer(checkNotNull(parseJsonObject("""{"state": "paid", "title": "R$ 4,00 is paid"}"""))))
        assertThat(offer.title).isEqualTo("R$\u00A04,00 is paid")
    }

    private companion object {
        const val CARD = """{
            "v": 1, "service": "https://craft.example.org", "replaces": "body", "title": "Pottery", "note": "R$ 1,00 is left",
            "rows": [{"label": "Adults", "text": "R$ 2,00", "detail": "of R$ 3,00"}]
        }"""
    }
}
