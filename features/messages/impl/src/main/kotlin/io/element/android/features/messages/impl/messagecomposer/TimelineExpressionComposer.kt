/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.messagecomposer

import io.element.android.features.expressions.api.panel.ExpressionComposer
import io.element.android.features.expressions.api.sticker.StickerRelation
import io.element.android.features.messages.impl.timeline.TimelineController
import io.element.android.features.messages.impl.timeline.TimelineEvent
import io.element.android.features.messages.impl.timeline.TimelineState
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.TimelineItemThreadInfo
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.asEventId
import io.element.android.libraries.matrix.api.room.BaseRoom
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.textcomposer.model.MessageComposerMode

internal class TimelineExpressionComposer(
    private val room: BaseRoom,
    private val timelineController: TimelineController,
    private val composerState: () -> MessageComposerState,
    private val timelineState: () -> TimelineState,
) : ExpressionComposer {
    override val timelineMode: Timeline.Mode get() = timelineController.mainTimelineMode()

    override val inReplyToEventId: EventId? get() = (composerState().mode as? MessageComposerMode.Reply)?.eventId

    override suspend fun stickerRelation(): StickerRelation {
        val replyTo = inReplyToEventId
        val threadRoot = (timelineMode as? Timeline.Mode.Thread)?.threadRootId
        return when {
            threadRoot != null && replyTo != null -> StickerRelation.ThreadReply(rootId = threadRoot, eventId = replyTo)
            threadRoot != null -> StickerRelation.Thread(rootId = threadRoot, latestEventId = latestEventId() ?: threadRoot.asEventId())
            replyTo != null -> mainChatReply(replyTo)
            else -> StickerRelation.None
        }
    }

    private suspend fun latestEventId(): EventId? {
        var latestEventId: EventId? = null
        timelineController.invokeOnCurrentTimeline { latestEventId = getLatestEventId().getOrNull() }
        return latestEventId
    }

    /**
     * Carries what a text reply from the main chat carries: a reply to an event in a thread joins that thread as a fallback reply.
     * A thread root does not belong to its own thread, so a reply to it stays in the main chat.
     */
    private suspend fun mainChatReply(eventId: EventId): StickerRelation {
        val loadedEvent = timelineState().timelineItems.filterIsInstance<TimelineItem.Event>().firstOrNull { it.eventId == eventId }
        val threadRoot = if (loadedEvent != null) {
            // The SDK lookup below misses the thread of a sticker; the timeline item has it for every event type.
            (loadedEvent.threadInfo as? TimelineItemThreadInfo.ThreadResponse)?.threadRootId
        } else {
            // An event that cannot be loaded still gets a plain reply rather than a failed send.
            room.threadRootIdForEvent(eventId).getOrNull()
        }
        return if (threadRoot != null) StickerRelation.Thread(rootId = threadRoot, latestEventId = eventId) else StickerRelation.Reply(eventId)
    }

    override fun insertEmoji(emoji: String) {
        composerState().eventSink(MessageComposerEvent.InsertText(emoji))
    }

    override fun onSent() {
        if (composerState().mode is MessageComposerMode.Reply) composerState().eventSink(MessageComposerEvent.CloseSpecialMode)
    }

    override fun onStickerSent() {
        timelineState().eventSink(TimelineEvent.StickerSent)
    }
}
