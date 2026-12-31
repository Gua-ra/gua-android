/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.payment

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.features.servicecards.api.json
import io.element.android.features.servicecards.api.with
import io.element.android.features.servicecards.api.withIn
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.io.encoding.Base64

class PaymentSheetCodecTest {
    private val target = json(
        """
        {
          "id": "app1a", "name": "Example Bank", "detail": "Personal account",
          "android_packages": ["org.example.bank", "org.example.bank.lite"], "ios_links": ["https://example.org/open/"],
          "app_store": "123456789", "play_store": "org.example.bank"
        }
        """.trimIndent()
    )

    private val app = json(
        """
        {
          "id": "app1", "name": "Example Bank", "logo": "${png(width = 24, height = 24)}", "background": "#0A1B2C",
          "failed_ios": "Not opened", "failed_android": "Did not open", "missing": "Not on this phone"
        }
        """.trimIndent()
    ).with("targets", "[$target]")

    private val choice = """{"title": "Which app?", "message_ios": "Pick", "message_android": "Pick the one you use", "switch": "Change"}"""

    private val texts = JsonObject(PaymentSheetText.entries.associate { it.key to JsonPrimitive("Text ${it.key} ${it.placeholder.orEmpty()}") })

    private val sheet = json("""{"v": 1, "locale": "pt-BR", "currency": "BRL"}""").with("texts", texts.toString()).with("apps", "[$app]")

    @Test
    fun `decodes every string and app of a sheet`() {
        val decoded = checkNotNull(PaymentSheetCodec.decode(sheet))
        PaymentSheetText.entries.forEach { text -> assertThat(decoded.texts[text]).startsWith("Text ${text.key}") }
        val decodedApp = decoded.apps.single()
        assertThat(decodedApp.id).isEqualTo("app1")
        assertThat(decodedApp.name).isEqualTo("Example Bank")
        assertThat(decodedApp.logo).isNotNull()
        assertThat(decodedApp.darkLogo).isNull()
        assertThat(decodedApp.background).isEqualTo(0xFF0A1B2C.toInt())
        assertThat(decodedApp.failedText).isEqualTo("Did not open")
        assertThat(decodedApp.missingText).isEqualTo("Not on this phone")
        assertThat(decodedApp.choice).isNull()
        val decodedTarget = decodedApp.targets.single()
        assertThat(decodedTarget.packageNames).containsExactly("org.example.bank", "org.example.bank.lite").inOrder()
        assertThat(decodedTarget.playStoreId).isEqualTo("org.example.bank")
        assertThat(decodedTarget.detail).isEqualTo("Personal account")
    }

    @Test
    fun `rejects a sheet with a missing required string`() {
        PaymentSheetText.entries.forEach { text ->
            assertWithMessage(text.key).that(PaymentSheetCodec.decode(sheet.withIn("texts", text.key, null))).isNull()
        }
    }

    @Test
    fun `accepts a missing selected_other string but rejects an invalid one`() {
        fun decodeWith(selectedOther: String?) = PaymentSheetCodec.decode(sheet.withIn("texts", "selected_other", selectedOther))
        for (missing in listOf(null, "null")) {
            assertThat(checkNotNull(decodeWith(missing)).texts.selectedOther).isNull()
        }
        assertThat(decodeWith("\"You chose another amount.\"")?.texts?.selectedOther).isEqualTo("You chose another amount.")
        for (invalid in listOf("\"\"", "\" \"", "1", "\"${"a".repeat(241)}\"")) {
            assertWithMessage(invalid).that(decodeWith(invalid)).isNull()
        }
    }

    @Test
    fun `maps the balance strings to their JSON keys`() {
        val keys = listOf(PaymentSheetText.BalanceLabel, PaymentSheetText.AfterLabel, PaymentSheetText.AfterNote).map { it.key }
        assertThat(keys).containsExactly("balance_label", "after_label", "after_note").inOrder()
        assertThat(PaymentSheetText.entries.map { it.key }).doesNotContain("open_label")
    }

    @Test
    fun `rejects a string that is blank, of the wrong type or longer than 240 characters`() {
        assertThat(PaymentSheetCodec.decode(sheet.withIn("texts", "copy", "\"${"a".repeat(240)}\""))).isNotNull()
        assertThat(PaymentSheetCodec.decode(sheet.withIn("texts", "copy", "\"${"a".repeat(241)}\""))).isNull()
        assertThat(PaymentSheetCodec.decode(sheet.withIn("texts", "copy", "\" \""))).isNull()
        assertThat(PaymentSheetCodec.decode(sheet.withIn("texts", "copy", "1"))).isNull()
    }

    @Test
    fun `substitutes a value only in strings that define a placeholder`() {
        val decoded = checkNotNull(PaymentSheetCodec.decode(sheet.withIn("texts", "changed", "\"It was {amount}. Look again.\"")))
        assertThat(decoded.texts.with(PaymentSheetText.Changed, "R$ 5")).isEqualTo("It was R$ 5. Look again.")
        assertThat(decoded.texts.with(PaymentSheetText.Copy, "R$ 5")).isEqualTo(decoded.texts[PaymentSheetText.Copy])
    }

    @Test
    fun `formats amounts with the locale and currency of the sheet`() {
        val brazilian = checkNotNull(PaymentSheetCodec.decode(sheet))
        assertThat(brazilian.format(minor = 280_000).replace('\u00a0', ' ')).isEqualTo("R$ 2.800,00")
        val yen = checkNotNull(PaymentSheetCodec.decode(sheet.with("locale", "\"en-US\"").with("currency", "\"JPY\"")))
        assertThat(yen.format(minor = 280_000)).isEqualTo("¥280,000")
    }

