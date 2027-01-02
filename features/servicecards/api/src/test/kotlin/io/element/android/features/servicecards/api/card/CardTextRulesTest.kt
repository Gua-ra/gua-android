/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.features.servicecards.api.json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class CardTextRulesTest {
    private val cases: JsonObject = json(checkNotNull(javaClass.classLoader?.getResource("card-texts.json")).readText())

    @Test
    fun `rejects every refused sample in the shared fixture`() {
        val refused = texts("refused")
        assertThat(refused).hasSize(34)
        refused.forEachIndexed { index, text ->
            assertWithMessage("refused[$index]").that(CardTextRules.isAllowed(text)).isFalse()
        }
    }

    @Test
    fun `allows every accepted sample in the shared fixture`() {
        val accepted = texts("accepted")
        assertThat(accepted).hasSize(7)
        accepted.forEachIndexed { index, text ->
            assertWithMessage("accepted[$index]").that(CardTextRules.isAllowed(text)).isTrue()
        }
    }

    @Test
    fun `counts digits across punctuation and combining marks and resets the count at a letter`() {
        assertThat(CardTextRules.isAllowed("123456 a 78901")).isTrue()
        assertThat(CardTextRules.isAllowed("123456 / 78901")).isFalse()
        assertThat(CardTextRules.isAllowed("123456\u030178901")).isFalse()
    }

    @Test
    fun `rejects an unpaired surrogate`() {
        assertThat(CardTextRules.isAllowed("Adults \uD83D")).isFalse()
        assertThat(CardTextRules.isAllowed("Adults \uD83D\uDE00")).isTrue()
    }

    @Test
    fun `allows a line break only in a detail with two non-blank lines`() {
        assertThat(CardTextRules.isAllowed("Adults\nChildren")).isFalse()
        assertThat(CardTextRules.isAllowedDetail("Adults\nChildren")).isTrue()
        assertThat(CardTextRules.isAllowedDetail("Adults\nChildren\nWeekend")).isFalse()
        assertThat(CardTextRules.isAllowedDetail("Adults\n")).isFalse()
        assertThat(CardTextRules.isAllowedDetail("Adults\r\nChildren")).isFalse()
    }

    @Test
    fun `rejects a long number split across the lines of a detail`() {
        assertThat(CardTextRules.isAllowedDetail("123456\n78901")).isFalse()
        assertThat(CardTextRules.isAllowedDetail("123456 a\n78901")).isTrue()
    }

    private fun texts(key: String): List<String> = cases.getValue(key).jsonArray.map { it.jsonPrimitive.content }
}
