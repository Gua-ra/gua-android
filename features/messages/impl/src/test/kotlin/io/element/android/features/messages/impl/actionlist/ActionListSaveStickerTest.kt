/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.actionlist

import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.sticker.OwnSticker
import io.element.android.features.expressions.api.sticker.StickerImage
import io.element.android.features.expressions.api.sticker.StickerLibrary
import io.element.android.features.expressions.test.FakeStickerLibrarySetting
import io.element.android.features.messages.impl.aUserEventPermissions
import io.element.android.features.messages.impl.actionlist.model.TimelineItemAction
import io.element.android.features.messages.impl.actionlist.model.TimelineItemActionPostProcessor
import io.element.android.features.messages.impl.crypto.sendfailure.VerifiedUserSendFailureFactory
import io.element.android.features.messages.impl.fixtures.A_STICKER_URL
import io.element.android.features.messages.impl.fixtures.aMessageEvent
import io.element.android.features.messages.impl.fixtures.aReceivedStickerContent
import io.element.android.features.messages.impl.fixtures.anEncryptedStickerSource
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemEventContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemImageContent
import io.element.android.libraries.dateformatter.test.FakeDateFormatter
import io.element.android.libraries.emoji.api.recentemojis.GetRecentEmojis
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import io.element.android.libraries.preferences.test.InMemoryAppPreferencesStore
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import io.element.android.tests.testutils.test
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

class ActionListSaveStickerTest {
    @get:Rule
    val warmUpRule = WarmUpRule()

    @Test
    fun `holding a received sticker offers to save it`() = runTest {
        assertThat(actionsFor(aReceivedStickerContent())).contains(TimelineItemAction.SaveSticker)
    }

    @Test
    fun `an encrypted sticker cannot be saved`() = runTest {
        assertThat(actionsFor(aReceivedStickerContent(source = anEncryptedStickerSource()))).doesNotContain(TimelineItemAction.SaveSticker)
    }

    @Test
    fun `a hidden sticker cannot be saved before it shows`() = runTest {
        assertThat(actionsFor(aReceivedStickerContent(), isContentHidden = true)).doesNotContain(TimelineItemAction.SaveSticker)
    }

    @Test
    fun `a sticker already in my stickers is not offered again`() = runTest {
        val saved = OwnSticker(shortcode = "s1", image = StickerImage(url = A_STICKER_URL, body = "Waving cat", info = null), addedAt = 1L)
        val library = StickerLibrary(favourites = emptyList(), stickers = listOf(saved))

        assertThat(actionsFor(aReceivedStickerContent(), library = library)).doesNotContain(TimelineItemAction.SaveSticker)
    }

    @Test
    fun `without the stickers flag there is nothing to save to`() = runTest {
        assertThat(actionsFor(aReceivedStickerContent(), isStickersEnabled = false)).doesNotContain(TimelineItemAction.SaveSticker)
    }

    @Test
    fun `other media is not offered as a sticker`() = runTest {
        assertThat(actionsFor(aTimelineItemImageContent())).doesNotContain(TimelineItemAction.SaveSticker)
    }

    private suspend fun TestScope.actionsFor(
        content: TimelineItemEventContent,
        isContentHidden: Boolean = false,
        isStickersEnabled: Boolean = true,
        library: StickerLibrary = StickerLibrary.EMPTY,
    ): List<TimelineItemAction> {
        var actions = emptyList<TimelineItemAction>()
        val room = FakeBaseRoom()
        DefaultActionListPresenter(
            postProcessor = TimelineItemActionPostProcessor.Default,
            timelineMode = Timeline.Mode.Live,
            appPreferencesStore = InMemoryAppPreferencesStore(),
            room = room,
            userSendFailureFactory = VerifiedUserSendFailureFactory(room),
            dateFormatter = FakeDateFormatter(),
            featureFlagService = FakeFeatureFlagService(initialState = mapOf(FeatureFlags.StickersAndGifs.key to isStickersEnabled)),
            getRecentEmojis = GetRecentEmojis { Result.success(persistentListOf()) },
            stickerLibrarySetting = FakeStickerLibrarySetting(library = MutableStateFlow(library)),
        ).test {
            val initialState = awaitItem()
            // The flag is read from a flow.
            testScheduler.advanceUntilIdle()
            val event = aMessageEvent(isMine = false, isEditable = false, content = content)
            initialState.eventSink(ActionListEvent.ComputeForMessage(event, aUserEventPermissions(canSendMessage = true), isContentHidden))
            val target = consumeItemsUntilPredicate { it.target is ActionListState.Target.Success }.last().target
            actions = (target as ActionListState.Target.Success).actions
            cancelAndIgnoreRemainingEvents()
        }
        return actions
    }
}
