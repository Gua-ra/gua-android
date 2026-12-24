/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

import java.util.Locale

/** A language the app ships, in which the texts around a service's cards are shown whatever the app language. */
enum class ServiceLocale(val languageTag: String) {
    English("en"),
    BrazilianPortuguese("pt-BR"),
    Spanish("es"),
    French("fr");

    val locale: Locale get() = Locale.forLanguageTag(languageTag)

    companion object {
        /** Null for a language the app does not ship, whose cards then follow the app language. */
        fun parse(tag: String): ServiceLocale? {
            val parts = tag.split('-', '_').map { it.lowercase(Locale.ROOT) }
            return when (parts.first()) {
                "en" -> English
                "es" -> Spanish
                "fr" -> French
                // The app ships Brazilian Portuguese only.
                "pt" -> BrazilianPortuguese.takeIf { parts.getOrNull(1) == "br" }
                else -> null
            }
        }
    }
}
