/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.connectquestion

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.features.servicecards.api.sheet.ConnectReason

internal class ConnectQuestionStatePreviewParam : PreviewParameterProvider<ConnectQuestionState> {
    override val values: Sequence<ConnectQuestionState>
        get() = sequenceOf(
            aConnectQuestionState(),
            aConnectQuestionState(reason = ConnectReason.SeeCurrentValues),
            aConnectQuestionState(isConnecting = true),
            aConnectQuestionState(hasFailed = true),
            aConnectQuestionState(canOpenPortal = false),
            aConnectQuestionState(serviceName = "Craft", canPay = true),
        )
}

internal fun aConnectQuestionState(
    reason: ConnectReason = ConnectReason.Pay,
    address: String = "craft.example.org",
    serviceName: String? = null,
    canPay: Boolean = false,
    canOpenPortal: Boolean = true,
    isConnecting: Boolean = false,
    hasFailed: Boolean = false,
    eventSink: (ConnectQuestionEvent) -> Unit = {},
) = ConnectQuestionState(
    reason = reason,
    address = address,
    serviceName = serviceName,
    canPay = canPay,
    canOpenPortal = canOpenPortal,
    isConnecting = isConnecting,
    hasFailed = hasFailed,
    eventSink = eventSink,
)
