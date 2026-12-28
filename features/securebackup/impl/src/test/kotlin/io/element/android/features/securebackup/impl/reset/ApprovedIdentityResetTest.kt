/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.reset

import com.google.common.truth.Truth.assertThat
import io.element.android.features.securebackup.impl.reset.ApprovedIdentityReset.Approval
import io.element.android.libraries.matrix.api.encryption.IdentityResetHandle
import io.element.android.libraries.matrix.api.encryption.RecoveryState
import io.element.android.libraries.matrix.api.oauth.AccountManagementAction
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.encryption.FakeEncryptionService
import io.element.android.libraries.matrix.test.encryption.FakeIdentityOAuthResetHandle
import io.element.android.libraries.matrix.test.encryption.FakeIdentityPasswordResetHandle
import io.element.android.libraries.matrix.test.encryption.FakeIdentityResetGuard
import io.element.android.libraries.sessionstorage.test.InMemorySessionStore
import io.element.android.libraries.sessionstorage.test.aSessionData
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Starting the SDK reset deletes the backup on the server, so [resetsStarted] stands for the backup being gone. */
class ApprovedIdentityResetTest : RobolectricTest() {
    private val server = MockWebServer()
    private val pendingStore = InMemoryPendingStore()
    private val guard = FakeIdentityResetGuard()
    private var resetsStarted = 0
    private var startResult: () -> Result<IdentityResetHandle?> = { Result.success(null) }
    private var accountUrl: () -> Result<String?> = { Result.success(server.url("/account/?action=org.matrix.cross_signing_reset").toString()) }

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `closing the approval page leaves the backup alone`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        val sut = createSut()

        assertThat(sut.requestApproval()).isEqualTo(Approval.PageRequired(accountUrl().getOrThrow()!!))

