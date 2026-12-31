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
import io.element.android.features.servicecards.api.nested
import io.element.android.features.servicecards.api.with
import io.element.android.features.servicecards.api.withIn
import kotlinx.collections.immutable.persistentListOf
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

class ServiceCardCodecTest {
    private val card = json(
        """
        {
          "v": 1, "service": "https://craft.example.org", "ref": "pottery", "replaces": "body",
          "eyebrow": {"icon": "bell", "text": "News"},
          "title": "Pottery", "caption": "Adults and children",
          "value": {"label": "To pay", "prefix": "R$", "text": "1,500.00", "detail": "of 2,800.00"},
          "status": {"tone": "attention", "text": "Closing soon", "icon": "info"},
          "progress": 46, "progress_text": "46% paid",
          "rows": [
            {"label": "Adults", "text": "840.00", "detail": "of 1,800.00\nAges 13 and up", "tone": "positive", "separated": true},
            {"label": "Children", "text": "660.00"}
          ],
          "note": "Values from today", "pay": "https://craft.example.org/pay"
        }
        """.trimIndent()
    )

    private val live = json(
        """
        {
          "v": 1, "as_of": 1765800000000, "refresh_after": 60, "pay": "sheet",
          "title": "Pottery", "value": {"label": "To pay", "text": "1,500.00"}, "rows": []
        }
        """.trimIndent()
    )

    @Test
    fun `decodes every field of a card`() {
        assertThat(ServiceCardCodec.decodeCard(card)).isEqualTo(
            ServiceCard(
                service = checkNotNull(ServiceOrigin.parse("https://craft.example.org")),
                ref = "pottery",
                replaces = CardReplaces.Body,
                eyebrow = CardEyebrow(icon = CardIcon.Bell, text = "News"),
                content = CardContent(
                    title = "Pottery",
                    caption = "Adults and children",
                    value = CardValue(label = "To pay", prefix = "R$", text = "1,500.00", detail = "of 2,800.00"),
                    status = CardStatus(tone = CardTone.Attention, text = "Closing soon", icon = CardIcon.Info),
                    progress = 46,
                    progressText = "46% paid",
                    rows = persistentListOf(
                        CardRow("Adults", "840.00", "of 1,800.00\nAges 13 and up", CardTone.Positive, isSeparated = true),
                        CardRow("Children", "660.00", null, CardTone.Neutral, isSeparated = false),
                    ),
                    note = "Values from today",
                ),
                payUrl = "https://craft.example.org/pay",
            )
        )
    }

    @Test
    fun `requires only the version, service, replaces and title fields`() {
        val smallest = json("""{"v": 1, "service": "https://craft.example.org", "replaces": "quote", "title": "Pottery"}""")
        val decoded = checkNotNull(ServiceCardCodec.decodeCard(smallest))
        assertThat(decoded.replaces).isEqualTo(CardReplaces.Quote)
        assertThat(decoded.content.rows).isEmpty()
        smallest.keys.forEach { key ->
            assertWithMessage(key).that(ServiceCardCodec.decodeCard(smallest.with(key, null))).isNull()
            assertWithMessage(key).that(ServiceCardCodec.decodeCard(smallest.with(key, "null"))).isNull()
        }
    }

    @Test
    fun `treats null fields as absent`() {
        val decoded = ServiceCardCodec.decodeCard(card.with("ref", "null").with("rows", "null").with("progress", "null").with("status", "null"))
        assertThat(decoded?.ref).isNull()
        assertThat(decoded?.content?.rows).isEmpty()
        assertThat(decoded?.content?.progress).isNull()
        assertThat(decoded?.content?.status).isNull()
    }

    @Test
    fun `ignores unknown fields, tones and icons`() {
        val decoded = ServiceCardCodec.decodeCard(
            card.with("new_field", """{"any": ["https://other.example.org"]}""")
                .withIn("status", "tone", "\"urgent\"")
                .withIn("status", "icon", "\"star\"")
        )
        assertThat(decoded?.content?.status).isEqualTo(CardStatus(tone = CardTone.Neutral, text = "Closing soon", icon = null))
    }

