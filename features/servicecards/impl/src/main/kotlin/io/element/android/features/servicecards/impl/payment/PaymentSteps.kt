/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.servicecards.api.payment.OptionAmount
import io.element.android.features.servicecards.api.payment.PaymentOffer
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.features.servicecards.api.payment.PaymentSheetText
import io.element.android.features.servicecards.api.ui.ServiceCardColors
import io.element.android.features.servicecards.api.ui.ServiceErrorLine
import io.element.android.features.servicecards.api.ui.ServiceNotice
import io.element.android.features.servicecards.impl.R
import io.element.android.libraries.designsystem.theme.components.Button
import io.element.android.libraries.designsystem.theme.components.ButtonSize
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.OutlinedButton
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.qrcode.QrCodeImage
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.features.servicecards.api.R as ApiR

/** What a QR code can hold with the encoder's defaults. */
private const val MAX_QR_CODE_BYTES = 2953

/** Whether another device can read the code from this screen. The code is ASCII, so each character is one byte. */
internal fun PaymentCode?.fitsInQrCode(): Boolean = this == null || value.length <= MAX_QR_CODE_BYTES

@Composable
internal fun ColumnScope.LoadingStep(sheet: PaymentSheet?) {
    // The last option has no amount of its own.
    for ((labelWidth, amountWidth) in listOf(84.dp to 86.dp, 112.dp to 86.dp, 100.dp to 86.dp, 176.dp to 0.dp)) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(bottom = 8.dp)
                .fillMaxWidth()
                .border(1.dp, ServiceCardColors.trackBorder, RowShape)
                .heightIn(min = 60.dp)
                .padding(start = 15.dp, end = 9.dp),
        ) {
            TextPlaceholder(width = labelWidth, height = 17.dp)
            TextPlaceholder(width = amountWidth, height = 17.dp)
        }
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(start = 2.dp, end = 2.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        CircularProgressIndicator(
            modifier = Modifier
                .size(20.dp)
                .clearAndSetSemantics { },
            color = ElementTheme.colors.iconSecondary,
            strokeWidth = 2.5.dp,
        )
        DetailText(sheet?.texts?.get(PaymentSheetText.ChooseLoading) ?: stringResource(CommonStrings.common_loading))
    }
}

/** The service's own texts are not known when their request is the one that failed. */
@Composable
internal fun ColumnScope.UnavailableStep(state: PaymentState) {
    val texts = state.sheet?.texts
    Standing(
        icon = CompoundIcons.Offline(),
        title = texts?.get(PaymentSheetText.UnavailableTitle) ?: stringResource(R.string.gua_service_payment_unavailable_title),
        text = texts?.get(PaymentSheetText.UnavailableText) ?: stringResource(R.string.gua_service_payment_unavailable_message),
    )
    Button(
        text = texts?.get(PaymentSheetText.Retry) ?: stringResource(ApiR.string.gua_service_card_try_again),
        onClick = { state.eventSink(PaymentEvent.Retry) },
        maxLines = 3,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Nothing to pay: the service says why, and only its page has more. */
@Composable
internal fun ColumnScope.SettledStep(state: PaymentState, sheet: PaymentSheet) {
    val offer = state.offer ?: return
    Standing(icon = CompoundIcons.Info(), title = offer.message ?: offer.title, text = offer.detail)
    OutlinedButton(
        text = sheet.texts[PaymentSheetText.OpenPortal],
        onClick = { state.eventSink(PaymentEvent.OpenPortal) },
        leadingIcon = IconSource.Vector(CompoundIcons.PopOut()),
        maxLines = 3,
        modifier = Modifier
            .fillMaxWidth()
            .outlineOnSheet(),
    )
}

/** Stands in the place of the options when there is nothing to choose. */
@Composable
private fun Standing(icon: ImageVector, title: String, text: String?) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 32.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .padding(bottom = 14.dp)
                .size(56.dp)
                .background(ElementTheme.colors.bgSubtleSecondary, RoundedCornerShape(16.dp)),
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = ElementTheme.colors.iconSecondary, modifier = Modifier.size(30.dp))
        }
        Text(
            text = title,
            style = ElementTheme.typography.fontHeadingMdBold.copy(letterSpacing = (-0.01).em, lineBreak = LineBreak.Heading),
            color = ElementTheme.colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        text?.let {
            Text(
                text = it,
                style = ElementTheme.typography.fontBodyLgRegular.copy(lineBreak = LineBreak.Heading),
                color = ServiceCardColors.secondaryText,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
internal fun ColumnScope.ChooseStep(state: PaymentState, sheet: PaymentSheet, canSendReceipt: Boolean) {
    val offer = state.offer ?: return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OfferNotices(state, offer, sheet, canSendReceipt)
        offer.options.forEach { option ->
            PaymentRowButton(
                label = option.label,
                detail = option.detail,
                amount = (option.amount as? OptionAmount.Fixed)?.let { sheet.format(it.minor) },
                note = option.note,
                onClick = { state.eventSink(PaymentEvent.SelectOption(option)) },
            )
        }
        offer.payFirst?.let { payFirst ->
            ServiceNotice(
                text = AnnotatedString(payFirst.text),
                link = {
                    PaymentLink(
                        text = payFirst.action,
                        icon = CompoundIcons.ChevronRight(),
                        onClick = { state.eventSink(PaymentEvent.PayFirstCard) },
                    )
                },
            )
        }
        DetailText(
            text = sheet.texts.with(PaymentSheetText.Updated, state.updatedTime),
            modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 2.dp),
        )
    }
}

@Composable
private fun DetailText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = ElementTheme.typography.fontBodyMdRegular,
        color = ServiceCardColors.secondaryText,
        modifier = modifier,
    )
}

