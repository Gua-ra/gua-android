/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import io.element.android.features.expressions.api.gif.GifHostRule
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** A file or an address that must not be used, unlike one that could not be reached. */
open class GifRefusedException(message: String) : IOException(message)

class GifHostRefusedException(url: HttpUrl) : GifRefusedException("Refused a GIF request to ${url.host}")

/**
 * Lets requests reach only the provider's hosts, and follows redirects itself so a redirect cannot
 * lead anywhere else. The client must not follow redirects on its own.
 */
class GifHostAllowlist(
    private val hosts: GifHostRule,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        repeat(MAX_REDIRECTS + 1) {
            if (!hosts.allows(request.url)) throw GifHostRefusedException(request.url)
            val response = chain.proceed(request)
            val location = response.header("Location")?.takeIf { response.isRedirect } ?: return response
            response.close()
            val next = request.url.resolve(location) ?: throw IOException("Unreadable redirect")
            request = request.newBuilder().url(next).build()
        }
        throw IOException("Too many redirects")
    }

    private companion object {
        const val MAX_REDIRECTS = 5
    }
}

internal fun GifHostRule.allows(url: HttpUrl): Boolean = allows(scheme = url.scheme, host = url.host, port = url.port)
