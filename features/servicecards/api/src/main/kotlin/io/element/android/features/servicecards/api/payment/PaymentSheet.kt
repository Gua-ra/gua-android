/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.payment

import androidx.compose.runtime.Immutable
import io.element.android.features.servicecards.api.card.ServiceLocale
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale

/** Every text and app of the payment sheet. The service supplies them for one opening of the sheet, and they are kept in memory only. */
@Immutable
data class PaymentSheet(
    val locale: Locale,
    val currency: Currency,
    val texts: PaymentSheetTexts,
    val apps: ImmutableList<PaymentApp>,
) {
    fun format(minor: Long): String {
        val format = NumberFormat.getCurrencyInstance(locale)
        format.currency = currency
        // Setting the currency keeps the fraction digits of the locale's own one.
        format.minimumFractionDigits = currency.defaultFractionDigits
        format.maximumFractionDigits = currency.defaultFractionDigits
        return format.format(minor.toBigDecimal().movePointLeft(currency.defaultFractionDigits))
    }

    /** The currency sign, as [format] writes it. */
    val currencySymbol: String get() = currency.getSymbol(locale)

    /**
     * Reads a typed amount. The keyboard follows the phone and the sheet its own locale, so a point and a comma mean the same: the last
     * one starts the decimals when few enough digits follow it, and every other one groups by thousands. Null for anything else.
     */
    fun parse(text: String): Long? {
        val parts = text.split('.', ',')
        if (parts.any { part -> part.any { it !in '0'..'9' } }) return null
        val hasDecimals = parts.size > 1 && parts.last().length <= currency.defaultFractionDigits
        val decimals = if (hasDecimals) parts.last() else ""
        val groups = if (hasDecimals) parts.dropLast(1) else parts
        if (groups.size > 1 && (groups.first().length !in 1..GROUP_SIZE || groups.drop(1).any { it.length != GROUP_SIZE })) return null
        if (groups.all { it.isEmpty() } && decimals.isEmpty()) return null
        return (groups.joinToString("") + decimals.padEnd(currency.defaultFractionDigits, '0')).toLongOrNull()
    }

    /** The same sheet, with amounts and times written in [serviceLocale] when there is one. */
    fun formattedIn(serviceLocale: ServiceLocale?): PaymentSheet = serviceLocale?.let { copy(locale = it.locale) } ?: this

    fun formatTime(epochMillis: Long): String {
        return DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
            .format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))
    }

    private companion object {
        const val GROUP_SIZE = 3
    }
}

/** Holds every text of [PaymentSheetText]: a sheet with one missing does not exist. */
@Immutable
data class PaymentSheetTexts(
    private val values: ImmutableMap<PaymentSheetText, String>,
    /** Null for a service that does not send it yet. */
    val selectedOther: String?,
) {
    init {
        require(values.size == PaymentSheetText.entries.size) { "Every text is required" }
    }

    operator fun get(text: PaymentSheetText): String = values.getValue(text)

    /** The text with [value] in the place its key defines. */
    fun with(text: PaymentSheetText, value: String): String {
        return text.placeholder?.let { get(text).replace(it, value) } ?: get(text)
    }
}

/** An app that can receive the payment code. The person picks one; none is preselected. */
@Immutable
data class PaymentApp(
    val id: String,
    val name: String,
    /** Null when the service gave none that can be shown: the name is then shown as text. */
    val logo: PngLogo?,
    val darkLogo: PngLogo?,
    /** Opaque ARGB colour. */
    val background: Int?,
    val failedText: String,
    val missingText: String,
    /** Never null for an app with two targets. */
    val choice: PaymentAppChoice?,
    val targets: ImmutableList<PaymentTarget>,
)

@Immutable
data class PaymentAppChoice(
    val title: String,
    val message: String,
    val switchText: String,
)

/** One installable app. Nothing about it can carry an address, an amount or a code. */
@Immutable
data class PaymentTarget(
    val id: String,
    val name: String,
    val detail: String?,
    /** Valid package names, in the order to try them. */
    val packageNames: ImmutableList<String>,
    val playStoreId: String?,
)