@Composable
private fun ColumnScope.OfferNotices(state: PaymentState, offer: PaymentOffer, sheet: PaymentSheet, canSendReceipt: Boolean) {
    state.changeMessage?.let { message ->
        ServiceNotice(
            text = remember(message) { message.withBoldAmounts() },
            modifier = Modifier
                .padding(bottom = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    offer.message?.let { BodyText(it) }
    offer.detail?.let { BodyText(it) }
    offer.notice?.let { notice -> ServiceNotice(text = AnnotatedString(notice.text), icon = notice.icon, modifier = Modifier.padding(bottom = 4.dp)) }
    offer.warning?.let { warning ->
        ServiceNotice(
            text = rememberWithBoldStart(warning.text, sheet.locale),
            isWarning = true,
            modifier = Modifier.padding(bottom = 4.dp),
            action = warning.action?.takeIf { canSendReceipt }?.let { action ->
                {
                    // The notice keeps other touch targets away from this one.
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                        SendReceiptButton(
                            text = action,
                            state = state,
                            size = ButtonSize.Medium,
                            modifier = Modifier
                                .padding(top = 10.dp)
                                .background(ElementTheme.colors.bgCanvasDefault, CircleShape),
                        )
                    }
                }
            },
        )
    }
}

@Composable
internal fun ColumnScope.AmountStep(state: PaymentState, sheet: PaymentSheet) {
    val max = sheet.format(state.maxMinor)
    AmountField(state, sheet)
    if (state.isAmountTooHigh) {
        ServiceErrorLine(sheet.texts.with(PaymentSheetText.AmountTooHigh, max), Modifier.padding(top = 8.dp))
    } else {
        DetailText(sheet.texts.with(PaymentSheetText.AmountHint, max), Modifier.padding(start = 2.dp, end = 2.dp, top = 8.dp))
    }
    Button(
        text = sheet.texts[PaymentSheetText.Continue],
        onClick = { state.eventSink(PaymentEvent.ConfirmAmount) },
        enabled = state.minor != null,
        maxLines = 3,
        modifier = Modifier
            .padding(top = 14.dp)
            .fillMaxWidth(),
    )
}

@Composable
private fun AmountField(state: PaymentState, sheet: PaymentSheet) {
    val focusRequester = remember { FocusRequester() }
    var isFocused by remember { mutableStateOf(false) }
    val label = sheet.texts[PaymentSheetText.AmountTitleShort]
    if (!LocalInspectionMode.current) {
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
    }
    BasicTextField(
        value = state.amountText,
        onValueChange = { state.eventSink(PaymentEvent.ChangeAmount(it)) },
        singleLine = true,
        textStyle = ElementTheme.typography.fontHeadingLgBold.copy(color = ElementTheme.colors.textPrimary),
        cursorBrush = SolidColor(ElementTheme.colors.textLinkExternal),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (state.minor != null) state.eventSink(PaymentEvent.ConfirmAmount) }),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .onFocusChanged { isFocused = it.isFocused }
            .semantics { contentDescription = label },
    ) { field ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .background(ElementTheme.colors.bgSubtleSecondary, RowShape)
                .border(
                    width = 2.dp,
                    color = when {
                        state.isAmountTooHigh -> ServiceCardColors.error
                        isFocused -> ElementTheme.colors.textLinkExternal
                        else -> ServiceCardColors.trackBorder
                    },
                    shape = RowShape,
                )
                .padding(horizontal = 16.dp, vertical = 13.dp),
        ) {
            Text(
                text = sheet.currencySymbol,
                style = ElementTheme.typography.fontBodyMdMedium.copy(fontWeight = FontWeight.SemiBold),
                color = ServiceCardColors.secondaryText,
                modifier = Modifier.clearAndSetSemantics { },
            )
            Box(modifier = Modifier.weight(1f)) { field() }
        }
    }
}

