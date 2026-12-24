/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.payment

import io.element.android.features.servicecards.api.json.InvalidFieldException
import io.element.android.features.servicecards.api.json.StrictFields
import io.element.android.features.servicecards.api.json.readStrictly
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Currency
import java.util.Locale

/**
 * Reads the texts and apps of the payment sheet. A [PaymentSheetText] that is missing, or an app that could open anything but a listed
 * package, refuses the whole sheet. Only a logo or a colour that cannot be used is left out.
 */
object PaymentSheetCodec {
    private const val VERSION = 1L
    private const val MAX_TEXT = 240
    private const val MAX_APPS = 8
    private const val MAX_TARGETS = 2
    private const val MAX_PACKAGES = 3
    private const val MAX_PACKAGE_NAME = 255
    private const val OPAQUE = 0xFF000000.toInt()
    private const val SELECTED_OTHER = "selected_other"
    private val ID = Regex("[A-Za-z0-9._-]{1,64}")
    private val COLOUR = Regex("#[0-9A-Fa-f]{6}")
    private val PACKAGE_NAME = Regex("""[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+""")

    fun decode(answer: JsonObject): PaymentSheet? = answer.readStrictly {
        whole("v", VERSION..VERSION)
        val apps = fieldsList("apps", MAX_APPS).map { app -> app.toApp() }
        val texts = fields("texts")
        // The ids of targets name the app that was opened last, so they are unique in the whole sheet.
        requireDistinct(apps.map { it.id })
        requireDistinct(apps.flatMap { app -> app.targets.map { it.id } })
        PaymentSheet(
            locale = locale(string("locale")),
            currency = currency(string("currency")),
            texts = PaymentSheetTexts(
                values = PaymentSheetText.entries.associateWith { texts.freeText(it.key, MAX_TEXT) }.toImmutableMap(),
                // Unlike optionalFreeText, this refuses a blank one.
                selectedOther = texts.optionalString(SELECTED_OTHER)?.let { texts.freeText(SELECTED_OTHER, MAX_TEXT) },
            ),
            apps = apps.toImmutableList(),
        )
    }

    private fun StrictFields.toApp(): PaymentApp {
        val targets = fieldsList("targets", MAX_TARGETS).map { target -> target.toTarget() }
        if (targets.isEmpty()) throw InvalidFieldException("targets")
        return PaymentApp(
            id = id(),
            name = freeText("name", MAX_TEXT),
            logo = optionalString("logo")?.let(PngLogo::fromBase64),
            darkLogo = optionalString("logo_dark")?.let(PngLogo::fromBase64),
            background = optionalString("background")?.takeIf(COLOUR::matches)?.let { OPAQUE or it.drop(1).toInt(radix = 16) },
            failedText = freeText("failed_android", MAX_TEXT),
            missingText = freeText("missing", MAX_TEXT),
            choice = if (targets.size > 1) fields("choose").toChoice() else null,
            targets = targets.toImmutableList(),
        )
    }

    private fun StrictFields.toChoice() = PaymentAppChoice(
        title = freeText("title", MAX_TEXT),
        message = freeText("message_android", MAX_TEXT),
        switchText = freeText("switch", MAX_TEXT),
    )

    // The links for iOS are not read at all, so no web address can reach a view here.
    private fun StrictFields.toTarget() = PaymentTarget(
        id = id(),
        name = freeText("name", MAX_TEXT),
        detail = optionalFreeText("detail", MAX_TEXT),
        packageNames = list("android_packages", MAX_PACKAGES).map { element ->
            (element as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(::isPackageName) ?: throw InvalidFieldException("android_packages")
        }.toImmutableList(),
        playStoreId = optionalString("play_store")?.let { id -> id.takeIf(::isPackageName) ?: throw InvalidFieldException("play_store") },
    )

    private fun StrictFields.id(): String = string("id").takeIf(ID::matches) ?: throw InvalidFieldException("id")

    private fun isPackageName(value: String): Boolean = value.length <= MAX_PACKAGE_NAME && PACKAGE_NAME.matches(value)

    private fun requireDistinct(ids: List<String>) {
        if (ids.distinct().size != ids.size) throw InvalidFieldException("id")
    }

    private fun locale(tag: String): Locale = Locale.forLanguageTag(tag).takeIf { it.language.isNotEmpty() } ?: throw InvalidFieldException("locale")

    private fun currency(code: String): Currency {
        val currency = try {
            Currency.getInstance(code)
        } catch (_: IllegalArgumentException) {
            null
        }
        // Codes that are not money, such as XXX, have no minor unit.
        return currency?.takeIf { it.defaultFractionDigits >= 0 } ?: throw InvalidFieldException("currency")
    }
}
