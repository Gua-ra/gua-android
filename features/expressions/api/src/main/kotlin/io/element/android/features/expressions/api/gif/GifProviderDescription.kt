/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.api.gif

/** What a screen, store or sender needs to know about a provider, so that none of them depends on which one it is. */
data class GifProviderDescription(
    /** Stored with favourites and recents, so it never changes. */
    val id: String,
    val name: String,
    val searchPlaceholder: GifSearchPlaceholder,
    val attribution: GifAttribution?,
    val hosts: GifHostRule,
)

data class GifSearchPlaceholder(
    val byLanguage: Map<String, String> = emptyMap(),
    val inEveryLanguage: String? = null,
) {
    /** The text for a language tag such as `pt-BR`, or null when the app has to use its own. */
    fun text(languageTag: String): String? = inEveryLanguage ?: textIn(languageTag) ?: textIn(languageTag.substringBefore('-'))

    private fun textIn(languageTag: String): String? = byLanguage.entries.firstOrNull { it.key.equals(languageTag, ignoreCase = true) }?.value
}

data class GifAttribution(
    val text: String,
    val url: String?,
)

/** The only places where the requests, previews, downloads and redirects of a provider may go. */
fun interface GifHostRule {
    fun allows(scheme: String, host: String, port: Int): Boolean
}
