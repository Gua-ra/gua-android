/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.sheet

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetEvent
import io.element.android.features.servicecards.impl.connectquestion.aConnectQuestionState
import io.element.android.features.servicecards.impl.payment.aPaymentStateToPay

internal class InternalServiceCardSheetStatePreviewParam : PreviewParameterProvider<InternalServiceCardSheetState> {
    override val values: Sequence<InternalServiceCardSheetState>
        get() = sequenceOf(
            anInternalServiceCardSheetState(content = SheetContent.ConnectQuestion(aConnectQuestionState())),
            anInternalServiceCardSheetState(content = SheetContent.Payment(aPaymentStateToPay())),
        )
}

internal fun anInternalServiceCardSheetState(
    content: SheetContent = SheetContent.None,
    action: SheetAction? = null,
    eventSink: (ServiceCardSheetEvent) -> Unit = {},
) = InternalServiceCardSheetState(
    content = content,
    action = action,
    eventSink = eventSink,
    locale = null,
)
