/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api

import android.content.Intent
import androidx.compose.runtime.Immutable
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.libraries.matrix.api.core.SessionId
import kotlinx.coroutines.flow.StateFlow

/** Connects an account to a service through the authorization code flow with PKCE. Only one attempt can be pending at a time. */
interface ServiceConnector {
    val state: StateFlow<ServiceConnectState>

    /**
     * Starts an attempt, replacing any pending one, and returns the authorization URL to open in a Custom Tab that shares the browser session.
     * Returns null when [source] is not approved, or when another app could receive the code because this app does not handle the redirect URI.
     */
    fun start(sessionId: SessionId, source: ServiceCardSource): String?

    /** Returns true when [intent] targets the redirect URI, even with invalid parameters. Callers must not process it further in that case. */
    fun handleReturn(intent: Intent): Boolean

    fun reset()
}

@Immutable
sealed interface ServiceConnectState {
    data object Idle : ServiceConnectState

    /** Authorization is pending in the browser. */
    data class Waiting(val source: ServiceCardSource) : ServiceConnectState

    data class Connecting(val source: ServiceCardSource) : ServiceConnectState

    data class Connected(val source: ServiceCardSource) : ServiceConnectState

    data class Failed(val source: ServiceCardSource, val reason: ServiceConnectFailure) : ServiceConnectState
}

enum class ServiceConnectFailure {
    Declined,
    Expired,
    Unavailable,
}
