/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import io.element.android.features.messages.impl.timeline.aTimelineItemEvent
import io.element.android.features.messages.impl.timeline.actions.MessageAction
import io.element.android.features.messages.impl.timeline.di.LocalTimelineItemPresenterFactories
import io.element.android.features.messages.impl.timeline.di.TimelineItemPresenterFactories
import io.element.android.features.messages.impl.timeline.di.TimelineItemPresenterFactory
import io.element.android.features.messages.impl.timeline.model.TimelineItemGroupPosition
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemTextContent
import io.element.android.features.messages.impl.timeline.servicecards.MessageServiceCard
import io.element.android.features.servicecards.api.card.CardReplaces
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.sheet.LocalServiceCardSheetSink
import io.element.android.features.servicecards.api.ui.ServiceCardViewState
import io.element.android.features.servicecards.api.ui.ServiceCardViewStatePreviewParam
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.UserId
import kotlinx.collections.immutable.persistentListOf

@PreviewsDayNight
@Composable
internal fun TimelineItemEventRowWithServiceCardPreview(
    @PreviewParameter(ServiceCardViewStatePreviewParam::class) state: ServiceCardViewState,
) = ElementPreview {
    ServiceCardRow(state)
}

@Preview(fontScale = 2f, heightDp = 1200)
@Composable
internal fun TimelineItemEventRowWithServiceCardLargeTextPreview() = ElementPreview {
    ServiceCardRow(ServiceCardViewStatePreviewParam().values.first())
}

@Composable
private fun ServiceCardRow(state: ServiceCardViewState) {
    val factory = TimelineItemPresenterFactory<TimelineItemTextContent, ServiceCardViewState> { Presenter { state } }
    CompositionLocalProvider(
        LocalTimelineItemPresenterFactories provides TimelineItemPresenterFactories(mapOf(TimelineItemTextContent::class to factory)),
        LocalServiceCardSheetSink provides {},
    ) {
        ATimelineItemEventRow(
            event = aTimelineItemEvent(
                senderDisplayName = "Craft",
                isMine = false,
                content = aServiceCardTextContent(state),
                groupPosition = TimelineItemGroupPosition.None,
            ),
        )
    }
}

private fun aServiceCardTextContent(state: ServiceCardViewState): TimelineItemTextContent {
    val isConfirmation = state.card.replaces == CardReplaces.Quote
    val details = MessageAction(label = "See details", url = "https://craft.example.org/pottery")
    val pay = MessageAction(label = "Pay", url = "https://craft.example.org/pottery/pay")
    return aTimelineItemTextContent().copy(
        actions = if (isConfirmation) persistentListOf(details) else persistentListOf(pay, details),
        serviceCard = MessageServiceCard(
            source = ServiceCardSource(
                sender = UserId("@craft:example.org"),
                service = state.card.service,
                roomId = RoomId("!room:example.org"),
            ),
            card = state.card,
            sentAt = 0,
            textAbove = aTimelineItemTextContent(body = "Receipt recorded.").takeIf { isConfirmation },
        ),
    )
}
