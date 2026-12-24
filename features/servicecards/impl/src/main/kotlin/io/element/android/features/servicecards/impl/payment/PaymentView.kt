/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.servicecards.api.card.withNoBreakSpaces
import io.element.android.features.servicecards.api.payment.PaymentSheetText
import io.element.android.features.servicecards.api.ui.ServiceCardColors
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.preview.DAY_MODE_NAME
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.NIGHT_MODE_NAME
import io.element.android.libraries.designsystem.theme.components.Surface
import io.element.android.libraries.designsystem.theme.components.Text

/** The content of the payment sheet. The drag handle and the system's back gesture close it. */
@Composable
fun PaymentView(
    state: PaymentState,
    canSendReceipt: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        PaymentTitle(state)
        // Every step starts at its top.
        key(state.step) {
            val scrollState = rememberScrollState()
            var amountEnd by remember { mutableIntStateOf(Int.MAX_VALUE) }
            val isAmountPassed by remember { derivedStateOf { scrollState.value > amountEnd } }
            Box(modifier = Modifier.weight(1f, fill = false)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                ) {
                    PaymentReference(state)
                    PaymentStepContent(
                        state = state,
                        canSendReceipt = canSendReceipt,
                        onPlaceAmount = { amountEnd = it.boundsInParent().bottom.toInt() },
                    )
                }
                if (isAmountPassed && state.step == PaymentStep.Pay) PinnedAmount(state)
            }
        }
    }
}

@Composable
private fun PaymentTitle(state: PaymentState) {
    val texts = state.sheet?.texts
    val title = when (state.step) {
        PaymentStep.Loading,
        PaymentStep.Choose -> texts?.get(PaymentSheetText.Choose)
        PaymentStep.Amount -> texts?.get(PaymentSheetText.AmountTitleShort)
        PaymentStep.Pay,
        PaymentStep.Unavailable -> texts?.get(PaymentSheetText.Title)
        PaymentStep.OtherDevice -> texts?.get(PaymentSheetText.OtherDevice)
        PaymentStep.Return,
        PaymentStep.Expired -> texts?.get(PaymentSheetText.ReturnTitle)
        PaymentStep.Settled -> null
    } ?: state.cardTitle.orEmpty()
    Row(
        // The arrow, and not the space around it, lines up with the texts below.
        modifier = Modifier
            .padding(start = if (state.canGoBack) 4.dp else 16.dp, end = 16.dp, bottom = 2.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.canGoBack && texts != null) {
            BackButton(onClick = { state.eventSink(PaymentEvent.Back) }, contentDescription = texts[PaymentSheetText.Back])
        }
        Text(
            text = title,
            style = ElementTheme.typography.fontHeadingSmMedium,
            color = ElementTheme.colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
    }
}

/** What the title is about. It scrolls with the step, which needs the room at a large text size. */
@Composable
private fun PaymentReference(state: PaymentState) {
    val reference = when (state.step) {
        PaymentStep.Loading,
        PaymentStep.Choose -> state.cardTitle.takeIf { state.sheet != null }
        PaymentStep.Amount -> listOfNotNull(state.cardTitle, state.option?.label).joinToString(" · ").withNoBreakSpaces()
        PaymentStep.Pay,
        PaymentStep.OtherDevice,
        PaymentStep.Return,
        PaymentStep.Expired -> state.details?.reference ?: state.cardTitle
        PaymentStep.Settled,
        PaymentStep.Unavailable -> null
    } ?: return
    val isAmountNext = state.step in listOf(PaymentStep.Pay, PaymentStep.OtherDevice, PaymentStep.Return, PaymentStep.Expired)
    Text(
        text = reference,
        // What the amount below is for.
        style = (if (isAmountNext) ElementTheme.typography.fontBodyMdMedium else ElementTheme.typography.fontBodyMdRegular)
            .copy(lineBreak = LineBreak.Heading),
        color = ServiceCardColors.secondaryText,
        modifier = Modifier.padding(bottom = if (isAmountNext) 8.dp else 12.dp),
    )
}

private val PaymentState.cardTitle: String? get() = offer?.title ?: title

/** Keeps what is paid, and to whom, beside the buttons of a long step. */
@Composable
private fun PinnedAmount(state: PaymentState) {
    val sheet = state.sheet ?: return
    val details = state.details ?: return
    // Unlike a plain background, a surface takes the tint that the sheet has in the dark theme.
    Surface(
        color = ElementTheme.colors.bgCanvasDefault,
        modifier = Modifier
            .fillMaxWidth()
            // The box above the steps already says it.
            .clearAndSetSemantics { },
    ) {
        Column {
            FlowRow(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 5.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = sheet.format(details.minor),
                    style = ElementTheme.typography.fontBodyLgRegular.copy(fontWeight = FontWeight.Bold),
                    color = ElementTheme.colors.textPrimary,
                )
                BodyText(details.payeeName)
            }
            HorizontalDivider(color = ServiceCardColors.trackBorder, modifier = Modifier.padding(horizontal = 16.dp))
        }
    }
}

@Composable
private fun ColumnScope.PaymentStepContent(state: PaymentState, canSendReceipt: Boolean, onPlaceAmount: (LayoutCoordinates) -> Unit) {
    val sheet = state.sheet
    if (sheet == null) {
        if (state.step == PaymentStep.Unavailable) UnavailableStep(state) else LoadingStep(sheet = null)
        return
    }
    when (state.step) {
        PaymentStep.Loading -> LoadingStep(sheet)
        PaymentStep.Unavailable -> UnavailableStep(state)
        PaymentStep.Settled -> SettledStep(state, sheet)
        PaymentStep.Choose -> ChooseStep(state, sheet, canSendReceipt)
        PaymentStep.Amount -> AmountStep(state, sheet)
        PaymentStep.Pay -> PayStep(state, sheet, onPlaceAmount)
        PaymentStep.OtherDevice -> OtherDeviceStep(state, sheet, canSendReceipt)
        PaymentStep.Return,
        PaymentStep.Expired -> ReturnStep(state, sheet, canSendReceipt)
    }
}

@Preview(name = DAY_MODE_NAME, heightDp = 1000)
@Preview(name = NIGHT_MODE_NAME, heightDp = 1000, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
internal fun PaymentViewPreview(@PreviewParameter(PaymentStatePreviewParam::class) state: PaymentState) = ElementPreview {
    PaymentView(state = state, canSendReceipt = true)
}

@Preview(name = DAY_MODE_NAME, heightDp = 2200, fontScale = 2f)
@Preview(name = NIGHT_MODE_NAME, heightDp = 2200, fontScale = 2f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
internal fun PaymentViewLargeTextPreview(@PreviewParameter(LargeTextPaymentStatePreviewParam::class) state: PaymentState) = ElementPreview {
    PaymentView(state = state, canSendReceipt = true)
}
