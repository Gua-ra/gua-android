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

/** Obtains approval first, because starting an identity reset in the SDK deletes the key backup and secret storage. */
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

    fun withdraw() {
        isAwaitingApproval.set(false)
    }

    suspend fun reset(): Deferred<Result<Unit>>? {
        if (!isAwaitingApproval.getAndSet(false)) return null
        val guard = matrixClient.identityResetGuard
        // acquire() returns false while an earlier reset is running. runReset() then joins that reset.
        if (guard.acquire()) identityResetPendingStore.markPending()
        return guard.runReset {
            withContext(dispatchers.io) { resetIdentity() }
        }
    }

    private suspend fun resetIdentity(): Result<Unit> {
        return matrixClient.encryptionService.startIdentityReset().flatMap { handle ->
            when (handle) {
                // A null handle means that the server accepted the new identity without further authentication.
                null -> Result.success(Unit)
                is IdentityOAuthResetHandle -> handle.resetOAuth().onFailure { handle.cancel() }
                is IdentityPasswordResetHandle -> {
                    handle.cancel()
                    Result.failure(IllegalStateException("The server requires password authentication although the reset was approved"))
                }
            }
        }
    }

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
        // Do not follow redirects: only a 204 from the endpoint itself is an approval.
        val client = okHttpClient().newBuilder().followRedirects(false).build()
        runCatchingExceptions { client.newCall(request).execute().use { it.code } }
            .onFailure { Timber.w(it, "App-side approval failed; falling back to the approval page.") }
            .map { code ->
                if (code == HttpURLConnection.HTTP_NO_CONTENT) {
                    Timber.d("Reset approved from the app's own session")
                    true
                } else {
                    Timber.w("App-side approval returned HTTP status $code; falling back to the approval page.")
                    false
                }
            }
            .getOrDefault(false)
    }

    private companion object {
        const val APP_APPROVAL_PATH = "/api/gua/identity-reset/allow"
    }
}
