/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

import java.util.Locale

/** Supported service locales. A null locale falls back to the app language. */
enum class ServiceLocale(val languageTag: String) {
    English("en"),
    BrazilianPortuguese("pt-BR"),
    Spanish("es"),
    French("fr");

    val locale: Locale get() = Locale.forLanguageTag(languageTag)

    companion object {
        fun parse(tag: String): ServiceLocale? {
            val parts = tag.split('-', '_').map { it.lowercase(Locale.ROOT) }
            return when (parts.first()) {
                "en" -> English
                "es" -> Spanish
                "fr" -> French
                // Brazilian Portuguese is the only supported variant.
                "pt" -> BrazilianPortuguese.takeIf { parts.getOrNull(1) == "br" }
                else -> null
            }
        }
    }
}
