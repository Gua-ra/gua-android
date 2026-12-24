/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.factories

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.messages.impl.fixtures.aTimelineItemsFactory
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemStickerContent
import io.element.android.libraries.matrix.api.core.UniqueId
import io.element.android.libraries.matrix.api.media.ImageInfo
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrix.api.timeline.MatrixTimelineItem
import io.element.android.libraries.matrix.api.timeline.item.event.InReplyTo
import io.element.android.libraries.matrix.api.timeline.item.event.ProfileDetails
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.A_USER_ID
import io.element.android.libraries.matrix.test.A_USER_ID_2
import io.element.android.libraries.matrix.test.timeline.aMessageContent
import io.element.android.libraries.matrix.test.timeline.aStickerContent
import io.element.android.libraries.matrix.test.timeline.anEventTimelineItem
import io.element.android.libraries.matrix.ui.messages.reply.InReplyToDetails
import kotlinx.coroutines.test.runTest
import org.junit.Test

class StickerReplyTimelineItemsFactoryTest {
    @Test
    fun `a sticker sent as a reply carries the quote of the message it answers`() = runTest {
        val factory = aTimelineItemsFactory(
            config = TimelineItemsFactoryConfig(computeReadReceipts = false, computeReactions = false, isDirectOneToOneRoom = false)
        )
        val answered = InReplyTo.Ready(
            eventId = AN_EVENT_ID,
            content = aMessageContent(body = "Who wants coffee?"),
            senderId = A_USER_ID_2,
            senderProfile = ProfileDetails.Unavailable,
        )
        val sticker = MatrixTimelineItem.Event(
            uniqueId = UniqueId("sticker"),
            event = anEventTimelineItem(
                sender = A_USER_ID,
                content = aStickerContent(
                    info = ImageInfo(
                        height = 256,
                        width = 256,
                        mimetype = "image/webp",
                        size = 1000,
                        thumbnailInfo = null,
                        thumbnailSource = null,
                        blurhash = null,
                    ),
                    mediaSource = MediaSource("mxc://gua.global/coffee"),
                    inReplyTo = answered,
                ),
            ),
        )

        factory.timelineItems.test {
            factory.replaceWith(timelineItems = listOf(sticker), roomMembers = emptyList(), renderReadReceipts = false)
            val event = awaitItem().filterIsInstance<TimelineItem.Event>().single()

            assertThat(event.content).isInstanceOf(TimelineItemStickerContent::class.java)
            assertThat(event.inReplyTo).isEqualTo(
                InReplyToDetails.Ready(
                    eventId = AN_EVENT_ID,
                    senderId = A_USER_ID_2,
                    senderProfile = ProfileDetails.Unavailable,
                    eventContent = answered.content,
                    textContent = "Who wants coffee?",
                )
            )
            cancelAndIgnoreRemainingEvents()
        }
    }
}
