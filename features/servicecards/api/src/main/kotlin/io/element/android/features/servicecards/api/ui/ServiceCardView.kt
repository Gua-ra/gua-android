/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.ui

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.servicecards.api.R
import io.element.android.features.servicecards.api.card.CardIcon
import io.element.android.features.servicecards.api.card.CardReplaces
import io.element.android.features.servicecards.api.card.CardRow
import io.element.android.features.servicecards.api.card.CardStatus
import io.element.android.features.servicecards.api.card.CardTone
import io.element.android.features.servicecards.api.card.CardValue
import io.element.android.features.servicecards.api.card.withNoBreakSpaces
import io.element.android.libraries.designsystem.preview.DAY_MODE_NAME
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.NIGHT_MODE_NAME
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.messageFromOtherBackground
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/**
 * The values a service attached to its message, or the current ones once this account is connected to it.
 * [onSeeCurrentValuesClick] is null where the question that leads to them cannot be asked.
 */
@Composable
fun ServiceCardView(
    state: ServiceCardViewState,
    onSeeCurrentValuesClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** True while the message around the card is a selection toggle. */
    hideActionFromAccessibility: Boolean = false,
) {
    // A card that stands for a quote follows the message's own text, so it needs no heading outside its box.
    val isInsideMessage = state.card.replaces == CardReplaces.Quote
    val refreshAction = refreshAction(state, onSeeCurrentValuesClick)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!isInsideMessage) CardHeader(state, Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .serviceCardBox()
                .clip(RoundedCornerShape(10.dp))
                .semantics { isTraversalGroup = true },
        ) {
            // The refresh row brings its own divider and room.
            Column(modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = if (refreshAction == null) 8.dp else 3.dp)) {
                if (isInsideMessage) InnerCardHeader(state, Modifier.padding(bottom = 5.dp))
                if (state.freshness is CardFreshness.NotAvailable) {
                    NotAvailableContent(state, state.freshness)
                } else {
                    CurrentContent(state)
                }
            }
            refreshAction?.let {
                RefreshButton(it, modifier = if (hideActionFromAccessibility) Modifier.semantics { hideFromAccessibility() } else Modifier)
            }
        }
    }
}

@Composable
private fun CardHeader(state: ServiceCardViewState, modifier: Modifier = Modifier) {
    Column(modifier = modifier.semantics(mergeDescendants = true) { heading() }) {
        state.card.eyebrow?.let { eyebrow ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                eyebrow.icon?.let { icon ->
                    Icon(
                        imageVector = icon.vector(),
                        contentDescription = null,
                        tint = ServiceCardColors.secondaryText,
                        modifier = Modifier.size(16.dp.scaledWithText()),
                    )
                }
                Text(
                    text = eyebrow.text,
                    style = ElementTheme.typography.fontBodyMdMedium,
                    color = ServiceCardColors.secondaryText,
                )
            }
        }
        Text(
            text = state.content.title,
            style = headingStyle(),
            color = ElementTheme.colors.textPrimary,
            modifier = Modifier.padding(top = 1.dp),
        )
        // The caption, such as a start date, no longer applies to a card that is gone.
        state.content.caption?.takeIf { state.freshness !is CardFreshness.NotAvailable }?.let { caption ->
            Text(
                text = caption,
                style = ElementTheme.typography.fontBodyMdRegular,
                color = ServiceCardColors.secondaryText,
            )
        }
    }
}

@Composable
private fun InnerCardHeader(state: ServiceCardViewState, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            heading()
            traversalIndex = ReadingOrder.TITLE
        },
    ) {
        Text(
            text = state.content.title,
            style = ElementTheme.typography.fontBodyMdMedium.copy(fontWeight = FontWeight.SemiBold),
            color = ServiceCardColors.secondaryText,
        )
        state.content.caption?.let { caption ->
            Text(
                text = caption,
                style = ElementTheme.typography.fontBodyMdRegular,
                color = ServiceCardColors.secondaryText,
            )
        }
    }
}

