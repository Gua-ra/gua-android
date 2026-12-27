/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.features.servicecards.api.payment.PaymentSheetText
import io.element.android.features.servicecards.api.ui.LabelValueRow
import io.element.android.features.servicecards.api.ui.ServiceAmountLabel
import io.element.android.features.servicecards.api.ui.ServiceAmountText
import io.element.android.features.servicecards.api.ui.ServiceCardColors
import io.element.android.features.servicecards.api.ui.ServiceCardDivider
import io.element.android.features.servicecards.api.ui.serviceCardBox
import io.element.android.libraries.designsystem.theme.components.Button
import io.element.android.libraries.designsystem.theme.components.ButtonSize
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.OutlinedButton
import io.element.android.libraries.designsystem.theme.components.Text
import java.text.BreakIterator
import java.util.Locale

internal val RowShape = RoundedCornerShape(10.dp)
private val CodeShape = RoundedCornerShape(8.dp)

@Composable
internal fun BodyText(text: String, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    Text(
        text = text,
        style = ElementTheme.typography.fontBodyMdRegular.copy(lineBreak = LineBreak.Heading),
        color = ElementTheme.colors.textPrimary,
        textAlign = textAlign,
        modifier = modifier,
    )
}

/** How much, and to whom. What is not known yet leaves a gap, so that nothing moves when it arrives. */
@Composable
internal fun PaymentAmountBox(
    sheet: PaymentSheet,
    label: PaymentSheetText,
    details: PaymentDetails?,
    modifier: Modifier = Modifier,
    /** Whether to say what is open before and after this payment. Once the person may have paid, neither is certain. */
    hasBalance: Boolean = false,
    /** The largest balance this payment can show. Both rows keep its width before and after the code arrives. */
    widestBalance: Long = 0,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .serviceCardBox()
            // Nothing in it is known yet, and the button below says that the code is on its way.
            .then(if (details == null) Modifier.clearAndSetSemantics { } else Modifier)
            .padding(start = 15.dp, end = 15.dp, top = 13.dp, bottom = 12.dp),
    ) {
        if (hasBalance) {
            BalanceRow(sheet, PaymentSheetText.BalanceLabel, details?.balance?.open, widestBalance)
            ServiceCardDivider(Modifier.padding(top = 7.dp, bottom = 9.dp))
        }
        Column(modifier = Modifier.semantics(mergeDescendants = true) { }) {
            ServiceAmountLabel(sheet.texts[label])
            if (details != null) {
                ServiceAmountText(text = sheet.format(details.minor), symbol = sheet.currencySymbol)
            } else {
                AmountPlaceholder()
            }
        }
        ServiceCardDivider(Modifier.padding(top = 9.dp, bottom = 7.dp))
        if (hasBalance) {
            BalanceRow(sheet, PaymentSheetText.AfterLabel, details?.balance?.after, widestBalance)
            Text(
                text = sheet.texts[PaymentSheetText.AfterNote],
                style = ElementTheme.typography.fontBodySmRegular.copy(lineBreak = LineBreak.Heading),
                color = ServiceCardColors.secondaryText,
                modifier = Modifier.padding(top = 2.dp),
            )
            ServiceCardDivider(Modifier.padding(vertical = 7.dp))
        }
        BoxRow(sheet.texts[PaymentSheetText.PayeeLabel]) { Payee(details) }
    }
}

/** A screen reader says the label and its value as one. */
@Composable
private fun BoxRow(label: String, value: @Composable () -> Unit) {
    LabelValueRow(
        label = {
            Text(
                text = label,
                style = ElementTheme.typography.fontBodyMdRegular,
                color = ServiceCardColors.secondaryText,
            )
        },
        value = value,
        verticalAlignment = Alignment.Top,
        modifier = Modifier.semantics(mergeDescendants = true) { },
    )
}

/**
 * The value takes the width of [widest] with or without its amount, so the row breaks the same way when the amount arrives,
 * whatever the text size and the width of the screen.
 */
