/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import io.element.android.features.expressions.api.gif.GifHostRule
import io.element.android.features.expressions.api.gif.GifProviderDescription
import okhttp3.HttpUrl

/** A GIF service that a homeserver offers. */
data class GifService(
    /** Ends with a slash. */
    val baseUrl: HttpUrl,
    val description: GifProviderDescription,
)

/** [port] is null for the default port of the scheme. */
data class GifServiceHost(
    val host: String,
    val port: Int?,
)

data class GifServiceHostRule(
    val hosts: Set<GifServiceHost>,
    /** Only true in debug builds. */
    val allowsLocalHttp: Boolean,
) : GifHostRule {
    override fun allows(scheme: String, host: String, port: Int): Boolean =
        (scheme == "https" || allowsLocalHttp && scheme == "http" && host in LOCAL_HOSTS) &&
            GifServiceHost(host = host, port = port.takeIf { it != HttpUrl.defaultPort(scheme) }) in hosts

    companion object {
        /** This device, and from an emulator the computer it runs on. */
        val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "::1", "10.0.2.2")
    }
}
