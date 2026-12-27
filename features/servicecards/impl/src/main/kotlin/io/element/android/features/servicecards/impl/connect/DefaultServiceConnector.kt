/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.connect

import android.content.Intent
import android.net.Uri
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.features.servicecards.api.ServiceCardApprovals
import io.element.android.features.servicecards.api.ServiceConnectFailure
import io.element.android.features.servicecards.api.ServiceConnectState
import io.element.android.features.servicecards.api.ServiceConnector
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.impl.net.ApiResult
import io.element.android.features.servicecards.impl.net.IssuedToken
import io.element.android.features.servicecards.impl.net.ServiceCardApi
import io.element.android.features.servicecards.impl.store.ServiceConnectionStore
import io.element.android.features.servicecards.impl.store.StoredConnection
import io.element.android.features.servicecards.impl.store.stored
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.sessionstorage.api.SessionStore
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class DefaultServiceConnector(
    private val api: ServiceCardApi,
    private val store: ServiceConnectionStore,
    private val approvals: ServiceCardApprovals,
    private val returnLink: ConnectReturnLink,
    private val sessionStore: SessionStore,
    private val clock: SystemClock,
    @AppCoroutineScope private val appCoroutineScope: CoroutineScope,
) : ServiceConnector {
    private val pending = AtomicReference<ConnectAttempt?>()
    private val _state = MutableStateFlow<ServiceConnectState>(ServiceConnectState.Idle)
    override val state: StateFlow<ServiceConnectState> = _state.asStateFlow()

    override fun start(sessionId: SessionId, source: ServiceCardSource): String? {
        if (!approvals.isApproved(source) || !returnLink.opensThisApp()) {
            pending.set(null)
            _state.value = ServiceConnectState.Failed(source, ServiceConnectFailure.Unavailable)
            return null
        }
        val attempt = ConnectAttempt(sessionId = sessionId, source = source, startedAt = clock.epochMillis())
        pending.set(attempt)
        _state.value = ServiceConnectState.Waiting(source)
        return attempt.page()
    }

    override fun handleReturn(intent: Intent): Boolean {
        val uri = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && ConnectReturnLink.matches(it) } ?: return false
        val attempt = pending.get()
        // Any app can open this address, so an intent with another state neither continues nor ends the attempt.
        if (attempt != null && uri.single("state")?.let(attempt::hasState) == true && pending.compareAndSet(attempt, null)) {
            onReturned(attempt, uri)
        }
        return true
    }

    override fun reset() {
        pending.set(null)
        _state.value = ServiceConnectState.Idle
    }

    private fun onReturned(attempt: ConnectAttempt, uri: Uri) {
        val code = uri.single("code")?.takeIf(CODE::matches)
        val failure = when {
            attempt.isExpired(clock.epochMillis()) -> ServiceConnectFailure.Expired
            uri.single("error") == "access_denied" -> ServiceConnectFailure.Declined
            code == null -> ServiceConnectFailure.Unavailable
            else -> null
        }
        if (code == null || failure != null) {
            _state.value = ServiceConnectState.Failed(attempt.source, failure ?: ServiceConnectFailure.Unavailable)
            return
        }
        val connecting = ServiceConnectState.Connecting(attempt.source)
        _state.value = connecting
        appCoroutineScope.launch {
            val isConnected = connect(attempt, code)
            val result = if (isConnected) {
                ServiceConnectState.Connected(attempt.source)
            } else {
                ServiceConnectState.Failed(attempt.source, ServiceConnectFailure.Unavailable)
            }
            // Not when the person has started another attempt, or closed this one, in the meantime.
            _state.compareAndSet(connecting, result)
        }
    }

    private suspend fun connect(attempt: ConnectAttempt, code: String): Boolean {
        val service = attempt.source.service
        val issued = when (val result = api.connect(service, code, attempt.verifier)) {
            is ApiResult.Success -> result.value
            else -> return false
        }
        val replaced = store.save(attempt.sessionId, issued.toConnection(attempt.source))
        // The person waits for the new connection, not for the end of the old one.
        if (replaced != null) appCoroutineScope.launch { api.disconnect(service, replaced.token) }
        // Checked after saving: a later sign-out finds the saved connection, and an earlier one is noticed here.
        if (!isSignedIn(attempt.sessionId)) store.remove(attempt.sessionId, service, issued.token)
        val isSaved = store.connection(attempt.sessionId, service)?.token == issued.token
        if (!isSaved) api.disconnect(service, issued.token)
        return isSaved
    }

    private fun IssuedToken.toConnection(source: ServiceCardSource) = StoredConnection(
        service = source.service.value,
        token = token,
        expiresAt = clock.epochMillis() + expiresIn.inWholeMilliseconds,
        sources = setOf(source.stored()),
    )

    private suspend fun isSignedIn(sessionId: SessionId): Boolean = sessionStore.getSession(sessionId.value)?.isTokenValid == true

    /** Null when the parameter is missing or repeated. */
    private fun Uri.single(name: String): String? = getQueryParameters(name).singleOrNull()

    private companion object {
        val CODE = Regex("[\\x21-\\x7E]{1,512}")
    }
}
