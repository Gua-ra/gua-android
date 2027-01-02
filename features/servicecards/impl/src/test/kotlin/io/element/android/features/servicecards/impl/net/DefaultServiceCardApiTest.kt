/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.net

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.features.servicecards.api.payment.PaymentCodeAnswer
import io.element.android.features.servicecards.api.payment.PaymentSheetText
import io.element.android.features.servicecards.impl.A_TOKEN
import io.element.android.features.servicecards.impl.aCardJson
import io.element.android.features.servicecards.test.aServiceOrigin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Test
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class DefaultServiceCardApiTest {
    private val service = aServiceOrigin()
    private val server = MockWebServer()

    private val toLocalServer = Interceptor { chain ->
        val url = chain.request().url
        assertThat("${url.scheme}://${url.host}").isEqualTo(service.value)
        val local = url.newBuilder().scheme("http").host(server.hostName).port(server.port).build()
        chain.proceed(chain.request().newBuilder().url(local).build())
    }
    private val api = DefaultServiceCardApi(ServiceCardHttpClient { ServiceCardHttpClient.newBuilder().addInterceptor(toLocalServer).build() })

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `a card request sends the token in the Authorization header`() = runTest {
        server.enqueue(json(aCardJson("Pottery")))

        val answer = (api.card(service, A_TOKEN, "pottery") as ApiResult.Success).value

        assertThat(answer.card.content.title).isEqualTo("Pottery")
        assertThat(answer.json).isEqualTo(aCardJson("Pottery"))
        val request = server.takeRequest()
        assertThat(request.requestLine).isEqualTo("GET /api/gua/v1/cards/pottery HTTP/1.1")
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer $A_TOKEN")
        assertThat(request.getHeader("Accept")).isEqualTo("application/json")
        assertThat(request.getHeader("User-Agent")).isEqualTo("Gua")
    }

    @Test
    fun `the authorization code and verifier are sent only in the request body`() = runTest {
        server.enqueue(json("""{"token": "$A_TOKEN", "expires_in": 3600}"""))

        val issued = (api.connect(service, code = "a-code", verifier = "a-verifier") as ApiResult.Success).value

        assertThat(issued).isEqualTo(IssuedToken(A_TOKEN, 1.hours))
        assertThat(issued.toString()).isEqualTo("IssuedToken(redacted)")
        val request = server.takeRequest()
        assertThat(request.requestLine).isEqualTo("POST /api/gua/v1/connection HTTP/1.1")
        assertThat(request.body.readUtf8()).isEqualTo("""{"code":"a-code","verifier":"a-verifier"}""")
        assertThat(request.getHeader("Content-Type")).isEqualTo("application/json")
        assertThat(request.getHeader("Authorization")).isNull()
    }

    @Test
    fun `a rejected authorization code fails for every error status`() = runTest {
        listOf(400, 401, 404, 409, 413, 503).forEach { status ->
            server.enqueue(json("""{"error": "invalid_grant"}""").setResponseCode(status))
            assertWithMessage("$status").that(api.connect(service, "a-code", "a-verifier")).isEqualTo(ApiResult.Failed())
        }
    }

    @Test
    fun `a connection response with an invalid token or lifetime is rejected`() = runTest {
        listOf(
            """{"expires_in": 3600}""",
            """{"token": "$A_TOKEN"}""",
            """{"token": "$A_TOKEN", "expires_in": 0}""",
            """{"token": "$A_TOKEN", "expires_in": "3600"}""",
            """{"token": 1234567890123456, "expires_in": 3600}""",
            """{"token": "short", "expires_in": 3600}""",
            """{"token": "$A_TOKEN\r\nX-Other: 1", "expires_in": 3600}""",
            """{"token": "${"a".repeat(1025)}", "expires_in": 3600}""",
        ).forEach { body ->
            server.enqueue(json(body))
            assertWithMessage(body).that(api.connect(service, "a-code", "a-verifier")).isEqualTo(ApiResult.Failed())
        }
    }

    @Test
    fun `disconnect sends the token and ignores failures`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        api.disconnect(service, A_TOKEN)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        api.disconnect(service, A_TOKEN)

        val request = server.takeRequest()
        assertThat(request.requestLine).isEqualTo("DELETE /api/gua/v1/connection HTTP/1.1")
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer $A_TOKEN")
    }

    @Test
    fun `the payment offer and payment sheet are requested from their endpoints`() = runTest {
        server.enqueue(json("""{"state": "paid", "title": "Pottery"}"""))
        assertThat(api.paymentOffer(service, A_TOKEN, "pottery")).isInstanceOf(ApiResult.Success::class.java)
        assertThat(server.takeRequest().path).isEqualTo("/api/gua/v1/cards/pottery/payment")

        server.enqueue(json(aSheetJson()))
        val sheet = (api.paymentSheet(service, A_TOKEN) as ApiResult.Success).value
        assertThat(sheet.texts[PaymentSheetText.Title]).isEqualTo("Pay")
        assertThat(server.takeRequest().path).isEqualTo("/api/gua/v1/payment-sheet")
    }

    @Test
    fun `a payment code request includes the option and displayed amount`() = runTest {
        server.enqueue(json(aCodeJson(minor = 84_000)))

        val answer = (api.paymentCode(service, A_TOKEN, "pottery", optionId = "adults", minor = 84_000) as ApiResult.Success).value

        assertThat((answer as PaymentCodeAnswer.Issued).code).isEqualTo("000201EXAMPLE")
        val request = server.takeRequest()
        assertThat(request.requestLine).isEqualTo("POST /api/gua/v1/cards/pottery/payment/code HTTP/1.1")
        assertThat(request.body.readUtf8()).isEqualTo("""{"option":"adults","minor":84000}""")
    }

    @Test
    fun `a payment code for a different amount is rejected`() = runTest {
        server.enqueue(json(aCodeJson(minor = 84_001)))
        assertThat(api.paymentCode(service, A_TOKEN, "pottery", "adults", minor = 84_000)).isEqualTo(ApiResult.Failed())
    }

    @Test
    fun `a conflict returns the changed offer only for payment code requests`() = runTest {
        val conflict = """
            {"error": "changed", "message": "The amount changed.",
             "payment": {"state": "open", "title": "Pottery", "options": [{"id": "adults", "label": "Adult tickets", "minor": 100}]}}
        """.trimIndent()
        server.enqueue(json(conflict).setResponseCode(409))
        val answer = (api.paymentCode(service, A_TOKEN, "pottery", "adults", 84_000) as ApiResult.Success).value
        assertThat((answer as PaymentCodeAnswer.Changed).offer.options.single().id).isEqualTo("adults")

        server.enqueue(json("""{"error": "other"}""").setResponseCode(409))
        assertThat(api.paymentCode(service, A_TOKEN, "pottery", "adults", 84_000)).isEqualTo(ApiResult.Failed())
        server.enqueue(json(aCardJson()).setResponseCode(409))
        assertThat(api.card(service, A_TOKEN, "pottery")).isEqualTo(ApiResult.Failed())
    }

    @Test
    fun `unauthorized and not found statuses are distinguished from other failures`() = runTest {
        listOf(
            401 to ApiResult.Unauthorized,
            404 to ApiResult.NotFound,
            400 to ApiResult.Failed(),
            403 to ApiResult.Failed(),
            413 to ApiResult.Failed(),
            500 to ApiResult.Failed(),
            503 to ApiResult.Failed(),
        ).forEach { (status, expected) ->
            server.enqueue(json(aCardJson()).setResponseCode(status))
            assertWithMessage("$status").that(api.card(service, A_TOKEN, "pottery")).isEqualTo(expected)
        }
    }

    @Test
    fun `the retry delay defaults to one minute and is capped at one hour`() = runTest {
        listOf<Pair<String?, Duration>>(
            "120" to 2.minutes,
            "864000" to 1.hours,
            "0" to 1.minutes,
            "-5" to 1.minutes,
            "soon" to 1.minutes,
            "Wed, 21 Oct 2026 07:28:00 GMT" to 1.minutes,
            null to 1.minutes,
        ).forEach { (header, expected) ->
            server.enqueue(MockResponse().setResponseCode(429).apply { if (header != null) setHeader("Retry-After", header) })
            assertWithMessage("$header").that(api.card(service, A_TOKEN, "pottery")).isEqualTo(ApiResult.Failed(retryAfter = expected))
        }
    }

    @Test
    fun `redirects are not followed`() = runTest {
        val elsewhere = MockWebServer()
        listOf(301, 302, 307, 308).forEach { status ->
            server.enqueue(MockResponse().setResponseCode(status).setHeader("Location", elsewhere.url("/api/gua/v1/cards/pottery")))
            assertWithMessage("$status").that(api.card(service, A_TOKEN, "pottery")).isEqualTo(ApiResult.Failed())
        }
        assertThat(server.requestCount).isEqualTo(4)
        assertThat(elsewhere.requestCount).isEqualTo(0)
        elsewhere.shutdown()
    }

    @Test
    fun `an invalid or non-JSON response is rejected`() = runTest {
        listOf(
            json(""),
            json("{"),
            json("[]"),
            json("null"),
            json("""{"v": 1}"""),
            json("[".repeat(30_000)),
            json("""{"v": """ + "[".repeat(15_000) + "]".repeat(15_000) + "}"),
            json(aCardJson()).setHeader("Content-Type", "text/html"),
            json(aCardJson()).removeHeader("Content-Type"),
        ).forEachIndexed { index, response ->
            server.enqueue(response)
            assertWithMessage("response $index").that(api.card(service, A_TOKEN, "pottery")).isEqualTo(ApiResult.Failed())
        }
    }

    @Test
    fun `brackets inside a JSON string do not count towards the nesting depth`() = runTest {
        server.enqueue(json(aCardJson(title = "\\\"[[[[[[[[[[[[[[[[[[[[[[[[")))
        assertThat(api.card(service, A_TOKEN, "pottery")).isInstanceOf(ApiResult.Success::class.java)
    }

    @Test
    fun `a response that exceeds the size limit is rejected regardless of its declared length`() = runTest {
        fun card(size: Int) = aCardJson().dropLast(1).let { start -> start + " ".repeat(size - start.length - 1) + "}" }
        server.enqueue(json(card(32 * 1024)))
        assertThat(api.card(service, A_TOKEN, "pottery")).isInstanceOf(ApiResult.Success::class.java)
        server.enqueue(json(card(32 * 1024 + 1)))
        assertThat(api.card(service, A_TOKEN, "pottery")).isEqualTo(ApiResult.Failed())
        server.enqueue(json("").setChunkedBody(card(1024 * 1024), 8192))
        assertThat(api.card(service, A_TOKEN, "pottery")).isEqualTo(ApiResult.Failed())
        // The payment sheet has a larger limit because it contains logos.
        server.enqueue(json(aSheetJson(padding = 200 * 1024)))
        assertThat(api.paymentSheet(service, A_TOKEN)).isInstanceOf(ApiResult.Success::class.java)
        server.enqueue(json(aSheetJson(padding = 256 * 1024)))
        assertThat(api.paymentSheet(service, A_TOKEN)).isEqualTo(ApiResult.NotFound)
    }

    @Test
    fun `an unsupported payment sheet is reported as not found`() = runTest {
        server.enqueue(json("""{"v": 1, "locale": "pt-BR", "currency": "BRL", "texts": {}, "apps": []}"""))
        assertThat(api.paymentSheet(service, A_TOKEN)).isEqualTo(ApiResult.NotFound)
        server.enqueue(MockResponse().setResponseCode(500))
        assertThat(api.paymentSheet(service, A_TOKEN)).isEqualTo(ApiResult.Failed())
    }

    @Test
    fun `a payment code request is not retried after a lost connection`() = runTest {
        server.enqueue(json(aCardJson()))
        api.card(service, A_TOKEN, "pottery")
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(json(aCodeJson(minor = 100)))

        assertThat(api.paymentCode(service, A_TOKEN, "pottery", "adults", minor = 100)).isEqualTo(ApiResult.Failed())
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test
    fun `cancellation aborts a pending request`() = runTest {
        server.enqueue(json(aCardJson()).setBodyDelay(1, TimeUnit.HOURS))
        val job = CoroutineScope(Dispatchers.IO).launch { api.card(service, A_TOKEN, "pottery") }
        assertThat(server.takeRequest(5, TimeUnit.SECONDS)).isNotNull()
        job.cancelAndJoin()
        assertThat(job.isCancelled).isTrue()
    }

    @Test
    fun `the HTTP client has no redirects, cookies, cache or interceptors`() {
        val client = ServiceCardHttpClient.create().okHttpClient
        assertThat(client.followRedirects).isFalse()
        assertThat(client.followSslRedirects).isFalse()
        assertThat(client.cache).isNull()
        assertThat(client.cookieJar).isSameInstanceAs(CookieJar.NO_COOKIES)
        assertThat(client.interceptors + client.networkInterceptors).isEmpty()
        assertThat(client.callTimeoutMillis).isEqualTo(10_000)
    }

    private fun json(body: String): MockResponse = MockResponse().setHeader("Content-Type", "application/json;charset=UTF-8").setBody(body)

    private fun aCodeJson(minor: Long): String {
        val payee = """{"name": "Craft Studio", "bank": "Example Bank"}"""
        return """{"code": "000201EXAMPLE", "minor": $minor, "payee": $payee, "reference": "pottery", "show_for": 600}"""
    }

    private fun aSheetJson(padding: Int = 0): String {
        val texts = PaymentSheetText.entries.joinToString { text -> "\"${text.key}\": \"${if (text == PaymentSheetText.Title) "Pay" else "Text"}\"" }
        return """{"v": 1, "locale": "pt-BR", "currency": "BRL", "texts": {$texts}, "apps": []${" ".repeat(padding)}}"""
    }
}
