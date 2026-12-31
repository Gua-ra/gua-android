/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.connectquestion

import io.element.android.features.servicecards.api.sheet.ConnectReason

data class ConnectQuestionState(
    val reason: ConnectReason,
    /** Address of the service, shown for the user to verify before signing in. */
    val address: String,
    /** Null when the display name of the sender is not suitable for the title. */
    val serviceName: String?,
    val canPay: Boolean,
    val canOpenPortal: Boolean,
    val isConnecting: Boolean,
    val hasFailed: Boolean,
    val eventSink: (ConnectQuestionEvent) -> Unit,
)

sealed interface ConnectQuestionEvent {
    data object SignIn : ConnectQuestionEvent

    data object OpenPortal : ConnectQuestionEvent

    data object Dismiss : ConnectQuestionEvent
}
