/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.net

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Do not reuse other clients of the app, because their interceptors may log requests. */
class ServiceCardHttpClient(factory: () -> OkHttpClient) {
    val okHttpClient: OkHttpClient by lazy(factory)

    companion object {
        private const val TIMEOUT_SECONDS = 10L

        fun create(): ServiceCardHttpClient = ServiceCardHttpClient { newBuilder().build() }

        /** Do not follow redirects, because the token and the code must only be sent to the approved service. Do not add a cache or a cookie jar. */
        fun newBuilder(): OkHttpClient.Builder = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }
}