@Composable
internal fun BalanceRow(sheet: PaymentSheet, label: PaymentSheetText, minor: Long?, widest: Long) {
    BoxRow(sheet.texts[label]) {
        val style = ElementTheme.typography.fontBodyMdMedium
        Box(contentAlignment = Alignment.CenterEnd) {
            InvisibleText(text = sheet.format(widest), style = style)
            if (minor != null) {
                Text(text = sheet.format(minor), style = style, color = ElementTheme.colors.textPrimary, textAlign = TextAlign.End)
            } else {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .wrapContentHeight()
                        .height(15.dp)
                        .background(ServiceCardColors.divider, RoundedCornerShape(6.dp)),
                )
            }
        }
    }
}

@Composable
internal fun TextPlaceholder(width: Dp, height: Dp, modifier: Modifier = Modifier, color: Color = ElementTheme.colors.bgSubtlePrimary) {
    Box(
        modifier = modifier
            .size(width = width, height = height)
            .background(color, RoundedCornerShape(6.dp))
    )
}

/** Takes the place of [text] without showing it. With nonlinear font scaling, a line is taller than its line height converted alone. */
@Composable
private fun InvisibleText(text: String, style: TextStyle) {
    Text(text = text, style = style, color = Color.Transparent, modifier = Modifier.clearAndSetSemantics { })
}

@Composable
private fun AmountPlaceholder() {
    Box(contentAlignment = Alignment.CenterStart) {
        InvisibleText(text = " ", style = ElementTheme.typography.fontHeadingXlBold)
        TextPlaceholder(width = 170.dp, height = 24.dp, color = ServiceCardColors.divider)
    }
}