    @Test
    fun `rejects a card when a field has an invalid type or value`() {
        listOf(
            "v" to "2",
            "v" to "\"1\"",
            "v" to "1.0",
            "v" to "true",
            "service" to "\"https://craft.example.org/\"",
            "service" to "{}",
            "replaces" to "\"all\"",
            "ref" to "11",
            "title" to "11",
            "title" to "[\"Pottery\"]",
            "title" to "\"  \"",
            "caption" to "false",
            "eyebrow" to "\"News\"",
            "eyebrow" to """{"icon": "bell"}""",
            "value" to """{"text": "1"}""",
            "value" to """{"label": "To pay"}""",
            "value" to "[]",
            "status" to """{"text": "Closing soon"}""",
            "status" to """{"tone": "attention"}""",
            "status" to """{"tone": 1, "text": "Closing soon"}""",
            "rows" to "{}",
            "rows" to "[1]",
            "rows" to """[{"label": "Adults"}]""",
            "rows" to """[{"label": "Adults", "text": "1", "separated": "true"}]""",
            "rows" to """[{"label": "Adults", "text": "1", "separated": 1}]""",
            "pay" to "true",
        ).forEach { (key, value) ->
            assertWithMessage("$key: $value").that(ServiceCardCodec.decodeCard(card.with(key, value))).isNull()
        }
    }

    @Test
    fun `accepts only integer progress from 0 to 99`() {
        listOf("0" to 0, "99" to 99).forEach { (value, expected) ->
            assertThat(ServiceCardCodec.decodeCard(card.with("progress", value))?.content?.progress).isEqualTo(expected)
        }
        listOf("-1", "100", "4.5", "1e1", "\"44\"", "99999999999999999999999").forEach { value ->
            assertWithMessage(value).that(ServiceCardCodec.decodeCard(card.with("progress", value))).isNull()
        }
    }

    @Test
    fun `enforces text length limits in code points`() {
        listOf(
            60 to { text: String -> card.with("title", text) },
            120 to { text: String -> card.with("caption", text) },
            120 to { text: String -> card.with("note", text) },
            120 to { text: String -> card.with("progress_text", text) },
            120 to { text: String -> card.withIn("eyebrow", "text", text) },
            40 to { text: String -> card.withIn("value", "label", text) },
            120 to { text: String -> card.withIn("value", "prefix", text) },
            24 to { text: String -> card.withIn("value", "text", text) },
            120 to { text: String -> card.withIn("value", "detail", text) },
            120 to { text: String -> card.withIn("status", "text", text) },
            40 to { text: String -> card.with("rows", """[{"label": $text, "text": "1"}]""") },
            24 to { text: String -> card.with("rows", """[{"label": "Adults", "text": $text}]""") },
            120 to { text: String -> card.with("rows", """[{"label": "Adults", "text": "1", "detail": $text}]""") },
        ).forEachIndexed { index, (limit, change) ->
            // One code point, two UTF-16 code units.
            val longest = "\uD83D\uDE00".repeat(limit)
            assertWithMessage("field $index").that(ServiceCardCodec.decodeCard(change("\"$longest\""))).isNotNull()
            assertWithMessage("field $index").that(ServiceCardCodec.decodeCard(change("\"${longest}a\""))).isNull()
        }
    }

    @Test
    fun `applies the content rules to every text field`() {
        val refused = "\"pay@craft.example\""
        listOf(
            card.with("title", refused),
            card.with("caption", refused),
            card.with("note", refused),
            card.with("progress_text", refused),
            card.withIn("eyebrow", "text", refused),
            card.withIn("value", "label", refused),
            card.withIn("value", "prefix", refused),
            card.withIn("value", "text", refused),
            card.withIn("value", "detail", refused),
            card.withIn("status", "text", refused),
            card.with("rows", """[{"label": $refused, "text": "1"}]"""),
            card.with("rows", """[{"label": "Adults", "text": $refused}]"""),
            card.with("rows", """[{"label": "Adults", "text": "1", "detail": $refused}]"""),
        ).forEachIndexed { index, changed ->
            assertWithMessage("field $index").that(ServiceCardCodec.decodeCard(changed)).isNull()
        }
    }

