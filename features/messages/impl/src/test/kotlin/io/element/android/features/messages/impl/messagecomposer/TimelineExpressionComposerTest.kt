/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.messagecomposer

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.features.expressions.api.sticker.StickerRelation
import io.element.android.features.messages.impl.timeline.TimelineController
import io.element.android.features.messages.impl.timeline.TimelineEvent
import io.element.android.features.messages.impl.timeline.aTimelineItemEvent
import io.element.android.features.messages.impl.timeline.aTimelineState
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.TimelineItemThreadInfo
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemEventContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemEncryptedContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemPollContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemStickerContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemTextContent
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.ThreadId
import io.element.android.libraries.matrix.api.core.asEventId
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.api.timeline.item.ThreadSummary
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.AN_EVENT_ID_2
import io.element.android.libraries.matrix.test.A_THREAD_ID
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import io.element.android.libraries.matrix.test.room.FakeJoinedRoom
import io.element.android.libraries.matrix.test.timeline.FakeTimeline
import io.element.android.libraries.textcomposer.model.MessageComposerMode
import io.element.android.tests.testutils.lambda.lambdaError
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test

class TimelineExpressionComposerTest {
    @Test
    fun `from the main chat, a reply to a message in a thread stays in that thread, as a text reply does`() = runTest {
        val composer = createComposer(
            mode = aReplyMode(),
            timelineItems = listOf(anEvent(AN_EVENT_ID, threadInfo = TimelineItemThreadInfo.ThreadResponse(A_THREAD_ID))),
        )

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.Thread(rootId = A_THREAD_ID, latestEventId = AN_EVENT_ID))
    }

    @Test
    fun `a reply to a sticker, a poll or an undecryptable message in a thread finds the thread even when the room lookup does not`() = runTest {
        listOf(aTimelineItemStickerContent(), aTimelineItemPollContent(), aTimelineItemEncryptedContent()).forEach { content ->
            val composer = createComposer(
                mode = aReplyMode(),
                timelineItems = listOf(anEvent(AN_EVENT_ID, content = content, threadInfo = TimelineItemThreadInfo.ThreadResponse(A_THREAD_ID))),
                threadRootIdForEvent = { Result.success(null) },
            )

            assertWithMessage(content::class.simpleName)
                .that(composer.stickerRelation())
                .isEqualTo(StickerRelation.Thread(rootId = A_THREAD_ID, latestEventId = AN_EVENT_ID))
        }
    }

    @Test
    fun `a reply to a message that is not loaded asks the room for its thread`() = runTest {
        val threadRootIdForEvent = lambdaRecorder<EventId, Result<ThreadId?>> { Result.success(A_THREAD_ID) }
        val composer = createComposer(mode = aReplyMode(), threadRootIdForEvent = threadRootIdForEvent)

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.Thread(rootId = A_THREAD_ID, latestEventId = AN_EVENT_ID))
        threadRootIdForEvent.assertions().isCalledOnce().with(value(AN_EVENT_ID))
    }

    @Test
    fun `in a thread, a reply to a chosen message answers that message rather than the latest event`() = runTest {
        val composer = createComposer(
            timeline = FakeTimeline(mode = Timeline.Mode.Thread(A_THREAD_ID), getLatestEventIdResult = { Result.success(AN_EVENT_ID_2) }),
            mode = aReplyMode(),
        )

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.ThreadReply(rootId = A_THREAD_ID, eventId = AN_EVENT_ID))
    }

    @Test
    fun `in a thread without a reply, a sticker falls back to the thread's latest event`() = runTest {
        val composer = createComposer(
            timeline = FakeTimeline(mode = Timeline.Mode.Thread(A_THREAD_ID), getLatestEventIdResult = { Result.success(AN_EVENT_ID_2) }),
        )

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.Thread(rootId = A_THREAD_ID, latestEventId = AN_EVENT_ID_2))
    }

    @Test
    fun `a thread without a known latest event falls back to its root`() = runTest {
        val composer = createComposer(timeline = FakeTimeline(mode = Timeline.Mode.Thread(A_THREAD_ID), getLatestEventIdResult = { Result.success(null) }))

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.Thread(rootId = A_THREAD_ID, latestEventId = A_THREAD_ID.asEventId()))
    }

    @Test
    fun `outside a thread a reply is a reply`() = runTest {
        val reply = aReplyMode()
        val loaded = createComposer(mode = reply, timelineItems = listOf(anEvent(AN_EVENT_ID, threadInfo = null)))
        val notLoaded = createComposer(mode = reply, threadRootIdForEvent = { Result.success(null) })

        assertThat(loaded.inReplyToEventId).isEqualTo(reply.eventId)
        assertThat(loaded.stickerRelation()).isEqualTo(StickerRelation.Reply(reply.eventId))
        assertThat(notLoaded.stickerRelation()).isEqualTo(StickerRelation.Reply(reply.eventId))
        assertThat(createComposer().stickerRelation()).isEqualTo(StickerRelation.None)
    }

    @Test
    fun `a reply to a thread root from the main chat stays in the main chat, as a text reply does`() = runTest {
        val root = anEvent(
            AN_EVENT_ID,
            threadInfo = TimelineItemThreadInfo.ThreadRoot(ThreadSummary(latestEvent = AsyncData.Uninitialized, numberOfReplies = 2), latestEventText = null),
        )
        val composer = createComposer(mode = aReplyMode(), timelineItems = listOf(root))

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.Reply(AN_EVENT_ID))
    }

    @Test
    fun `when the answered message cannot be loaded, a plain reply is sent`() = runTest {
        val composer = createComposer(mode = aReplyMode(), threadRootIdForEvent = { Result.failure(IllegalStateException("Not found")) })

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.Reply(AN_EVENT_ID))
    }

    @Test
    fun `sending ends a reply and an emoji is inserted as text`() = runTest {
        val events = mutableListOf<MessageComposerEvent>()
        val composer = createComposer(mode = aReplyMode(), events = events)

        composer.onSent()
        composer.insertEmoji("🐈")

        assertThat(events).containsExactly(MessageComposerEvent.CloseSpecialMode, MessageComposerEvent.InsertText("🐈")).inOrder()
    }

    @Test
    fun `a sticker going out counts as a send on the composer's timeline, which a finished send does not`() = runTest {
        val timelineEvents = mutableListOf<TimelineEvent>()
        val composer = createComposer(timelineEvents = timelineEvents)

        composer.onStickerSent()
        composer.onSent()

        assertThat(timelineEvents).containsExactly(TimelineEvent.StickerSent)
    }

    private fun anEvent(
        eventId: EventId,
        content: TimelineItemEventContent = aTimelineItemTextContent(),
        threadInfo: TimelineItemThreadInfo?,
    ) = aTimelineItemEvent(eventId = eventId, content = content, threadInfo = threadInfo)

    private fun TestScope.createComposer(
        timeline: FakeTimeline = FakeTimeline(),
        mode: MessageComposerMode = MessageComposerMode.Normal,
        timelineItems: List<TimelineItem> = emptyList(),
        threadRootIdForEvent: (EventId) -> Result<ThreadId?> = { lambdaError() },
        events: MutableList<MessageComposerEvent> = mutableListOf(),
        timelineEvents: MutableList<TimelineEvent> = mutableListOf(),
    ): TimelineExpressionComposer {
        val room = FakeJoinedRoom(baseRoom = FakeBaseRoom(threadRootIdForEventResult = threadRootIdForEvent), liveTimeline = timeline)
        val controller = TimelineController(
            room = room,
            liveTimeline = timeline,
            roomCoroutineScope = backgroundScope,
            dispatchers = testCoroutineDispatchers(),
        )
        val state = aMessageComposerState(mode = mode, eventSink = { events += it })
        val timelineState = aTimelineState(timelineItems = timelineItems.toImmutableList(), eventSink = { timelineEvents += it })
        return TimelineExpressionComposer(room, controller, composerState = { state }, timelineState = { timelineState })
    }
}