        assertNothingStarted()
    }

    @Test
    fun `a server that refuses the approval leaves the backup alone`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        val sut = createSut()

        assertThat(sut.requestApproval()).isInstanceOf(Approval.PageRequired::class.java)

        assertNothingStarted()
    }

    @Test
    fun `another success code is not an approval`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))
        val sut = createSut()

        assertThat(sut.requestApproval()).isInstanceOf(Approval.PageRequired::class.java)

        assertNothingStarted()
    }

    @Test
    fun `a redirect to a page that loads is not an approval`() = runTest {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/login")))
        server.enqueue(MockResponse().setResponseCode(204))
        val sut = createSut()

        assertThat(sut.requestApproval()).isInstanceOf(Approval.PageRequired::class.java)

        assertThat(server.requestCount).isEqualTo(1)
        assertNothingStarted()
    }

    @Test
    fun `losing the network before the approval leaves the backup alone`() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val sut = createSut()

        assertThat(sut.requestApproval()).isInstanceOf(Approval.PageRequired::class.java)

        assertNothingStarted()
    }

    @Test
    fun `an unreadable approval address leaves the backup alone`() = runTest {
        accountUrl = { Result.failure(IllegalStateException("offline")) }
        val sut = createSut()

        assertThat(sut.requestApproval()).isInstanceOf(Approval.Failed::class.java)
        assertThat(sut.reset()).isNull()

        assertNothingStarted()
    }

    @Test
    fun `an approval that comes back after the attempt was given up is ignored`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        val sut = createSut()
        sut.requestApproval()

        sut.withdraw()

        assertThat(sut.reset()).isNull()
        assertNothingStarted()
    }

    @Test
    fun `an approval that comes back after the app was killed is ignored`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        createSut().requestApproval()

        assertThat(createSut().reset()).isNull()

        assertNothingStarted()
    }

    @Test
    fun `asking twice before the approval leaves the backup alone, and one approval starts one reset`() = runTest {
        repeat(2) { server.enqueue(MockResponse().setResponseCode(401)) }
        val sut = createSut()

        sut.requestApproval()
        sut.requestApproval()
        assertNothingStarted()

        assertThat(sut.reset()!!.await().isSuccess).isTrue()
        assertThat(sut.reset()).isNull()
        assertThat(resetsStarted).isEqualTo(1)
    }

    @Test
    fun `an approval from the app's own session is granted with the session's token`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        val sut = createSut()

        assertThat(sut.requestApproval()).isEqualTo(Approval.Granted)

        val request = server.takeRequest()
        assertThat(request.path).isEqualTo("/api/gua/identity-reset/allow")
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer $AN_ACCESS_TOKEN")
        assertNothingStarted()
    }

    @Test
    fun `an approved reset is marked pending and runs with the guard held`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        startResult = {
            assertThat(guard.isHeld.value).isTrue()
            assertThat(pendingStore.isPending()).isTrue()
            Result.success(null)
        }
        val sut = createSut()
        sut.requestApproval()

        assertThat(sut.reset()!!.await().isSuccess).isTrue()

        assertThat(resetsStarted).isEqualTo(1)
    }

    @Test
    fun `an approval that has not reached the homeserver yet is waited for`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        var uploads = 0
        startResult = {
            Result.success(
                FakeIdentityOAuthResetHandle(
                    resetOAuthLambda = {
                        uploads++
                        Result.success(Unit)
                    }
                )
            )
        }
        val sut = createSut()
        sut.requestApproval()

        assertThat(sut.reset()!!.await().isSuccess).isTrue()

        assertThat(uploads).isEqualTo(1)
    }

    @Test
    fun `a failed upload stays pending and frees the handle`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        var cancels = 0
        startResult = {
            Result.success(
                FakeIdentityOAuthResetHandle(
                    resetOAuthLambda = { Result.failure(IllegalStateException("timed out")) },
                    cancelLambda = { cancels++ },
                )
            )
        }
        val sut = createSut()
        sut.requestApproval()

        assertThat(sut.reset()!!.await().isFailure).isTrue()

        assertThat(cancels).isEqualTo(1)
        assertThat(pendingStore.isPending()).isTrue()
    }

    @Test
    fun `a reset that fails right after the backup is deleted stays pending`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        startResult = { Result.failure(IllegalStateException("offline")) }
        val sut = createSut()
        sut.requestApproval()

        assertThat(sut.reset()!!.await().isFailure).isTrue()

        assertThat(pendingStore.isPending()).isTrue()
    }

    @Test
    fun `a password request after the approval fails the reset`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        startResult = { Result.success(FakeIdentityPasswordResetHandle(cancelLambda = {})) }
        val sut = createSut()
        sut.requestApproval()

        assertThat(sut.reset()!!.await().isFailure).isTrue()
    }

    @Test
    fun `an approval while an earlier reset still runs joins that reset`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        val earlier = CompletableDeferred(Result.success(Unit))
        guard.acquireResult = false
        guard.runResetLambda = { earlier }
        val sut = createSut()
        sut.requestApproval()

        assertThat(sut.reset()).isSameInstanceAs(earlier)

        assertNothingStarted()
    }

    @Test
    fun `a server without an approval page asks for the password`() = runTest {
        accountUrl = { Result.success(null) }

        assertThat(createSut().requestApproval()).isEqualTo(Approval.PasswordRequired)

        assertNothingStarted()
    }

    private fun assertNothingStarted() {
        assertThat(resetsStarted).isEqualTo(0)
        assertThat(pendingStore.isPending()).isFalse()
        assertThat(guard.acquireCallCount).isEqualTo(if (guard.acquireResult) 0 else 1)
    }

    private fun TestScope.createSut() = ApprovedIdentityReset(
        matrixClient = FakeMatrixClient(
            encryptionService = FakeEncryptionService(
                startIdentityResetLambda = {
                    resetsStarted++
                    startResult()
                }
            ).apply {
                // The SDK only updates this once secret storage is off, which comes after the backup deletion.
                recoveryStateLambda = { RecoveryState.INCOMPLETE }
            },
            identityResetGuard = guard,
            accountManagementUrlResult = { action ->
                assertThat(action).isEqualTo(AccountManagementAction.CrossSigningReset)
                accountUrl()
            },
        ),
        identityResetPendingStore = pendingStore,
        sessionStore = InMemorySessionStore(listOf(aSessionData(sessionId = A_SESSION_ID.value, accessToken = AN_ACCESS_TOKEN))),
        okHttpClient = { OkHttpClient() },
        dispatchers = testCoroutineDispatchers(),
    )

    private companion object {
        const val AN_ACCESS_TOKEN = "anAccessToken"
    }
}
