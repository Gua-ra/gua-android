/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.chatbackground

import io.element.android.features.messages.impl.aMessagesState
import io.element.android.features.messages.impl.timeline.aGroupedEvents
import io.element.android.features.messages.impl.timeline.aTimelineItemDaySeparator
import io.element.android.features.messages.impl.timeline.aTimelineItemEvent
import io.element.android.features.messages.impl.timeline.aTimelineItemReactions
import io.element.android.features.messages.impl.timeline.aTimelineRoomInfo
import io.element.android.features.messages.impl.timeline.aTimelineState
import io.element.android.features.messages.impl.timeline.components.receipt.aReadReceiptData
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.TimelineItemGroupPosition
import io.element.android.features.messages.impl.timeline.model.TimelineItemReadReceipts
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemChatBackgroundContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemStickerContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemTextContent
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemLoadingIndicatorModel
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemReadMarkerModel
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemRoomBeginningModel
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemTypingNotificationModel
import io.element.android.features.messages.impl.typing.aTypingNotificationState
import io.element.android.features.messages.impl.typing.aTypingRoomMember
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.matrix.api.core.UniqueId
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.ui.messages.reply.InReplyToDetailsPreviewParam
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

internal fun aChatBackgroundTimelineItems(): ImmutableList<TimelineItem> = persistentListOf(
    TimelineItem.Virtual(UniqueId("typing"), TimelineItemTypingNotificationModel),
    // No blurhash, so the sticker draws nothing and any bubble shadow behind it would show.
    aTimelineItemEvent(content = aTimelineItemStickerContent(aspectRatio = 1f, blurhash = null)),
    aTimelineItemEvent(
        isMine = true,
        content = aTimelineItemTextContent(body = "Looks great!"),
        readReceiptState = TimelineItemReadReceipts(persistentListOf(aReadReceiptData(0), aReadReceiptData(1), aReadReceiptData(2), aReadReceiptData(3))),
    ),
    TimelineItem.Virtual(UniqueId("read_marker"), TimelineItemReadMarkerModel),
    aTimelineItemEvent(
        content = aTimelineItemTextContent(body = "How does it look?"),
        groupPosition = TimelineItemGroupPosition.Last,
        timelineItemReactions = aTimelineItemReactions(count = 2),
        inReplyTo = InReplyToDetailsPreviewParam().values.first(),
    ),
    aTimelineItemEvent(
        content = aTimelineItemTextContent(body = "I picked a new theme for us"),
        groupPosition = TimelineItemGroupPosition.First,
    ),
    aTimelineItemEvent(content = TimelineItemChatBackgroundContent("Alice changed the chat theme")),
    aGroupedEvents(),
    aTimelineItemDaySeparator(),
    TimelineItem.Virtual(UniqueId("loading"), TimelineItemLoadingIndicatorModel(Timeline.PaginationDirection.BACKWARDS, 0)),
    TimelineItem.Virtual(UniqueId("beginning"), TimelineItemRoomBeginningModel),
)

internal fun aChatBackgroundTimelineRoomInfo() = aTimelineRoomInfo(
    typingNotificationState = aTypingNotificationState(typingMembers = listOf(aTypingRoomMember("Alice"))),
)

internal fun aChatArtworkMessagesState() = aMessagesState(
    chatTheme = ChatArtwork.PalmCoast.theme,
    timelineState = aTimelineState(timelineItems = aChatBackgroundTimelineItems(), timelineRoomInfo = aChatBackgroundTimelineRoomInfo()),
)
