/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components.event

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.messages.impl.timeline.actions.MessageAction
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextContent
import io.element.android.features.messages.impl.timeline.servicecards.MessageServiceCard
import io.element.android.features.servicecards.api.sheet.ConnectReason
import io.element.android.features.servicecards.api.sheet.LocalServiceCardSheetSink
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetEvent
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetTarget
import io.element.android.features.servicecards.api.ui.CardPayAction
import io.element.android.features.servicecards.api.ui.ProvideServiceLocale
import io.element.android.features.servicecards.api.ui.ServiceCardView
import io.element.android.features.servicecards.api.ui.ServiceCardViewState
import io.element.android.libraries.designsystem.theme.components.Button
import io.element.android.libraries.designsystem.theme.components.ButtonSize
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.OutlinedButton
import io.element.android.wysiwyg.link.Link
import kotlinx.collections.immutable.ImmutableList

/** One child for the bubble's column, which would otherwise compose the card twice to give its children one width. */
@Composable
fun TimelineItemServiceCardView(
    state: ServiceCardViewState,
    message: MessageServiceCard,
    actions: ImmutableList<MessageAction>,
    onLinkClick: (Link) -> Unit,
    onLinkLongClick: (Link) -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    hideActionsFromAccessibility: Boolean = false,
) {
    // Null on a screen that has no sheet: the pay button then opens its page.
    val sheetSink = LocalServiceCardSheetSink.current
    val target = sheetTarget(state, message, actions)
    ProvideServiceLocale(message.locale) {
        Column(modifier = modifier.widthIn(max = MAX_WIDTH).fillMaxWidth()) {
            message.textAbove?.let { text -> TextAbove(text, onLinkClick, onLinkLongClick) }
            ServiceCardView(
                state = state,
                onSeeCurrentValuesClick = if (sheetSink != null && target != null) {
                    { sheetSink(ServiceCardSheetEvent.AskToConnect(target, ConnectReason.SeeCurrentValues)) }
                } else {
                    null
                },
                modifier = Modifier.longClickOverButtons(onLongClick),
                hideActionFromAccessibility = hideActionsFromAccessibility,
            )
            ServiceCardButtons(
                state = state,
                actions = actions,
                onPayClick = sheetSink?.let { sink -> target?.let { state.payAction.sheetEvent(it) }?.let { event -> { sink(event) } } },
                onLinkClick = onLinkClick,
                modifier = Modifier
                    .longClickOverButtons(onLongClick)
                    .then(if (hideActionsFromAccessibility) Modifier.semantics { hideFromAccessibility() } else Modifier),
            )
        }
    }
}

/** [onPayClick] is null when the pay button opens its page. */
@Composable
private fun ServiceCardButtons(
    state: ServiceCardViewState,
    actions: ImmutableList<MessageAction>,
    onPayClick: (() -> Unit)?,
    onLinkClick: (Link) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shownActions = actions.filter { state.payAction != CardPayAction.None || it.url != state.card.payUrl }
    if (shownActions.isEmpty()) return
    // The spacing keeps the touch targets apart, where the room each button takes for its own would disappear with large text.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Column(modifier = modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            shownActions.forEach { action ->
                val openPage = { onLinkClick(Link(url = action.url, text = action.label)) }
                if (action.url == state.card.payUrl) {
                    PayButton(action.label, opensPage = onPayClick == null, onClick = onPayClick ?: openPage)
                } else {
                    OtherButton(action.label, openPage)
                }
            }
        }
    }
}

@Composable
private fun TextAbove(
    text: TimelineItemTextContent,
    onLinkClick: (Link) -> Unit,
    onLinkLongClick: (Link) -> Unit,
) {
    TimelineItemTextView(
        content = text,
        onLinkClick = onLinkClick,
        onLinkLongClick = onLinkLongClick,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
    )
}

@Composable
private fun PayButton(label: String, opensPage: Boolean, onClick: () -> Unit) {
    Button(
        text = label,
        onClick = onClick,
        size = ButtonSize.Medium,
        leadingIcon = IconSource.Vector(if (opensPage) CompoundIcons.PopOut() else CompoundIcons.QrCode()),
        maxLines = MAX_BUTTON_LINES,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun OtherButton(label: String, onClick: () -> Unit) {
    OutlinedButton(
        text = label,
        onClick = onClick,
        size = ButtonSize.Medium,
        leadingIcon = IconSource.Vector(CompoundIcons.PopOut()),
        maxLines = MAX_BUTTON_LINES,
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun sheetTarget(
    state: ServiceCardViewState,
    message: MessageServiceCard,
    actions: List<MessageAction>,
): ServiceCardSheetTarget? = message.card.ref?.let { ref ->
    ServiceCardSheetTarget(
        source = message.source,
        ref = ref,
        title = state.content.title,
        payUrl = message.card.payUrl,
        detailsUrl = actions.firstOrNull { it.url != message.card.payUrl }?.url,
        locale = message.locale,
        senderDisplayName = message.senderDisplayName,
    )
}

private fun CardPayAction.sheetEvent(target: ServiceCardSheetTarget): ServiceCardSheetEvent? = when (this) {
    CardPayAction.Connect -> ServiceCardSheetEvent.AskToConnect(target, ConnectReason.Pay)
    CardPayAction.OpenSheet -> ServiceCardSheetEvent.Pay(target)
    CardPayAction.OpenUrl,
    CardPayAction.None -> null
}

private val MAX_WIDTH = 400.dp

/** A label has at most 40 characters, which take this many lines at the largest text size. */
private const val MAX_BUTTON_LINES = 4
