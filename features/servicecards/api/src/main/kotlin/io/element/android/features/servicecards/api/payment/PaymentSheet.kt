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

/** Supplied by the service for one opening of the sheet. Do not save it. */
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
        // A change of currency does not update the fraction digits, which come from the default currency of the locale.
        format.minimumFractionDigits = currency.defaultFractionDigits
        format.maximumFractionDigits = currency.defaultFractionDigits
        return format.format(minor.toBigDecimal().movePointLeft(currency.defaultFractionDigits))
    }

    /** Must match the symbol in the output of [format], because the UI searches for it to style it. */
    val currencySymbol: String get() = currency.getSymbol(locale)

    /**
     * Returns minor units. A point and a comma are equivalent because the keyboard and the sheet can use different locales. The last one
     * starts the decimals when at most `defaultFractionDigits` digits follow it. The others separate thousands.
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

    fun formattedIn(serviceLocale: ServiceLocale?): PaymentSheet = serviceLocale?.let { copy(locale = it.locale) } ?: this

    fun formatTime(epochMillis: Long): String {
        return DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
            .format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))
    }

    private companion object {
        const val GROUP_SIZE = 3
    }
}

@Immutable
data class PaymentSheetTexts(
    private val values: ImmutableMap<PaymentSheetText, String>,
    /** Null for services that do not send it yet. */
    val selectedOther: String?,
) {
    init {
        require(values.size == PaymentSheetText.entries.size) { "Every text is required" }
    }

    operator fun get(text: PaymentSheetText): String = values.getValue(text)

    fun with(text: PaymentSheetText, value: String): String {
        return text.placeholder?.let { get(text).replace(it, value) } ?: get(text)
    }
}

/** Do not preselect a payment app. */
@Immutable
data class PaymentApp(
    val id: String,
    val name: String,
    /** Null when the logo is missing or invalid. */
    val logo: PngLogo?,
    val darkLogo: PngLogo?,
    /** Opaque ARGB colour. */
    val background: Int?,
    val failedText: String,
    val missingText: String,
    /** Null for an app with one target. */
    val choice: PaymentAppChoice?,
    val targets: ImmutableList<PaymentTarget>,
)

@Immutable
data class PaymentAppChoice(
    val title: String,
    val message: String,
    val switchText: String,
)

/** Do not add a URL, an amount or a payment code. The app is opened by package name only. */
@Immutable
data class PaymentTarget(
    val id: String,
    val name: String,
    val detail: String?,
    /** In order of preference. */
    val packageNames: ImmutableList<String>,
    val playStoreId: String?,
)
