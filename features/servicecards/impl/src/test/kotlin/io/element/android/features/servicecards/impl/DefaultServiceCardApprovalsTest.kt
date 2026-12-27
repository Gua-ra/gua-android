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
    fun `an empty list approves nothing and turns the feature off`() {
        val approvals = approvals("")
        assertThat(approvals.isEmpty).isTrue()
        assertThat(approvals.isApproved(source)).isFalse()
    }

    @Test
    fun `an entry approves one sender, service and room together`() {
        val approvals = approvals(source.approvalEntries().first())
        assertThat(approvals.isEmpty).isFalse()
        assertThat(approvals.isApproved(source)).isTrue()
        listOf(otherRoom, otherSender, otherService).forEach { assertThat(approvals.isApproved(it)).isFalse() }
    }

    @Test
    fun `the entry for any room still fixes the sender and the service`() {
        val approvals = approvals(source.approvalEntries().last())
        assertThat(approvals.isApproved(source)).isTrue()
        assertThat(approvals.isApproved(otherRoom)).isTrue()
        listOf(otherSender, otherService).forEach { assertThat(approvals.isApproved(it)).isFalse() }
    }

    @Test
    fun `a list may hold more than one entry, with spaces`() {
        val approvals = approvals(" ${otherSender.approvalEntries().first()} ,\n${source.approvalEntries().first()},")
        assertThat(approvals.isApproved(source)).isTrue()
        assertThat(approvals.isApproved(otherSender)).isTrue()
    }

    @Test
    fun `anything that is not a lower-case hash is left out`() {
        val entry = source.approvalEntries().first()
        listOf(entry.uppercase(), entry.dropLast(1), entry + "0", "*", "@craft:example.org", " , ,").forEach { list ->
            assertThat(approvals(list).isEmpty).isTrue()
        }
    }

    @Test
    fun `an entry may name the language of its cards`() {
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

    /** A connection is never lost because of the language: the card is still approved, in the app language. */
    @Test
    fun `a language the app does not ship still approves`() {
        val entry = source.approvalEntries().first()
        listOf("de", "pt", "pt-PT", "", "pt-BR:fr", "x").forEach { suffix ->
            val approvals = approvals("$entry:$suffix")
            assertThat(approvals.isApproved(source)).isTrue()
            assertThat(approvals.locale(source)).isNull()
        }
    }

    @Test
    fun `the entry of the room comes before the one of every room`() {
        val (room, anyRoom) = source.approvalEntries()
        approvals("$anyRoom:fr, $room:pt-BR").let {
            assertThat(it.locale(source)).isEqualTo(ServiceLocale.BrazilianPortuguese)
            assertThat(it.locale(otherRoom)).isEqualTo(ServiceLocale.French)
        }
        assertThat(approvals("$anyRoom:fr, $room").locale(source)).isEqualTo(ServiceLocale.French)
    }

    @Test
    fun `a language approves nothing without a hash`() {
        val entry = source.approvalEntries().first()
        listOf("pt-BR", ":pt-BR", "${entry.uppercase()}:pt-BR").forEach { list ->
            assertThat(approvals(list).isEmpty).isTrue()
        }
    }

    @Test
    fun `the languages the app ships`() {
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
