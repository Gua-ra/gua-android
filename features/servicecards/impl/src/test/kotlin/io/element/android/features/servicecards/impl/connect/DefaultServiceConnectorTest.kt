/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.connect

import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.features.servicecards.api.ServiceConnectFailure
import io.element.android.features.servicecards.api.ServiceConnectState
import io.element.android.features.servicecards.impl.ANOTHER_TOKEN
import io.element.android.features.servicecards.impl.A_TOKEN
import io.element.android.features.servicecards.impl.aStoredConnection
import io.element.android.features.servicecards.impl.net.ApiResult
import io.element.android.features.servicecards.impl.net.FakeServiceCardApi
import io.element.android.features.servicecards.impl.net.IssuedToken
import io.element.android.features.servicecards.impl.store.InMemoryServiceConnectionStore
import io.element.android.features.servicecards.test.FakeServiceCardApprovals
import io.element.android.features.servicecards.test.aServiceCardSource
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.sessionstorage.test.InMemorySessionStore
import io.element.android.libraries.sessionstorage.test.aSessionData
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.security.MessageDigest
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.hours

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultServiceConnectorTest : RobolectricTest() {
    private val source = aServiceCardSource()
    private val approvals = FakeServiceCardApprovals(source)
    private val store = InMemoryServiceConnectionStore()
    private val sessions = InMemorySessionStore(listOf(aSessionData(A_SESSION_ID.value, isTokenValid = true)))
    private val clock = FakeSystemClock(epochMillisResult = 1_000_000)
    private var opensThisApp = true
    private val exchanges = mutableListOf<Pair<String, String>>()
    private val api = FakeServiceCardApi(
        connectResult = { code, verifier ->
            exchanges += code to verifier
            ApiResult.Success(IssuedToken(A_TOKEN, 1.hours))
        },
    )

    @Test
    fun `the page is the service's own, with a challenge and no secret`() = runTest {
        val connector = createConnector()
        val page = connector.startAttempt()

        assertThat(page.scheme).isEqualTo("https")
        assertThat(page.authority).isEqualTo("craft.example.org")
        assertThat(page.path).isEqualTo("/conectar")
        assertThat(page.queryParameterNames).containsExactly("redirect_uri", "state", "code_challenge", "code_challenge_method")
        assertThat(page.getQueryParameter("redirect_uri")).isEqualTo("https://gua.global/connect/return")
        assertThat(page.getQueryParameter("code_challenge_method")).isEqualTo("S256")
        assertThat(page.getQueryParameter("state")).matches("[A-Za-z0-9_-]{43}")
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Waiting(source))

        connector.handleReturn(aReturn(page))
        runCurrent()
        val verifier = exchanges.single().second
        assertThat(verifier).matches("[A-Za-z0-9_-]{43}")
        assertThat(page.toString()).doesNotContain(verifier)
        val challenge = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())
        assertThat(page.getQueryParameter("code_challenge"))
            .isEqualTo(Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(challenge))
    }

    @Test
    fun `a returned code is exchanged once and the connection is saved`() = runTest {
        val connector = createConnector()
        val page = connector.startAttempt()

        assertThat(connector.handleReturn(aReturn(page, code = "a-code"))).isTrue()
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Connecting(source))
        runCurrent()

        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Connected(source))
        assertThat(store.current(A_SESSION_ID)).containsExactly(aStoredConnection(token = A_TOKEN, expiresAt = 1_000_000 + 3_600_000))
        assertThat(connector.handleReturn(aReturn(page, code = "a-code"))).isTrue()
        runCurrent()
        assertThat(exchanges.map { it.first }).containsExactly("a-code")
    }

    @Test
    fun `a return with another state does nothing, and the attempt goes on`() = runTest {
        val connector = createConnector()
        val page = connector.startAttempt()
        val state = checkNotNull(page.getQueryParameter("state"))
        listOf(
            "?code=other-code&state=${"a".repeat(43)}",
            "?code=other-code&state=${state.dropLast(1)}",
            "?code=other-code&state=$state&state=$state",
            "?code=other-code&state=",
            "?code=other-code",
            "?error=access_denied&state=other",
            "",
        ).forEach { query ->
            assertWithMessage(query).that(connector.handleReturn(aLink(ConnectReturnLink.ADDRESS + query))).isTrue()
            runCurrent()
            assertWithMessage(query).that(connector.state.value).isEqualTo(ServiceConnectState.Waiting(source))
        }
        assertThat(exchanges).isEmpty()

        connector.handleReturn(aReturn(page))
        runCurrent()
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Connected(source))
    }

    @Test
    fun `a return without an attempt is consumed and does nothing`() = runTest {
        val connector = createConnector()
        assertThat(connector.handleReturn(aLink("${ConnectReturnLink.ADDRESS}?code=a-code&state=${"a".repeat(43)}"))).isTrue()
        runCurrent()
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Idle)
        assertThat(exchanges).isEmpty()
    }

    @Test
    fun `any other link is left to the rest of the app`() = runTest {
        val connector = createConnector()
        val state = connector.startAttempt().getQueryParameter("state")
        listOf(
            "http://gua.global/connect/return",
            "https://gua.global/connect/return/",
            "https://gua.global/connect/return/more",
            "https://gua.global/connect",
            "https://gua.global:8443/connect/return",
            "https://sam@gua.global/connect/return",
            "https://gua.global.example.org/connect/return",
            "https://gua.global/connect%2Freturn",
            "gua://gua.global/connect/return",
        ).forEach { address ->
            assertWithMessage(address).that(connector.handleReturn(aLink("$address?code=a-code&state=$state"))).isFalse()
        }
        assertThat(connector.handleReturn(aReturn(ConnectReturnLink.ADDRESS.toUri()).setAction(Intent.ACTION_SEND))).isFalse()
        assertThat(connector.handleReturn(Intent(Intent.ACTION_VIEW))).isFalse()
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Waiting(source))
    }

    @Test
    fun `a refusal and a return without a usable code end the attempt`() = runTest {
        listOf(
            "error=access_denied" to ServiceConnectFailure.Declined,
            "error=other" to ServiceConnectFailure.Unavailable,
            "error=access_denied&code=a-code" to ServiceConnectFailure.Declined,
            "code=" to ServiceConnectFailure.Unavailable,
            "code=a&code=b" to ServiceConnectFailure.Unavailable,
            "code=a%20b" to ServiceConnectFailure.Unavailable,
            "code=${"a".repeat(513)}" to ServiceConnectFailure.Unavailable,
        ).forEach { (query, reason) ->
            val connector = createConnector()
            val state = connector.startAttempt().getQueryParameter("state")
            connector.handleReturn(aLink("${ConnectReturnLink.ADDRESS}?$query&state=$state"))
            runCurrent()
            assertWithMessage(query).that(connector.state.value).isEqualTo(ServiceConnectState.Failed(source, reason))
        }
        assertThat(exchanges).isEmpty()
    }

    @Test
    fun `an attempt lasts ten minutes`() = runTest {
        val connector = createConnector()
        val inTime = connector.startAttempt()
        clock.epochMillisResult += 600_000
        connector.handleReturn(aReturn(inTime))
        runCurrent()
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Connected(source))

        listOf(600_001L, -1L).forEach { elapsed ->
            exchanges.clear()
            val late = connector.startAttempt()
            clock.epochMillisResult += elapsed
            connector.handleReturn(aReturn(late))
            runCurrent()
            assertThat(connector.state.value).isEqualTo(ServiceConnectState.Failed(source, ServiceConnectFailure.Expired))
            assertThat(exchanges).isEmpty()
        }
    }

    @Test
    fun `a new attempt replaces the one before, and closing forgets it`() = runTest {
        val connector = createConnector()
        val first = connector.startAttempt()
        val second = connector.startAttempt()
        assertThat(first.getQueryParameter("state")).isNotEqualTo(second.getQueryParameter("state"))
        connector.handleReturn(aReturn(first))
        runCurrent()
        assertThat(exchanges).isEmpty()

        connector.reset()
        connector.handleReturn(aReturn(second))
        runCurrent()
        assertThat(exchanges).isEmpty()
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Idle)
    }

    @Test
    fun `nothing is opened when the return address would open another app, or without an approval`() = runTest {
        val connector = createConnector()
        opensThisApp = false
        assertThat(connector.start(A_SESSION_ID, source)).isNull()
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Failed(source, ServiceConnectFailure.Unavailable))

        opensThisApp = true
        approvals.approved = emptySet()
        assertThat(connector.start(A_SESSION_ID, source)).isNull()
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Failed(source, ServiceConnectFailure.Unavailable))
    }

    @Test
    fun `a refused exchange saves nothing`() = runTest {
        api.connectResult = { _, _ -> ApiResult.Failed() }
        val connector = createConnector()
        connector.handleReturn(aReturn(connector.startAttempt()))
        runCurrent()
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Failed(source, ServiceConnectFailure.Unavailable))
        assertThat(store.current(A_SESSION_ID)).isEmpty()
    }

    @Test
    fun `connecting again ends the connection it replaces, and does not wait for it`() = runTest {
        store.save(A_SESSION_ID, aStoredConnection(token = ANOTHER_TOKEN))
        api.disconnectResult = { awaitCancellation() }
        val connector = createConnector()
        connector.handleReturn(aReturn(connector.startAttempt()))
        runCurrent()
        assertThat(store.current(A_SESSION_ID).single().token).isEqualTo(A_TOKEN)
        assertThat(api.disconnected).containsExactly(ANOTHER_TOKEN)
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Connected(source))
    }

    @Test
    fun `signing out during the exchange leaves no connection behind`() = runTest {
        val exchange = CompletableDeferred<ApiResult<IssuedToken>>()
        api.connectResult = { _, _ -> exchange.await() }
        val connector = createConnector()
        connector.handleReturn(aReturn(connector.startAttempt()))
        runCurrent()

        sessions.removeSession(A_SESSION_ID.value)
        exchange.complete(ApiResult.Success(IssuedToken(A_TOKEN, 1.hours)))
        runCurrent()

        assertThat(store.current(A_SESSION_ID)).isEmpty()
        assertThat(api.disconnected).containsExactly(A_TOKEN)
        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Failed(source, ServiceConnectFailure.Unavailable))
    }

    @Test
    fun `an exchange that ends after a new attempt started does not change its state`() = runTest {
        val exchange = CompletableDeferred<ApiResult<IssuedToken>>()
        api.connectResult = { _, _ -> exchange.await() }
        val connector = createConnector()
        connector.handleReturn(aReturn(connector.startAttempt()))
        runCurrent()

        connector.startAttempt()
        exchange.complete(ApiResult.Failed())
        runCurrent()

        assertThat(connector.state.value).isEqualTo(ServiceConnectState.Waiting(source))
    }

    private fun DefaultServiceConnector.startAttempt(): Uri = checkNotNull(start(A_SESSION_ID, source)).toUri()

    private fun aReturn(page: Uri, code: String = "a-code"): Intent {
        return aLink("${ConnectReturnLink.ADDRESS}?code=$code&state=${page.getQueryParameter("state")}")
    }

    private fun aLink(address: String) = Intent(Intent.ACTION_VIEW, address.toUri())

    private fun TestScope.createConnector() = DefaultServiceConnector(
        api = api,
        store = store,
        approvals = approvals,
        returnLink = object : ConnectReturnLink {
            override fun opensThisApp(): Boolean = opensThisApp
        },
        sessionStore = sessions,
        clock = clock,
        appCoroutineScope = backgroundScope,
    )
}
