/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.reset

import android.net.Uri
import dev.zacsweers.metro.Inject
import io.element.android.features.securebackup.api.IdentityResetPendingStore
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.extensions.flatMap
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.encryption.IdentityOAuthResetHandle
import io.element.android.libraries.matrix.api.encryption.IdentityPasswordResetHandle
import io.element.android.libraries.matrix.api.oauth.AccountManagementAction
import io.element.android.libraries.sessionstorage.api.SessionStore
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Asks the server to approve an identity reset before the SDK is told to start one.
 * Starting it deletes the key backup and secret storage at once, so nothing may start before the approval.
 */
@Inject
class ApprovedIdentityReset(
    private val matrixClient: MatrixClient,
    private val identityResetPendingStore: IdentityResetPendingStore,
    private val sessionStore: SessionStore,
    private val okHttpClient: () -> OkHttpClient,
    private val dispatchers: CoroutineDispatchers,
) {
    sealed interface Approval {
        data object Granted : Approval
        data class PageRequired(val url: String) : Approval

        /** The server has no approval page and asks for the account password. */
        data object PasswordRequired : Approval
        data class Failed(val error: Throwable) : Approval
    }

    private val isAwaitingApproval = AtomicBoolean(false)

    suspend fun requestApproval(): Approval {
        val url = matrixClient.getAccountManagementUrl(AccountManagementAction.CrossSigningReset)
            .getOrElse { return Approval.Failed(it) }
            ?: return Approval.PasswordRequired
        isAwaitingApproval.set(true)
        return if (approveFromApp(url)) Approval.Granted else Approval.PageRequired(url)
    }

    /** An approval that arrives after this is ignored. */
    fun withdraw() {
        isAwaitingApproval.set(false)
    }

    /** Runs the reset once the approval is in. Returns null when no approval was being waited for. */
    suspend fun reset(): Deferred<Result<Unit>>? {
        if (!isAwaitingApproval.getAndSet(false)) return null
        val guard = matrixClient.identityResetGuard
        // When an earlier reset call is still running, the guard is not acquired and runReset returns that call.
        if (guard.acquire()) identityResetPendingStore.markPending()
        return guard.runReset {
            withContext(dispatchers.io) { resetIdentity() }
        }
    }

    private suspend fun resetIdentity(): Result<Unit> {
        return matrixClient.encryptionService.startIdentityReset().flatMap { handle ->
            when (handle) {
                // The server accepted the new identity at once, because the reset was already approved.
                null -> Result.success(Unit)
                is IdentityOAuthResetHandle -> handle.resetOAuth().onFailure { handle.cancel() }
                is IdentityPasswordResetHandle -> {
                    handle.cancel()
                    Result.failure(IllegalStateException("The server asked for a password after approving the reset"))
                }
            }
        }
    }

    /**
     * Asks the server to open the reset window for this account, authenticated with the
     * session's own access token. False when the server does not offer this (an older
     * deployment) or refuses, in which case the approval page is the fallback.
     */
    private suspend fun approveFromApp(approvalUrl: String): Boolean = withContext(dispatchers.io) {
        val accessToken = sessionStore.getSession(matrixClient.sessionId.value)?.accessToken
        if (accessToken.isNullOrEmpty()) return@withContext false
        val endpoint = runCatchingExceptions {
            Uri.parse(approvalUrl).buildUpon().path(APP_APPROVAL_PATH).clearQuery().fragment(null).build().toString()
        }.getOrNull() ?: return@withContext false
        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $accessToken")
            .post(ByteArray(0).toRequestBody(null))
            .build()
        // A redirect or another success code comes from something other than the approval endpoint.
        val client = okHttpClient().newBuilder().followRedirects(false).build()
        runCatchingExceptions { client.newCall(request).execute().use { it.code } }
            .onFailure { Timber.w(it, "App-side approval failed; falling back to the approval page.") }
            .map { code ->
                if (code == HttpURLConnection.HTTP_NO_CONTENT) {
                    Timber.d("Reset approved from the app's own session")
                    true
                } else {
                    Timber.w("App-side approval answered $code; falling back to the approval page.")
                    false
                }
            }
            .getOrDefault(false)
    }

    private companion object {
        /** The server endpoint that opens the reset window for the caller's own account. */
        const val APP_APPROVAL_PATH = "/api/gua/identity-reset/allow"
    }
}
