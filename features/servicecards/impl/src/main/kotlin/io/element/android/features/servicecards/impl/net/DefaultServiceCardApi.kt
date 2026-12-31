/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.net

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.servicecards.api.card.ServiceCardCodec
import io.element.android.features.servicecards.api.card.ServiceOrigin
import io.element.android.features.servicecards.api.json.parseJsonObject
import io.element.android.features.servicecards.api.payment.PaymentCodeAnswer
import io.element.android.features.servicecards.api.payment.PaymentCodec
import io.element.android.features.servicecards.api.payment.PaymentOffer
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.features.servicecards.api.payment.PaymentSheetCodec
import io.element.android.libraries.core.extensions.runCatchingExceptions
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@ContributesBinding(AppScope::class)
class DefaultServiceCardApi(private val httpClient: ServiceCardHttpClient) : ServiceCardApi {
    override suspend fun connect(service: ServiceOrigin, code: String, verifier: String): ApiResult<IssuedToken> {
        val body = buildJsonObject {
            put("code", code)
            put("verifier", verifier)
        }
        val request = Request.Builder().url(service.endpoint("connection")).post(OneShotJson(body))
        return when (val result = send(request) { answer -> answer.json.toIssuedToken() }) {
            // No connection exists yet. These statuses mean that the code was rejected.
            ApiResult.Unauthorized,
            ApiResult.NotFound -> ApiResult.Failed()
            else -> result
        }
    }

    override suspend fun disconnect(service: ServiceOrigin, token: String) {
        val request = Request.Builder().url(service.endpoint("connection")).delete().withToken(token).build()
        runCatchingExceptions { httpClient.okHttpClient.newCall(request).await {} }
    }

    override suspend fun card(service: ServiceOrigin, token: String, ref: String): ApiResult<CardAnswer> {
        return send(get(service, token, "cards", ref)) { answer ->
            ServiceCardCodec.decodeLiveCard(answer.json)?.let { card -> CardAnswer(json = answer.text, card = card) }
        }
    }

    override suspend fun paymentOffer(service: ServiceOrigin, token: String, ref: String): ApiResult<PaymentOffer> {
        return send(get(service, token, "cards", ref, "payment")) { answer -> PaymentCodec.decodeOffer(answer.json) }
    }

    override suspend fun paymentCode(
        service: ServiceOrigin,
        token: String,
        ref: String,
        optionId: String,
        minor: Long,
    ): ApiResult<PaymentCodeAnswer> {
        val body = buildJsonObject {
            put("option", optionId)
            put("minor", minor)
        }
        val request = Request.Builder()
            .url(service.endpoint("cards", ref, "payment", "code"))
            .withToken(token)
            .post(OneShotJson(body))
        return send(request, alsoReadStatus = HTTP_CONFLICT) { answer ->
            if (answer.status == HTTP_CONFLICT) PaymentCodec.decodeChange(answer.json) else PaymentCodec.decodeCode(answer.json, minor)
        }
    }

    override suspend fun paymentSheet(service: ServiceOrigin, token: String): ApiResult<PaymentSheet> {
        return send(get(service, token, "payment-sheet"), maxBytes = MAX_SHEET_BYTES, onInvalid = ApiResult.NotFound) { answer ->
            PaymentSheetCodec.decode(answer.json)
        }
    }

    private fun get(service: ServiceOrigin, token: String, vararg path: String): Request.Builder =
        Request.Builder().url(service.endpoint(*path)).withToken(token)

    private suspend fun <T : Any> send(
        request: Request.Builder,
        maxBytes: Long = MAX_ANSWER_BYTES,
        alsoReadStatus: Int = HTTP_OK,
        onInvalid: ApiResult<Nothing> = ApiResult.Failed(),
        decode: (JsonAnswer) -> T?,
    ): ApiResult<T> {
        val call = httpClient.okHttpClient.newCall(request.header("Accept", "application/json").header("User-Agent", USER_AGENT).build())
        return runCatchingExceptions {
            call.await { response ->
                when (response.code) {
                    HTTP_OK, alsoReadStatus -> response.jsonAnswer(maxBytes)?.let(decode)?.let { ApiResult.Success(it) } ?: onInvalid
                    HTTP_UNAUTHORIZED -> ApiResult.Unauthorized
                    HTTP_NOT_FOUND -> ApiResult.NotFound
                    HTTP_TOO_MANY_REQUESTS -> ApiResult.Failed(retryAfter = response.retryAfter())
                    else -> ApiResult.Failed()
                }
            }
        }.getOrDefault(ApiResult.Failed())
    }

    private fun Response.jsonAnswer(maxBytes: Long): JsonAnswer? {
        val type = body.contentType()
        if (type?.type != "application" || type.subtype != "json") return null
        // The limit applies to the decompressed body. Content-Length is not reliable.
        val source = body.source()
        if (source.request(maxBytes + 1)) return null
        val text = source.readUtf8()
        return parseJsonObject(text)?.let { json -> JsonAnswer(status = code, text = text, json = json) }
    }

    /** Supports a delay in seconds only. An HTTP date results in [DEFAULT_RETRY_AFTER]. */
    private fun Response.retryAfter(): Duration {
        val seconds = header("Retry-After")?.trim()?.toIntOrNull()?.takeIf { it > 0 }
        return (seconds?.seconds ?: DEFAULT_RETRY_AFTER).coerceAtMost(MAX_RETRY_AFTER)
    }

    private fun JsonObject.toIssuedToken(): IssuedToken? {
        val token = (this["token"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(TOKEN::matches)
        val expiresIn = (this["expires_in"] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull()?.takeIf { it > 0 }
        return if (token == null || expiresIn == null) null else IssuedToken(token = token, expiresIn = expiresIn.seconds)
    }

    private fun ServiceOrigin.endpoint(vararg path: String): HttpUrl {
        val builder = value.toHttpUrl().newBuilder().addPathSegments(BASE_PATH)
        path.forEach { segment -> builder.addPathSegment(segment) }
        return builder.build()
    }

    private fun Request.Builder.withToken(token: String): Request.Builder = header("Authorization", "Bearer $token")

    private data class JsonAnswer(val status: Int, val text: String, val json: JsonObject) {
        override fun toString(): String = "JsonAnswer(redacted)"
    }

    /** Body that OkHttp must not send twice. A connection code is valid once, and each payment code request issues a new code. */
    private class OneShotJson(json: JsonObject) : RequestBody() {
        private val bytes = json.toString().toByteArray()

        override fun contentType(): MediaType = JSON_TYPE

        override fun contentLength(): Long = bytes.size.toLong()

        override fun isOneShot(): Boolean = true

        override fun writeTo(sink: BufferedSink) {
            sink.write(bytes)
        }
    }

    private companion object {
        const val BASE_PATH = "api/gua/v1"
        const val USER_AGENT = "Gua"
        const val MAX_ANSWER_BYTES = 32L * 1024
        const val MAX_SHEET_BYTES = 256L * 1024
        const val HTTP_OK = 200
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_NOT_FOUND = 404
        const val HTTP_CONFLICT = 409
        const val HTTP_TOO_MANY_REQUESTS = 429
        val DEFAULT_RETRY_AFTER = 60.seconds
        val MAX_RETRY_AFTER = 3600.seconds
        val JSON_TYPE = "application/json".toMediaType()

        // Visible ASCII, as allowed in a header. Tokens issued by services are much shorter than the maximum.
        val TOKEN = Regex("[\\x21-\\x7E]{16,1024}")
    }
}
