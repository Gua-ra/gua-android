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
    /** The address of the service, which the person has to recognise before signing in. */
    val address: String,
    /** The sender's name in the room, when it can name the service in the title. */
    val serviceName: String?,
    /** Whether the card offers a payment, which the message then mentions. */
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