    @Test
    fun `rejects an unsupported version, locale or currency`() {
        listOf(
            "v" to "2",
            "locale" to "\"\"",
            "locale" to "\"!\"",
            "currency" to "\"REAL\"",
            "currency" to "\"XXX\"",
            "currency" to "\"brl\"",
        ).forEach { (key, value) ->
            assertWithMessage("$key: $value").that(PaymentSheetCodec.decode(sheet.with(key, value))).isNull()
        }
    }

    @Test
    fun `rejects invalid package names and Play Store IDs`() {
        listOf(
            "https://example.org/open/",
            "bank",
            "org..bank",
            ".org.bank",
            "org.example.bank ",
            "org.example.1bank",
            "org.example.bank/other",
            "org.example.bank&referrer=x",
            "org.example.bänk",
            "org." + "a".repeat(252),
        ).forEach { name ->
            assertWithMessage(name).that(decodeTarget(target.with("android_packages", "[\"$name\"]"))).isNull()
            assertWithMessage(name).that(decodeTarget(target.with("play_store", "\"$name\""))).isNull()
        }
        assertThat(decodeTarget(target.with("android_packages", "[1]"))).isNull()
        assertThat(decodeTarget(target.with("android_packages", """["a.a", "a.b", "a.c", "a.d"]"""))).isNull()
    }

    @Test
    fun `accepts a target without Android packages or a Play Store ID`() {
        val decoded = decodeTarget(target.with("android_packages", null).with("play_store", null).with("detail", null))?.apps?.single()?.targets?.single()
        assertThat(decoded?.packageNames).isEmpty()
        assertThat(decoded?.playStoreId).isNull()
        assertThat(decoded?.detail).isNull()
    }

    @Test
    fun `requires one or two targets, and choice strings when there are two`() {
        val two = app.with("targets", "[$target, ${target.with("id", "\"app1b\"")}]")
        assertThat(decodeApp(two)).isNull()
        val choiceRead = decodeApp(two.with("choose", choice))?.apps?.single()?.choice
        assertThat(choiceRead).isEqualTo(PaymentAppChoice(title = "Which app?", message = "Pick the one you use", switchText = "Change"))
        assertThat(decodeApp(app.with("targets", "[$target, ${target.with("id", "\"b\"")}, ${target.with("id", "\"c\"")}]").with("choose", choice))).isNull()
        assertThat(decodeApp(app.with("targets", "[]"))).isNull()
        assertThat(decodeApp(app.with("targets", null))).isNull()
    }

    @Test
    fun `accepts up to eight apps with unique app and target IDs`() {
        fun apps(count: Int) = List(count) { index ->
            app.with("id", "\"app$index\"").with("targets", "[${target.with("id", "\"target$index\"")}]")
        }
        assertThat(PaymentSheetCodec.decode(sheet.with("apps", apps(8).toString()))?.apps).hasSize(8)
        assertThat(PaymentSheetCodec.decode(sheet.with("apps", apps(9).toString()))).isNull()
        assertThat(PaymentSheetCodec.decode(sheet.with("apps", "[$app, $app]"))).isNull()
        assertThat(PaymentSheetCodec.decode(sheet.with("apps", "[$app, ${app.with("id", "\"app2\"")}]"))).isNull()
    }

    @Test
    fun `ignores an invalid logo or background colour`() {
        val decoded = decodeApp(app.with("logo", "\"!\"").with("logo_dark", "\"${png(24, 24)}\"").with("background", "\"red\""))?.apps?.single()
        assertThat(decoded?.logo).isNull()
        assertThat(decoded?.darkLogo).isNotNull()
        assertThat(decoded?.background).isNull()
    }

    @Test
    fun `accepts only PNG logos within the size limits`() {
        assertThat(PngLogo.fromBase64(png(1024, 1024))?.toByteArray()).hasLength(24)
        assertThat(PngLogo.fromBase64(png(1, 1, size = 40 * 1024))).isNotNull()
        listOf(
            png(1025, 1),
            png(1, 1025),
            png(0, 1),
            png(1, -1),
            png(1, 1, size = 40 * 1024 + 1),
            png(1, 1, size = 23),
            png(1, 1).drop(4),
            Base64.encode("<svg xmlns='http://www.w3.org/2000/svg'/>".toByteArray()),
            "https://example.org/logo.png",
            "",
        ).forEachIndexed { index, logo ->
            assertWithMessage("logo $index").that(PngLogo.fromBase64(logo)).isNull()
        }
    }

    private fun decodeApp(app: JsonObject): PaymentSheet? = PaymentSheetCodec.decode(sheet.with("apps", JsonArray(listOf(app)).toString()))

    private fun decodeTarget(target: JsonObject): PaymentSheet? = decodeApp(app.with("targets", "[$target]"))

    /** The PNG signature and header, the only part that [PngLogo] validates. */
    private fun png(width: Int, height: Int, size: Int = 24): String {
        val header = ByteBuffer.allocate(maxOf(size, 24))
            .put(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
            .putInt(13)
            .put("IHDR".toByteArray())
            .putInt(width)
            .putInt(height)
            .array()
        return Base64.encode(header.copyOf(size))
    }
}