@Composable
private fun CurrentContent(state: ServiceCardViewState) {
    val content = state.content
    if (content.value == null) {
        content.status?.let { StatusHeading(it) }
        content.note?.let { NoteText(it) }
        AgeLine(state.freshness)
    } else {
        ValueSummary(content.value)
        AgeLine(state.freshness)
        StatusLine(
            status = content.status,
            progressText = content.progressText,
            isAboveRows = content.progress == null && content.note == null && content.rows.isNotEmpty(),
        )
        content.progress?.let { ProgressBar(percent = it, isDescribed = content.progressText != null) }
        content.note?.let { NoteText(it, Modifier.padding(top = if (content.progress == null) 0.dp else 5.dp)) }
    }
    CardRows(rows = content.rows, isDimmed = false)
}

/** What the message said about its status is no longer known to be true, so only its values stay. */
@Composable
private fun ColumnScope.NotAvailableContent(state: ServiceCardViewState, freshness: CardFreshness) {
    val content = state.content
    StatusHeading(CardStatus(tone = CardTone.Neutral, text = stringResource(R.string.gua_service_card_unavailable), icon = CardIcon.Info))
    AgeLine(freshness)
    val valueRow = content.value?.let { value ->
        // The rows below say what each amount is for, and beside the amount there is no room to say it twice.
        CardRow(label = value.label.substringBefore('·').trimEnd(), text = value.amount(), detail = value.detail, tone = CardTone.Neutral, isSeparated = false)
    }
    CardRows(rows = (listOfNotNull(valueRow) + content.rows).toImmutableList(), isDimmed = true)
}

@Composable
private fun ValueSummary(value: CardValue) {
    Column(modifier = Modifier.semantics(mergeDescendants = true) { traversalIndex = ReadingOrder.AMOUNT }) {
        ServiceAmountLabel(value.label)
        ServiceAmountText(text = value.amount(), symbol = value.prefix)
        value.detail?.let { detail ->
            Text(
                text = detail,
                style = ElementTheme.typography.fontBodyMdRegular,
                color = ServiceCardColors.secondaryText,
            )
        }
    }
}

private fun CardValue.amount(): String = listOfNotNull(prefix, text).joinToString("\u00A0")

/** Stands in the place of the amount when there is none. */
@Composable
private fun StatusHeading(status: CardStatus) {
    Row(
        modifier = Modifier
            .padding(top = 1.dp, bottom = 3.dp)
            .semantics(mergeDescendants = true) { traversalIndex = ReadingOrder.STATUS },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        status.icon?.let { icon ->
            Icon(
                imageVector = icon.vector(),
                contentDescription = null,
                tint = if (status.tone == CardTone.Positive) ServiceCardColors.positiveIcon else ServiceCardColors.secondaryText,
                modifier = Modifier.size(27.dp.scaledWithText()),
            )
        }
        Text(
            text = status.text,
            style = when (status.tone) {
                CardTone.Positive -> headingStyle()
                else -> ElementTheme.typography.fontHeadingSmMedium.copy(fontWeight = FontWeight.SemiBold)
            },
            color = if (status.tone == CardTone.Attention) ServiceCardColors.attention else ElementTheme.colors.textPrimary,
        )
    }
}

@Composable
private fun StatusLine(status: CardStatus?, progressText: String?, isAboveRows: Boolean) {
    if (status == null && progressText == null) return
    LabelValueRow(
        label = { status?.let { StatusChip(it) } },
        value = {
            progressText?.let {
                Text(
                    text = it,
                    style = ElementTheme.typography.fontBodyMdMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = ServiceCardColors.secondaryText,
                )
            }
        },
        stackedValueAtStart = true,
        modifier = Modifier
            // The divider of the rows brings its own room.
            .padding(top = 5.dp, bottom = if (isAboveRows) 0.dp else 2.dp)
            .semantics(mergeDescendants = true) { traversalIndex = ReadingOrder.STATUS },
    )
}

@Composable
private fun StatusChip(status: CardStatus) {
    val shape = RoundedCornerShape(20.dp)
    Text(
        text = status.text,
        style = ElementTheme.typography.fontBodySmMedium,
        color = status.tone.textColor(),
        modifier = Modifier
            .background(status.tone.backgroundColor(), shape)
            .border(1.dp, if (status.tone == CardTone.Neutral) ServiceCardColors.trackBorder else status.tone.textColor(), shape)
            .padding(horizontal = 11.dp, vertical = 2.dp),
    )
}