@Composable
private fun Payee(details: PaymentDetails?) {
    Column(horizontalAlignment = Alignment.End) {
        if (details == null) {
            // The two lines of the name and the bank.
            Box(contentAlignment = Alignment.CenterEnd) {
                InvisibleText(text = " ", style = ElementTheme.typography.fontBodyMdMedium)
                TextPlaceholder(width = 120.dp, height = 15.dp, color = ServiceCardColors.divider)
            }
            InvisibleText(text = " ", style = ElementTheme.typography.fontBodyMdRegular)
        } else {
            Text(
                text = details.payeeName,
                style = ElementTheme.typography.fontBodyMdMedium,
                color = ElementTheme.colors.textPrimary,
                textAlign = TextAlign.End,
            )
            Text(
                text = details.payeeBank,
                style = ElementTheme.typography.fontBodyMdRegular,
                color = ServiceCardColors.secondaryText,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
internal fun PaymentRowButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    amount: String? = null,
    note: String? = null,
    labelWeight: FontWeight = FontWeight.Medium,
    leadingContent: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RowShape)
            .border(1.dp, ServiceCardColors.trackBorder, RowShape)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(start = 15.dp, end = 9.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leadingContent?.invoke()
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LabelValueRow(
                label = {
                    Column {
                        Text(
                            text = label,
                            style = ElementTheme.typography.fontBodyLgMedium.copy(fontWeight = labelWeight),
                            color = ElementTheme.colors.textPrimary,
                        )
                        detail?.let {
                            Text(
                                text = it,
                                style = ElementTheme.typography.fontBodyMdRegular,
                                color = ServiceCardColors.secondaryText,
                            )
                        }
                    }
                },
                value = {
                    amount?.let {
                        Text(
                            text = it,
                            style = ElementTheme.typography.fontBodyLgRegular.copy(fontWeight = FontWeight.SemiBold),
                            color = ElementTheme.colors.textPrimary,
                        )
                    }
                },
                stackedValueAtStart = true,
            )
            note?.let {
                Text(
                    text = it,
                    style = ElementTheme.typography.fontBodySmRegular,
                    color = ServiceCardColors.secondaryText,
                )
            }
        }
        Icon(
            imageVector = CompoundIcons.ChevronRight(),
            contentDescription = null,
            tint = ElementTheme.colors.iconSecondary,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** An action below or inside something else. A quiet one is there for the few who need it. */
@Composable
internal fun PaymentLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconSize: Dp = 20.dp,
    weight: FontWeight = FontWeight.Medium,
    isQuiet: Boolean = false,
) {
    Row(
        modifier = modifier
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = if (isQuiet) ElementTheme.typography.fontBodyMdRegular else ElementTheme.typography.fontBodyMdMedium.copy(fontWeight = weight),
            color = if (isQuiet) ServiceCardColors.secondaryText else ElementTheme.colors.textLinkExternal,
            textDecoration = if (isQuiet) TextDecoration.Underline else null,
            modifier = Modifier.weight(1f, fill = false),
        )
        icon?.let {
            Icon(
                imageVector = it,
                contentDescription = null,
                tint = ElementTheme.colors.textLinkExternal,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/** Shows the code on request, for a copy by hand. A [isSection] stands below a line and takes the whole width. */
@Composable
internal fun PaymentCodeByHand(state: PaymentState, sheet: PaymentSheet, modifier: Modifier = Modifier, isSection: Boolean = false) {
    val code = state.code ?: return
    Column(modifier = modifier) {
        val text = sheet.texts[if (state.isCodeShown) PaymentSheetText.HideCode else PaymentSheetText.ShowCode]
        val icon = if (state.isCodeShown) CompoundIcons.ChevronUp() else CompoundIcons.ChevronDown()
        val onClick = { state.eventSink(PaymentEvent.ToggleCode) }
        if (isSection) CodeSectionTitle(text, icon, onClick) else PaymentLink(text = text, icon = icon, onClick = onClick)
        if (state.isCodeShown) {
            SelectionContainer(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ElementTheme.colors.bgSubtleSecondary, CodeShape)
                    .border(1.dp, ServiceCardColors.trackBorder, CodeShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    text = code.value,
                    style = ElementTheme.typography.fontBodySmRegular.copy(fontFamily = FontFamily.Monospace),
                    color = ElementTheme.colors.textPrimary,
                )
            }
            BodyText(sheet.texts[PaymentSheetText.HoldToCopy], Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun CodeSectionTitle(text: String, icon: ImageVector, onClick: () -> Unit) {
    HorizontalDivider(color = ElementTheme.colors.borderInteractiveSecondary)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = ElementTheme.typography.fontBodyLgMedium,
            color = ElementTheme.colors.textLinkExternal,
            modifier = Modifier.weight(1f),
        )
        Icon(imageVector = icon, contentDescription = null, tint = ElementTheme.colors.textLinkExternal, modifier = Modifier.size(22.dp))
    }
}

/** On the sheet the outline needs more contrast than in the bubble of a message. */
@Composable
internal fun Modifier.outlineOnSheet(): Modifier = border(1.dp, ServiceCardColors.trackBorder, CircleShape)

@Composable
internal fun SendReceiptButton(
    text: String,
    state: PaymentState,
    modifier: Modifier = Modifier,
    isPrimary: Boolean = false,
    size: ButtonSize = ButtonSize.Large,
) {
    val icon = IconSource.Vector(CompoundIcons.Attachment())
    val onClick = { state.eventSink(PaymentEvent.SendReceipt) }
    if (isPrimary) {
        Button(text = text, onClick = onClick, size = size, leadingIcon = icon, maxLines = 3, modifier = modifier.fillMaxWidth())
    } else {
        OutlinedButton(
            text = text,
            onClick = onClick,
            size = size,
            leadingIcon = icon,
            maxLines = 3,
            modifier = modifier
                .fillMaxWidth()
                .outlineOnSheet(),
        )
    }
}

/** What to know first stands out; the rest of a notice explains it. */
@Composable
internal fun rememberWithBoldStart(text: String, locale: Locale): AnnotatedString = remember(text, locale) {
    val firstSentence = BreakIterator.getSentenceInstance(locale).apply { setText(text) }.following(0)
    buildAnnotatedString {
        append(text)
        addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), 0, if (firstSentence == BreakIterator.DONE) text.length else firstSentence)
    }
}

/** An amount that changed is what to look at. */
internal fun String.withBoldAmounts(): AnnotatedString = buildAnnotatedString {
    append(this@withBoldAmounts)
    for (amount in AMOUNT.findAll(this@withBoldAmounts)) addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), amount.range.first, amount.range.last + 1)
}

/** A number with its currency sign, held together by no-break spaces, and without the punctuation after it. */
private val AMOUNT = Regex("""[^\s\u00A0\d\p{P}]*\p{Sc}\u00A0?\d[\d.,]*(?<=\d)|\d[\d.,]*\u00A0?\p{Sc}""")
