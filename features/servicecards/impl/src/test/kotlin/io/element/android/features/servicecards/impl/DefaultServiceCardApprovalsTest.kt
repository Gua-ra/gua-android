/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.card.approvalEntries
import io.element.android.features.servicecards.test.aServiceCardSource
import io.element.android.features.servicecards.test.aServiceOrigin
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.UserId
import org.junit.Test

class DefaultServiceCardApprovalsTest {
    private val source = aServiceCardSource()
    private val otherRoom = source.copy(roomId = RoomId("!other:example.org"))
    private val otherSender = source.copy(sender = UserId("@other:example.org"))
    private val otherService = source.copy(service = aServiceOrigin("https://other.example.org"))

    @Test
    fun `an empty allowlist approves no source and disables the feature`() {
        val approvals = approvals("")
        assertThat(approvals.isEmpty).isTrue()
        assertThat(approvals.isApproved(source)).isFalse()
    }

    @Test
    fun `a room-specific entry approves only the exact sender, service and room`() {
        val approvals = approvals(source.approvalEntries().first())
        assertThat(approvals.isEmpty).isFalse()
        assertThat(approvals.isApproved(source)).isTrue()
        listOf(otherRoom, otherSender, otherService).forEach { assertThat(approvals.isApproved(it)).isFalse() }
    }

    @Test
    fun `a wildcard entry approves the sender and service in every room`() {
        val approvals = approvals(source.approvalEntries().last())
        assertThat(approvals.isApproved(source)).isTrue()
        assertThat(approvals.isApproved(otherRoom)).isTrue()
        listOf(otherSender, otherService).forEach { assertThat(approvals.isApproved(it)).isFalse() }
    }

    @Test
    fun `comma-separated entries can be surrounded by whitespace`() {
        val approvals = approvals(" ${otherSender.approvalEntries().first()} ,\n${source.approvalEntries().first()},")
        assertThat(approvals.isApproved(source)).isTrue()
        assertThat(approvals.isApproved(otherSender)).isTrue()
    }

    @Test
    fun `entries without a valid lower-case hash are ignored`() {
        val entry = source.approvalEntries().first()
        listOf(entry.uppercase(), entry.dropLast(1), entry + "0", "*", "@craft:example.org", " , ,").forEach { list ->
            assertThat(approvals(list).isEmpty).isTrue()
        }
    }

    @Test
    fun `an entry can specify the service locale`() {
        val entry = source.approvalEntries().first()
        mapOf(
            "pt-BR" to ServiceLocale.BrazilianPortuguese,
            "en" to ServiceLocale.English,
            "es" to ServiceLocale.Spanish,
            "fr" to ServiceLocale.French,
        ).forEach { (suffix, locale) ->
            val approvals = approvals("$entry:$suffix")
            assertThat(approvals.isApproved(source)).isTrue()
            assertThat(approvals.locale(source)).isEqualTo(locale)
        }
        assertThat(approvals(entry).locale(source)).isNull()
    }

    @Test
    fun `an entry with an unsupported language approves the source without a locale`() {
        val entry = source.approvalEntries().first()
        listOf("de", "pt", "pt-PT", "", "pt-BR:fr", "x").forEach { suffix ->
            val approvals = approvals("$entry:$suffix")
            assertThat(approvals.isApproved(source)).isTrue()
            assertThat(approvals.locale(source)).isNull()
        }
    }

    @Test
    fun `the locale of a room-specific entry takes precedence over that of a wildcard entry`() {
        val (room, anyRoom) = source.approvalEntries()
        approvals("$anyRoom:fr, $room:pt-BR").let {
            assertThat(it.locale(source)).isEqualTo(ServiceLocale.BrazilianPortuguese)
            assertThat(it.locale(otherRoom)).isEqualTo(ServiceLocale.French)
        }
        assertThat(approvals("$anyRoom:fr, $room").locale(source)).isEqualTo(ServiceLocale.French)
    }

    @Test
    fun `a language without a valid hash is ignored`() {
        val entry = source.approvalEntries().first()
        listOf("pt-BR", ":pt-BR", "${entry.uppercase()}:pt-BR").forEach { list ->
            assertThat(approvals(list).isEmpty).isTrue()
        }
    }

    @Test
    fun `language tags resolve to the supported service locales`() {
        mapOf(
            "en" to ServiceLocale.English,
            "en-GB" to ServiceLocale.English,
            "en_US" to ServiceLocale.English,
            "es-MX" to ServiceLocale.Spanish,
            "fr-CA" to ServiceLocale.French,
            "pt-BR" to ServiceLocale.BrazilianPortuguese,
            "pt_BR" to ServiceLocale.BrazilianPortuguese,
            "PT-br" to ServiceLocale.BrazilianPortuguese,
        ).forEach { (tag, locale) -> assertThat(ServiceLocale.parse(tag)).isEqualTo(locale) }
        listOf("pt", "pt-PT", "de", "", "-", "zh-Hans").forEach { tag -> assertThat(ServiceLocale.parse(tag)).isNull() }
    }

    private fun approvals(list: String) = DefaultServiceCardApprovals(ServiceCardsConfig.parse(list))
}
