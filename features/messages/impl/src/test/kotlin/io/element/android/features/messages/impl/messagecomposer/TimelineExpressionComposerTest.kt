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
    fun `uses a thread relation when replying to a threaded message from the main timeline`() = runTest {
        val composer = createComposer(
            mode = aReplyMode(),
            timelineItems = listOf(anEvent(AN_EVENT_ID, threadInfo = TimelineItemThreadInfo.ThreadResponse(A_THREAD_ID))),
        )

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.Thread(rootId = A_THREAD_ID, latestEventId = AN_EVENT_ID))
    }

    @Test
    fun `resolves the thread of stickers, polls and undecryptable messages from the loaded event`() = runTest {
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
    fun `queries the room for the thread root when the event being replied to is not loaded`() = runTest {
        val threadRootIdForEvent = lambdaRecorder<EventId, Result<ThreadId?>> { Result.success(A_THREAD_ID) }
        val composer = createComposer(mode = aReplyMode(), threadRootIdForEvent = threadRootIdForEvent)

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.Thread(rootId = A_THREAD_ID, latestEventId = AN_EVENT_ID))
        threadRootIdForEvent.assertions().isCalledOnce().with(value(AN_EVENT_ID))
    }

    @Test
    fun `replies to the selected event in a thread`() = runTest {
        val composer = createComposer(
            timeline = FakeTimeline(mode = Timeline.Mode.Thread(A_THREAD_ID), getLatestEventIdResult = { Result.success(AN_EVENT_ID_2) }),
            mode = aReplyMode(),
        )

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.ThreadReply(rootId = A_THREAD_ID, eventId = AN_EVENT_ID))
    }

    @Test
    fun `uses the latest thread event as the fallback when no reply is selected`() = runTest {
        val composer = createComposer(
            timeline = FakeTimeline(mode = Timeline.Mode.Thread(A_THREAD_ID), getLatestEventIdResult = { Result.success(AN_EVENT_ID_2) }),
        )

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.Thread(rootId = A_THREAD_ID, latestEventId = AN_EVENT_ID_2))
    }

    @Test
    fun `uses the thread root as the fallback when the latest event is unknown`() = runTest {
        val composer = createComposer(timeline = FakeTimeline(mode = Timeline.Mode.Thread(A_THREAD_ID), getLatestEventIdResult = { Result.success(null) }))

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.Thread(rootId = A_THREAD_ID, latestEventId = A_THREAD_ID.asEventId()))
    }

    @Test
    fun `uses a plain reply relation for events outside threads`() = runTest {
        val reply = aReplyMode()
        val loaded = createComposer(mode = reply, timelineItems = listOf(anEvent(AN_EVENT_ID, threadInfo = null)))
        val notLoaded = createComposer(mode = reply, threadRootIdForEvent = { Result.success(null) })

        assertThat(loaded.inReplyToEventId).isEqualTo(reply.eventId)
        assertThat(loaded.stickerRelation()).isEqualTo(StickerRelation.Reply(reply.eventId))
        assertThat(notLoaded.stickerRelation()).isEqualTo(StickerRelation.Reply(reply.eventId))
        assertThat(createComposer().stickerRelation()).isEqualTo(StickerRelation.None)
    }

    @Test
    fun `uses a plain reply relation for a thread root in the main timeline`() = runTest {
        val root = anEvent(
            AN_EVENT_ID,
            threadInfo = TimelineItemThreadInfo.ThreadRoot(ThreadSummary(latestEvent = AsyncData.Uninitialized, numberOfReplies = 2), latestEventText = null),
        )
        val composer = createComposer(mode = aReplyMode(), timelineItems = listOf(root))

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.Reply(AN_EVENT_ID))
    }

    @Test
    fun `falls back to a plain reply when the thread root lookup fails`() = runTest {
        val composer = createComposer(mode = aReplyMode(), threadRootIdForEvent = { Result.failure(IllegalStateException("Not found")) })

        assertThat(composer.stickerRelation()).isEqualTo(StickerRelation.Reply(AN_EVENT_ID))
    }

    @Test
    fun `closes the reply after sending and inserts emojis as text`() = runTest {
        val events = mutableListOf<MessageComposerEvent>()
        val composer = createComposer(mode = aReplyMode(), events = events)

        composer.onSent(answered = AN_EVENT_ID)
        composer.insertEmoji("🐈")

        assertThat(events).containsExactly(MessageComposerEvent.CloseSpecialMode, MessageComposerEvent.InsertText("🐈")).inOrder()
    }

    @Test
    fun `does not close a reply to a different event after sending`() = runTest {
        val events = mutableListOf<MessageComposerEvent>()
        val composer = createComposer(mode = aReplyMode(), events = events)

        composer.onSent(answered = null)
        composer.onSent(answered = AN_EVENT_ID_2)

        assertThat(events).isEmpty()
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
    ): TimelineExpressionComposer {
        val room = FakeJoinedRoom(baseRoom = FakeBaseRoom(threadRootIdForEventResult = threadRootIdForEvent), liveTimeline = timeline)
        val controller = TimelineController(
            room = room,
            liveTimeline = timeline,
            roomCoroutineScope = backgroundScope,
            dispatchers = testCoroutineDispatchers(),
        )
        val state = aMessageComposerState(mode = mode, eventSink = { events += it })
        val timelineState = aTimelineState(timelineItems = timelineItems.toImmutableList())
        return TimelineExpressionComposer(room, controller, composerState = { state }, timelineState = { timelineState })
    }
}
