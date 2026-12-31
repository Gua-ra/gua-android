/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.payment

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableMap
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Currency
import java.util.Locale

class PaymentSheetTest {
    private val sheet = aSheet()

    @Test
    fun `parses amounts with a point or a comma as the decimal separator`() {
        val amounts = mapOf(
            "10" to 1_000L,
            "10," to 1_000L,
            "10,5" to 1_050L,
            "10.5" to 1_050L,
            "10,50" to 1_050L,
            ",50" to 50L,
            "0" to 0L,
            "1.000" to 100_000L,
            "1,000" to 100_000L,
            "1.000,50" to 100_050L,
            "1,000.50" to 100_050L,
            "1.234.567,89" to 123_456_789L,
            "1000,50" to 100_050L,
            "0010" to 1_000L,
        )
        amounts.forEach { (text, minor) -> assertWithMessage(text).that(sheet.parse(text)).isEqualTo(minor) }
    }

    @Test
    fun `returns null for malformed amounts`() {
        val otherTexts = listOf("", ",", ".", " ", "a", "-1", "1e3", "1 000", "١٠", "99999999999999999999")
        val wrongGroups = listOf("1.00.0", "10,50.5", "1.0000", "1000.000", "12.34.567", ".100.000")
        (otherTexts + wrongGroups).forEach { text -> assertWithMessage(text).that(sheet.parse(text)).isNull() }
    }

    @Test
    fun `treats a separator as a grouping separator in a currency without decimals`() {
        val yen = aSheet(currency = "JPY")
        assertThat(yen.parse("1.000")).isEqualTo(1_000)
        assertThat(yen.parse("10,5")).isNull()
    }

    @Test
    fun `parses a formatted amount back to the same value`() {
        for (minor in listOf(1L, 99L, 100L, 159_000L, 123_456_789L)) {
            assertThat(sheet.parse(sheet.format(minor).removePrefix(sheet.currencySymbol).trim { !it.isDigit() })).isEqualTo(minor)
        }
    }

    @Test
    fun `formats the time with the locale of the sheet`() {
        val epochMillis = LocalDateTime.of(2026, 12, 1, 14, 32).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertThat(sheet.formatTime(epochMillis)).isEqualTo("14:32")
        assertThat(aSheet(locale = "en-US").formatTime(epochMillis)).matches("2:32\\hPM")
    }

    private fun aSheet(locale: String = "pt-BR", currency: String = "BRL") = PaymentSheet(
        locale = Locale.forLanguageTag(locale),
        currency = Currency.getInstance(currency),
        texts = PaymentSheetTexts(PaymentSheetText.entries.associateWith { it.key }.toImmutableMap(), selectedOther = null),
        apps = persistentListOf(),
    )
}
