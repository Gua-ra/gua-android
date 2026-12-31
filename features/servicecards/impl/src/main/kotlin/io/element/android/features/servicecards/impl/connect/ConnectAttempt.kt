/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.connect

import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.libraries.matrix.api.core.SessionId
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.io.encoding.Base64

/** State and PKCE parameters of one authorization attempt. Keep them in memory only and send [verifier] only in the code exchange. */
internal class ConnectAttempt(
    val sessionId: SessionId,
    val source: ServiceCardSource,
    private val startedAt: Long,
) {
    val verifier: String = randomToken()
    private val state: String = randomToken()

    fun page(): String = source.service.value.toHttpUrl().newBuilder()
        .addPathSegment("conectar")
        .addQueryParameter("redirect_uri", ConnectReturnLink.ADDRESS)
        .addQueryParameter("state", state)
        .addQueryParameter("code_challenge", BASE64.encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())))
        .addQueryParameter("code_challenge_method", "S256")
        .build()
        .toString()

    fun hasState(value: String): Boolean = MessageDigest.isEqual(state.toByteArray(), value.toByteArray())

    /** Also returns true if the clock was set back to before the start of the attempt. */
    fun isExpired(now: Long): Boolean = now - startedAt !in 0..MAX_AGE_MILLIS

    private companion object {
        const val MAX_AGE_MILLIS = 10 * 60 * 1000L
        const val RANDOM_BYTES = 32
        val BASE64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

        fun randomToken(): String = BASE64.encode(ByteArray(RANDOM_BYTES).also(SecureRandom()::nextBytes))
    }
}