@Composable
private fun ProgressBar(percent: Int, isDescribed: Boolean) {
    val fraction = percent / 100f
    Box(
        modifier = Modifier
            .padding(top = 4.dp)
            .fillMaxWidth()
            .height(10.dp)
            .clip(CircleShape)
            .background(ServiceCardColors.track)
            .border(1.dp, ServiceCardColors.trackBorder, CircleShape)
            // The text beside the status already says it.
            .then(if (isDescribed) Modifier.clearAndSetSemantics { } else Modifier.progressSemantics(fraction)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .background(ServiceCardColors.positiveIcon)
        )
    }
}

@Composable
private fun NoteText(note: String, modifier: Modifier = Modifier) {
    Text(
        text = note,
        style = ElementTheme.typography.fontBodyMdRegular,
        color = ElementTheme.colors.textPrimary,
        modifier = modifier.semantics(mergeDescendants = true) { traversalIndex = ReadingOrder.NOTE },
    )
}

@Composable
private fun AgeLine(freshness: CardFreshness?) {
    if (freshness == null) return
    val connected = freshness as? CardFreshness.Connected
    val age = freshness.age.text()
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics(mergeDescendants = true) { traversalIndex = ReadingOrder.NOTE },
    ) {
        Text(
            text = if (connected?.hasFailed == true) stringResource(R.string.gua_service_card_failed, age) else age,
            style = ElementTheme.typography.fontBodyMdRegular,
            color = ServiceCardColors.secondaryText,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (connected?.isReading == true) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(15.dp)
                    .clearAndSetSemantics { },
                color = ServiceCardColors.secondaryText,
                strokeWidth = 2.dp,
            )
        }
    }
}

@Composable
private fun CardAge.text(): String = when (this) {
    is CardAge.MessageDate -> stringResource(R.string.gua_service_card_values_from, date)
    is CardAge.Today -> stringResource(R.string.gua_service_card_updated_today, time)
    is CardAge.Yesterday -> stringResource(R.string.gua_service_card_updated_yesterday, time)
    is CardAge.Earlier -> stringResource(R.string.gua_service_card_updated_on, date)
}

@Composable
private fun CardRows(rows: ImmutableList<CardRow>, isDimmed: Boolean) {
    if (rows.isEmpty()) return
    ServiceCardDivider(Modifier.padding(top = 9.dp, bottom = 3.dp))
    rows.forEachIndexed { index, row ->
        if (row.isSeparated && index > 0) ServiceCardDivider(Modifier.padding(top = 9.dp, bottom = 3.dp))
        CardRowView(row, isDimmed)
    }
}

@Composable
private fun CardRowView(row: CardRow, isDimmed: Boolean) {
    val textStyle = ElementTheme.typography.fontBodyLgRegular
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .semantics(mergeDescendants = true) { traversalIndex = ReadingOrder.ROWS },
        horizontalAlignment = Alignment.End,
    ) {
        LabelValueRow(
            label = {
                Text(
                    text = row.label,
                    style = textStyle,
                    color = if (isDimmed) ServiceCardColors.secondaryText else ElementTheme.colors.textPrimary,
                )
            },
            value = {
                Text(
                    text = row.text,
                    style = if (isDimmed) textStyle else ElementTheme.typography.fontBodyLgMedium,
                    color = if (isDimmed) ServiceCardColors.secondaryText else row.tone.textColor(),
                    textAlign = TextAlign.End,
                )
            },
        )
        row.detail?.let { RowDetail(it) }
    }
}

