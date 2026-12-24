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

/** Connects an account to a service through the service's own page in the browser. One attempt at a time, for the whole app. */
interface ServiceConnector {
    val state: StateFlow<ServiceConnectState>

    /**
     * Starts an attempt, replacing any other one, and returns the page to open in a Custom Tab that keeps the browser's sign-in.
     * Returns null when this phone would not bring the return address back to this app: nothing must be opened then.
     */
    fun start(sessionId: SessionId, source: ServiceCardSource): String?

    /** Returns true when [intent] opens the return address, which then belongs to nobody else, whatever it holds. */
    fun handleReturn(intent: Intent): Boolean

    /** Forgets the attempt, or its result once it was shown. */
    fun reset()
}

@Immutable
sealed interface ServiceConnectState {
    data object Idle : ServiceConnectState

    /** The page is open in the browser. */
    data class Waiting(val source: ServiceCardSource) : ServiceConnectState

    data class Connecting(val source: ServiceCardSource) : ServiceConnectState

    data class Connected(val source: ServiceCardSource) : ServiceConnectState

    data class Failed(val source: ServiceCardSource, val reason: ServiceConnectFailure) : ServiceConnectState
}

enum class ServiceConnectFailure {
    /** The person refused on the service's page. */
    Declined,

    /** The person came back after the attempt had ended. */
    Expired,

    Unavailable,
}
