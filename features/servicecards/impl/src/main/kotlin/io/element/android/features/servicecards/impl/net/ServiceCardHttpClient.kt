/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.net

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** The only client that talks to services. It shares nothing with the app's other clients, whose interceptors may log. */
class ServiceCardHttpClient(factory: () -> OkHttpClient) {
    val okHttpClient: OkHttpClient by lazy(factory)

    companion object {
        private const val TIMEOUT_SECONDS = 10L

        fun create(): ServiceCardHttpClient = ServiceCardHttpClient { newBuilder().build() }

        /** No redirects, since one would carry the token or the code to another address. No cache and no cookies either, as by default. */
        fun newBuilder(): OkHttpClient.Builder = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }
}
