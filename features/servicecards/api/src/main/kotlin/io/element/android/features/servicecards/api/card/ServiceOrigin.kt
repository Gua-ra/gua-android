/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

import java.util.Locale

/** The `https` origin of a service, kept exactly as its card writes it, because the approval is a hash of that text. */
@JvmInline
value class ServiceOrigin private constructor(val value: String) {
    /** The address to show to a person, with its port when it has one. */
    val address: String get() = value.removePrefix(SCHEME)

    /** Whether [url] has this origin. The URL is not parsed, so nothing a parser would repair counts as the same origin. */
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

        /** Null for anything but a scheme, a host name and an optional port: no path, query, fragment or user info. */
        fun parse(value: String): ServiceOrigin? {
            if (value.length > MAX_LENGTH) return null
            val port = GRAMMAR.matchEntire(value)?.groupValues?.get(1) ?: return null
            return ServiceOrigin(value).takeIf { port.isEmpty() || port.toInt() <= MAX_PORT }
        }
    }
}
