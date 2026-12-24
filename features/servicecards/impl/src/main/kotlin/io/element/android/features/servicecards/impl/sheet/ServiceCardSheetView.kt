/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.ui.ProvideServiceLocale
import io.element.android.features.servicecards.impl.connectquestion.ConnectQuestionView
import io.element.android.features.servicecards.impl.payment.PaymentView
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.ModalBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServiceCardSheetView(
    state: InternalServiceCardSheetState,
    onOpenUrl: (String) -> Unit,
    onOpenConnectPage: (url: String, language: String?) -> Unit,
    onSendReceipt: ((ServiceLocale?) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val latestOnOpenUrl by rememberUpdatedState(onOpenUrl)
    val latestOnOpenConnectPage by rememberUpdatedState(onOpenConnectPage)
    val latestOnSendReceipt by rememberUpdatedState(onSendReceipt)
    LaunchedEffect(state.action) {
        when (val action = state.action ?: return@LaunchedEffect) {
            is SheetAction.OpenUrl -> latestOnOpenUrl(action.url)
            is SheetAction.OpenConnectPage -> latestOnOpenConnectPage(action.url, action.language)
            SheetAction.SendReceipt -> latestOnSendReceipt?.invoke(state.locale)
        }
        state.eventSink(InternalServiceCardSheetEvent.ActionDone)
    }

    if (state.content == SheetContent.None) return
    ModalBottomSheet(
        onDismissRequest = { state.eventSink(InternalServiceCardSheetEvent.Dismiss) },
        // Each content scrolls by itself, below the parts that stay in place.
        scrollable = false,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        containerColor = ElementTheme.colors.bgCanvasDefault,
        contentColor = ElementTheme.colors.textPrimary,
        dragHandle = { DragHandle() },
        modifier = modifier,
    ) {
        // The sheet is a window of its own, which starts again from the app's language.
        ProvideServiceLocale(state.locale) {
            when (val content = state.content) {
                is SheetContent.ConnectQuestion -> ConnectQuestionView(state = content.state)
                is SheetContent.Payment -> PaymentView(
                    state = content.state,
                    canSendReceipt = onSendReceipt != null,
                    modifier = Modifier.imePadding(),
                )
                SheetContent.None -> Unit
            }
        }
    }
}

/** Lower than the platform's own, which takes the height of another row from a sheet that has to show a whole payment. */
@Composable
private fun DragHandle() {
    Box(
        modifier = Modifier
            .padding(top = 16.dp, bottom = 8.dp)
            .size(width = 32.dp, height = 4.dp)
            .background(ElementTheme.colors.iconSecondary, CircleShape)
    )
}

@PreviewsDayNight
@Composable
internal fun ServiceCardSheetViewPreview(
    @PreviewParameter(InternalServiceCardSheetStatePreviewParam::class) state: InternalServiceCardSheetState,
) = ElementPreview(fillMaxSize = true) {
    ServiceCardSheetView(
        state = state,
        onOpenUrl = {},
        onOpenConnectPage = { _, _ -> },
        onSendReceipt = {},
    )
}