/** No-break spaces hold the parts of a detail together. A part wider than the card would break inside a word, so its words are let go. */
@Composable
private fun RowDetail(detail: String) {
    val style = ElementTheme.typography.fontBodyMdRegular
    val textMeasurer = rememberTextMeasurer()
    BoxWithConstraints(contentAlignment = Alignment.CenterEnd) {
        val fits = remember(detail, style, textMeasurer, constraints.maxWidth) {
            detail.split(' ', '\n').all { part -> textMeasurer.measure(part, style, softWrap = false).size.width <= constraints.maxWidth }
        }
        Text(
            text = if (fits) detail else detail.replace('\u00A0', ' ').withNoBreakSpaces(),
            style = style,
            color = ServiceCardColors.secondaryText,
            textAlign = TextAlign.End,
        )
    }
}

private data class RefreshAction(@StringRes val text: Int, val isEnabled: Boolean, val onClick: () -> Unit)

private fun refreshAction(state: ServiceCardViewState, onSeeCurrentValuesClick: (() -> Unit)?): RefreshAction? = when (val freshness = state.freshness) {
    is CardFreshness.NotConnected -> onSeeCurrentValuesClick?.let {
        RefreshAction(text = R.string.gua_service_card_see_current_values, isEnabled = true, onClick = it)
    }
    is CardFreshness.Connected -> if (freshness.hasFailed) {
        RefreshAction(
            text = R.string.gua_service_card_try_again,
            isEnabled = !freshness.isReading,
            onClick = { state.eventSink(ServiceCardViewEvent.TryAgain) },
        )
    } else {
        null
    }
    is CardFreshness.NotAvailable,
    null -> null
}

@Composable
private fun RefreshButton(action: RefreshAction, modifier: Modifier = Modifier) {
    val color = if (action.isEnabled) ElementTheme.colors.textLinkExternal else ServiceCardColors.secondaryText
    ServiceCardDivider()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics { traversalIndex = ReadingOrder.ACTION }
            .clickable(enabled = action.isEnabled, role = Role.Button, onClick = action.onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = CompoundIcons.Restart(),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(20.dp.scaledWithText()),
        )
        Text(
            text = stringResource(action.text),
            style = ElementTheme.typography.fontBodyLgMedium,
            color = color,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** Large text stands closer together than the type scale sets it. */
@Composable
private fun headingStyle(): TextStyle = ElementTheme.typography.fontHeadingMdBold.copy(letterSpacing = (-0.01).em)

@Composable
private fun CardTone.textColor(): Color = when (this) {
    CardTone.Neutral -> ElementTheme.colors.textPrimary
    CardTone.Attention -> ServiceCardColors.attention
    CardTone.Progress -> ServiceCardColors.progress
    CardTone.Positive -> ServiceCardColors.positive
}

@Composable
private fun CardTone.backgroundColor(): Color = when (this) {
    CardTone.Neutral -> Color.Transparent
    CardTone.Attention -> ServiceCardColors.attentionBackground
    CardTone.Progress -> ServiceCardColors.progressBackground
    CardTone.Positive -> ServiceCardColors.positiveBackground
}

/** A screen reader hears the status before the amount, although it stands below it. */
private object ReadingOrder {
    const val TITLE = 0f
    const val STATUS = 1f
    const val AMOUNT = 2f
    const val NOTE = 3f
    const val ROWS = 4f
    const val ACTION = 5f
}

@PreviewsDayNight
@Composable
internal fun ServiceCardViewPreview(@PreviewParameter(ServiceCardViewStatePreviewParam::class) state: ServiceCardViewState) = ElementPreview {
    ServiceCardView(
        state = state,
        onSeeCurrentValuesClick = {},
        modifier = Modifier
            .width(296.dp)
            .background(ElementTheme.colors.messageFromOtherBackground)
            .padding(8.dp),
    )
}

@Preview(name = DAY_MODE_NAME, heightDp = 1000, fontScale = 2f)
@Preview(name = NIGHT_MODE_NAME, heightDp = 1000, fontScale = 2f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
internal fun ServiceCardViewLargeTextPreview(@PreviewParameter(ServiceCardViewStatePreviewParam::class, limit = 5) state: ServiceCardViewState) {
    ServiceCardViewPreview(state)
}

@Preview
@Composable
internal fun ServiceCardViewA11yPreview() = ElementPreview {
    ServiceCardView(state = aServiceCardViewState(freshness = aConnectedCard(hasFailed = true)), onSeeCurrentValuesClick = {})
}