@Composable
internal fun ColumnScope.OtherDeviceStep(state: PaymentState, sheet: PaymentSheet, canSendReceipt: Boolean) {
    val code = state.code ?: return
    PaymentAmountBox(
        sheet = sheet,
        label = PaymentSheetText.PayLabel,
        details = state.details,
        hasBalance = state.leavesBalance,
        widestBalance = state.maxMinor,
    )
    // Black on white in every theme: another camera may not read a dark code.
    Box(
        modifier = Modifier
            .padding(vertical = 12.dp)
            .align(Alignment.CenterHorizontally)
            .border(1.dp, ElementTheme.colors.separatorPrimary, RoundedCornerShape(6.dp))
            .background(Color.White, RoundedCornerShape(6.dp))
            // The image has the quiet zone of the code around it.
            .padding(4.dp),
    ) {
        QrCodeImage(data = code.value, modifier = Modifier.size(200.dp))
    }
    BodyText(sheet.texts[PaymentSheetText.Scan], Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    Text(
        text = sheet.texts[PaymentSheetText.Check],
        style = ElementTheme.typography.fontBodyMdMedium.copy(fontWeight = FontWeight.SemiBold, lineBreak = LineBreak.Heading),
        color = ElementTheme.colors.textPrimary,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth(),
    )
    PaymentCodeByHand(state, sheet, Modifier.padding(top = 10.dp), isSection = true)
    if (canSendReceipt) SendReceiptButton(sheet.texts[PaymentSheetText.SendReceipt], state, Modifier.padding(top = 12.dp))
}

/** After an app opened, after a long absence, or after the code expired. It asks, and never says that something was paid. */
@Composable
internal fun ColumnScope.ReturnStep(state: PaymentState, sheet: PaymentSheet, canSendReceipt: Boolean) {
    val isExpired = state.step == PaymentStep.Expired
    val text = when {
        isExpired -> PaymentSheetText.Expired
        // The service adds a note when it will check the receipt by hand.
        state.details?.note != null -> PaymentSheetText.ReturnTextManual
        else -> PaymentSheetText.ReturnText
    }
    PaymentAmountBox(sheet = sheet, label = PaymentSheetText.ReturnAmountLabel, details = state.details)
    Text(
        text = sheet.texts[text],
        style = ElementTheme.typography.fontBodyLgRegular.copy(lineBreak = LineBreak.Paragraph),
        color = ElementTheme.colors.textPrimary,
        modifier = Modifier.padding(top = 12.dp, bottom = 14.dp),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (canSendReceipt) SendReceiptButton(sheet.texts[PaymentSheetText.SendReceipt], state, isPrimary = true)
        OutlinedButton(
            text = sheet.texts[if (isExpired) PaymentSheetText.NewCode else PaymentSheetText.NotPaid],
            onClick = { state.eventSink(if (isExpired) PaymentEvent.RequestNewCode else PaymentEvent.NotPaid) },
            maxLines = 3,
            modifier = Modifier
                .fillMaxWidth()
                .outlineOnSheet(),
        )
    }
}
