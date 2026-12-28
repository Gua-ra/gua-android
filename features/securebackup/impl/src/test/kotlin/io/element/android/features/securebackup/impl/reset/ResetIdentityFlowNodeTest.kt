/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.reset

import com.bumble.appyx.core.modality.AncestryInfo
import com.bumble.appyx.core.modality.BuildContext
import com.bumble.appyx.core.node.Node
import com.bumble.appyx.core.node.node
import com.bumble.appyx.utils.customisations.NodeCustomisationDirectoryImpl
import com.google.common.truth.Truth.assertThat
import io.element.android.features.enterprise.test.FakeSessionEnterpriseService
import io.element.android.features.securebackup.api.KeyStorageProvisioner
import io.element.android.features.verifysession.api.OutgoingVerificationEntryPoint
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarDispatcher
import io.element.android.libraries.matrix.api.encryption.RecoveryState
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.auth.FakeOAuthRedirectUrlProvider
import io.element.android.libraries.matrix.test.encryption.FakeEncryptionService
import io.element.android.libraries.matrix.test.encryption.FakeIdentityResetGuard
import io.element.android.libraries.oauth.test.FakeOAuthActionFlow
import io.element.android.libraries.sessionstorage.test.InMemorySessionStore
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class ResetIdentityFlowNodeTest : RobolectricTest() {
    private val pendingStore = InMemoryPendingStore()
    private val encryptionService = FakeEncryptionService()
    private val guard = FakeIdentityResetGuard()
    private var doneCount = 0
    private var verificationCallback: OutgoingVerificationEntryPoint.Callback? = null

    @Test
    fun `a reopened screen closes when the reset that an earlier one started lands`() = runTest {
        val running = CompletableDeferred<Result<Unit>>()
        guard.runningReset = running
        val sut = createFlowNode()
        sut.joinRunningReset()
        runCurrent()
        assertThat(sut.finishing.value).isTrue()
        assertThat(doneCount).isEqualTo(0)

        running.complete(Result.success(Unit))
        runCurrent()

        assertThat(sut.finishing.value).isFalse()
        assertThat(doneCount).isEqualTo(1)
        assertThat(guard.runResetCallCount).isEqualTo(0)
    }

    @Test
    fun `a reopened screen shows the progress for a limited time and still closes when the reset lands`() = runTest {
        val running = CompletableDeferred<Result<Unit>>()
        guard.runningReset = running
        val sut = createFlowNode()
        sut.joinRunningReset()

        advanceTimeBy(1.minutes)
        assertThat(sut.finishing.value).isFalse()
        assertThat(running.isActive).isTrue()

        running.complete(Result.success(Unit))
        runCurrent()
        assertThat(doneCount).isEqualTo(1)
    }

    @Test
    fun `a reopened screen stays open when the reset that an earlier one started fails`() = runTest {
        guard.runningReset = CompletableDeferred(Result.failure(IllegalStateException("refused")))
        createFlowNode().joinRunningReset()
        runCurrent()

        assertThat(doneCount).isEqualTo(0)
    }

    @Test
    fun `keys that arrive from another device settle an earlier reset that failed`() = runTest {
        pendingStore.markPending()
        val sut = createFlowNode()
        sut.resolve(ResetIdentityFlowNode.NavTarget.RecoverFromOtherDevice, aBuildContext())

        verificationCallback!!.onDone()
        runCurrent()
        assertThat(pendingStore.isPending()).isTrue()

        encryptionService.emitRecoveryState(RecoveryState.ENABLED)
        runCurrent()

        assertThat(pendingStore.isPending()).isFalse()
        assertThat(doneCount).isEqualTo(1)
    }

    private fun aBuildContext() = BuildContext(
        ancestryInfo = AncestryInfo.Root,
        savedStateMap = null,
        customisations = NodeCustomisationDirectoryImpl(),
    )

    private fun TestScope.createFlowNode(): ResetIdentityFlowNode {
        val matrixClient = FakeMatrixClient(encryptionService = encryptionService, identityResetGuard = guard)
        return ResetIdentityFlowNode(
            buildContext = aBuildContext(),
            plugins = listOf(
                object : ResetIdentityFlowNode.Callback {
                    override fun onDone() {
                        doneCount++
                    }
                }
            ),
            resetIdentityFlowManager = ResetIdentityFlowManager(encryptionService, backgroundScope),
            sessionCoroutineScope = backgroundScope,
            sessionEnterpriseService = FakeSessionEnterpriseService(),
            keyStorageProvisioner = object : KeyStorageProvisioner {
                override val isProvisioning = MutableStateFlow(false)
                override fun start() = Unit
            },
            oAuthRedirectUrlProvider = FakeOAuthRedirectUrlProvider(),
            matrixClient = matrixClient,
            oAuthActionFlow = FakeOAuthActionFlow(),
            identityResetPendingStore = pendingStore,
            approvedIdentityReset = ApprovedIdentityReset(
                matrixClient = matrixClient,
                identityResetPendingStore = pendingStore,
                sessionStore = InMemorySessionStore(),
                okHttpClient = { OkHttpClient() },
                dispatchers = testCoroutineDispatchers(),
            ),
            snackbarDispatcher = SnackbarDispatcher(),
            outgoingVerificationEntryPoint = object : OutgoingVerificationEntryPoint {
                override fun createNode(
                    parentNode: Node,
                    buildContext: BuildContext,
                    params: OutgoingVerificationEntryPoint.Params,
                    callback: OutgoingVerificationEntryPoint.Callback,
                ): Node {
                    verificationCallback = callback
                    return node(buildContext) {}
                }
            },
        )
    }
}
