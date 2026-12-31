/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

import java.util.Locale

/** [value] preserves the exact string from the card, because approval hashes are computed from it. */
@JvmInline
value class ServiceOrigin private constructor(val value: String) {
    val address: String get() = value.removePrefix(SCHEME)

    /** Avoids a URL parser, because parsers can normalize a malformed URL into one with this origin. */
    fun owns(url: String): Boolean {
        if (!url.startsWith(SCHEME)) return false
        val originEnd = url.indexOfAny(AUTHORITY_ENDS, startIndex = SCHEME.length).takeIf { it >= 0 } ?: url.length
        return parse(url.substring(0, originEnd))?.normalised() == normalised()
    }

    private fun normalised(): String = value.lowercase(Locale.ROOT).removeSuffix(DEFAULT_PORT)

    companion object {
        private const val SCHEME = "https://"
        private const val DEFAULT_PORT = ":443"
        private const val MAX_LENGTH = 255
        private const val MAX_PORT = 65_535
        private const val LABEL = "[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?"
        private val AUTHORITY_ENDS = charArrayOf('/', '?', '#')
        private val GRAMMAR = Regex("""https://$LABEL(?:\.$LABEL)*(?::([1-9][0-9]{0,4}))?""")

        fun parse(value: String): ServiceOrigin? {
            if (value.length > MAX_LENGTH) return null
            val port = GRAMMAR.matchEntire(value)?.groupValues?.get(1) ?: return null
            return ServiceOrigin(value).takeIf { port.isEmpty() || port.toInt() <= MAX_PORT }
        }
    }
}