    @Test
    fun `accepts a ref only if it is a valid path segment and meets the content rules`() {
        listOf("a", "pottery", "A.b_c-9", "x".repeat(64)).forEach { ref ->
            assertWithMessage(ref).that(ServiceCardCodec.decodeCard(card.with("ref", "\"$ref\""))?.ref).isEqualTo(ref)
        }
        listOf("", ".", "..", "a/b", "../a", "a b", "a%2Fb", "x".repeat(65), "11122233344", "123e4567-e89b-12d3-a456-426614174000").forEach { ref ->
            assertWithMessage(ref).that(ServiceCardCodec.decodeCard(card.with("ref", "\"$ref\""))).isNull()
        }
    }

    @Test
    fun `limits a card to six rows and 8 KiB`() {
        val row = """{"label": "Adults", "text": "1"}"""
        assertThat(ServiceCardCodec.decodeCard(card.with("rows", List(6) { row }.toString()))?.content?.rows).hasSize(6)
        assertThat(ServiceCardCodec.decodeCard(card.with("rows", List(7) { row }.toString()))).isNull()
        // The limit applies to the UTF-8 byte length and includes unknown fields.
        val rest = card.with("extra", "\"\"").toString().toByteArray().size
        assertThat(ServiceCardCodec.decodeCard(card.with("extra", "\"${"a".repeat(8192 - rest)}\""))).isNotNull()
        assertThat(ServiceCardCodec.decodeCard(card.with("extra", "\"${"a".repeat(8193 - rest)}\""))).isNull()
        assertThat(ServiceCardCodec.decodeCard(card.with("extra", "\"${"é".repeat((8192 - rest) / 2 + 1)}\""))).isNull()
    }

    @Test
    fun `rejects deeply nested content before serializing it`() {
        assertThat(ServiceCardCodec.decodeCard(JsonObject(card + ("extra" to nested(levels = 100_000))))).isNull()
    }

    @Test
    fun `rejects a card that is not a JSON object`() {
        listOf(null, JsonPrimitive("card"), JsonPrimitive(1), nested(levels = 1)).forEach { element ->
            assertThat(ServiceCardCodec.decodeCard(element)).isNull()
        }
    }

    @Test
    fun `decodes a live response and applies the content rules to it`() {
        val decoded = checkNotNull(ServiceCardCodec.decodeLiveCard(live))
        assertThat(decoded.asOf).isEqualTo(1_765_800_000_000)
        assertThat(decoded.refreshAfter).isEqualTo(1.minutes)
        assertThat(decoded.payMode).isEqualTo(PayMode.Sheet)
        assertThat(decoded.content.value).isEqualTo(CardValue(label = "To pay", prefix = null, text = "1,500.00", detail = null))
        assertThat(ServiceCardCodec.decodeLiveCard(live.with("title", "\"See https://craft.example\""))).isNull()
        assertThat(ServiceCardCodec.decodeLiveCard(live.with("rows", """[{"label": "Adults", "text": "111.222.333-44"}]"""))).isNull()
    }

    @Test
    fun `validates the pay mode, timestamp and refresh interval of live responses`() {
        assertThat(ServiceCardCodec.decodeLiveCard(live.with("pay", "\"portal\""))?.payMode).isEqualTo(PayMode.Portal)
        assertThat(ServiceCardCodec.decodeLiveCard(live.with("pay", "\"none\""))?.payMode).isEqualTo(PayMode.None)
        assertThat(ServiceCardCodec.decodeLiveCard(live.with("refresh_after", "0"))?.refreshAfter).isEqualTo(Duration.ZERO)
        listOf(
            "v" to "2",
            "v" to null,
            "pay" to "\"https://craft.example.org/pay\"",
            "pay" to null,
            "as_of" to "0",
            "as_of" to "\"1765800000000\"",
            "as_of" to null,
            "refresh_after" to "-1",
            "refresh_after" to "86401",
            "refresh_after" to null,
            "title" to null,
        ).forEach { (key, value) ->
            assertWithMessage("$key: $value").that(ServiceCardCodec.decodeLiveCard(live.with(key, value))).isNull()
        }
    }
}
