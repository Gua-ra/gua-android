/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.messages.impl

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.panel.ExpressionPanelEvent
import io.element.android.features.expressions.api.panel.ExpressionPanelState
import io.element.android.features.messages.impl.actionlist.ActionListEvent
import io.element.android.features.messages.impl.actionlist.anActionListState
import io.element.android.features.messages.impl.fixtures.aReceivedStickerContent
import io.element.android.features.messages.impl.fixtures.anEncryptedStickerSource
import io.element.android.features.messages.impl.messagemenu.MessageMenuEvent
import io.element.android.features.messages.impl.messagemenu.aMessageMenuState
import io.element.android.features.messages.impl.timeline.aTimelineItemEvent
import io.element.android.features.messages.impl.timeline.aTimelineState
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemStickerContent
import io.element.android.features.messages.impl.timeline.protection.ProtectionState
import io.element.android.features.messages.impl.timeline.protection.TimelineProtectionEvent
import io.element.android.features.messages.impl.timeline.protection.aTimelineProtectionState
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

class MessagesViewReceivedStickerTest : RobolectricTest() {
    private val panelEvents = mutableListOf<ExpressionPanelEvent>()
    private val menuEvents = mutableListOf<MessageMenuEvent>()
    private val actionListEvents = mutableListOf<ActionListEvent>()
    private val clicksWithoutSheet = mutableListOf<TimelineItem.Event>()

    @Test
    fun `opens the sticker sheet when a received sticker is tapped`() = runAndroidComposeUiTest<ComponentActivity> {
        val content = aReceivedStickerContent()
        setMessagesView(content)

        tapSticker()

        assertThat(clicksWithoutSheet).isEmpty()
        assertThat(panelEvents).containsExactly(ExpressionPanelEvent.ShowTimelineSticker(content.toStickerImage()!!))
    }

    @Test
    fun `does not open the sticker sheet for an encrypted sticker`() = runAndroidComposeUiTest<ComponentActivity> {
        setMessagesView(aReceivedStickerContent(source = anEncryptedStickerSource()))

        tapSticker()

        assertThat(clicksWithoutSheet).hasSize(1)
        assertThat(panelEvents).isEmpty()
    }

    @Test
    fun `does not open the sticker sheet when the stickers flag is disabled`() = runAndroidComposeUiTest<ComponentActivity> {
        setMessagesView(aReceivedStickerContent(), isStickersEnabled = false)

        tapSticker()

        assertThat(clicksWithoutSheet).hasSize(1)
        assertThat(panelEvents).isEmpty()
    }

    @Test
    fun `reveals a hidden sticker before opening its sheet`() = runAndroidComposeUiTest<ComponentActivity> {
        setMessagesView(aReceivedStickerContent(), isMediaHidden = true)

        clickOn(CommonStrings.action_show)
        assertThat(panelEvents).isEmpty()

        tapSticker()
        assertThat(panelEvents.single()).isInstanceOf(ExpressionPanelEvent.ShowTimelineSticker::class.java)
    }

    @Test
    fun `passes the hidden state of a sticker to the message menu on long press`() = runAndroidComposeUiTest<ComponentActivity> {
        setMessagesView(aReceivedStickerContent(), isMediaHidden = true)

        holdSticker()
        clickOn(CommonStrings.action_show)
        holdSticker()

        assertThat(menuEvents.map { (it as MessageMenuEvent.Show).isContentHidden }).containsExactly(true, false).inOrder()
    }

    @Test
    fun `with TalkBack, reveals a hidden sticker on the first activation and opens its sheet on the second`() = runAndroidComposeUiTest<ComponentActivity> {
        enableTouchExploration()
        setMessagesView(aReceivedStickerContent(), isMediaHidden = true)

        activateRow()
        assertThat(panelEvents).isEmpty()
        assertThat(clicksWithoutSheet).isEmpty()

        activateRow()
        assertThat(panelEvents.single()).isInstanceOf(ExpressionPanelEvent.ShowTimelineSticker::class.java)
    }

    @Test
    fun `passes the hidden state of a sticker to the action list when TalkBack is enabled`() = runAndroidComposeUiTest<ComponentActivity> {
        enableTouchExploration()
        setMessagesView(aReceivedStickerContent(), isMediaHidden = true)

        openMessageActions()
        activateRow()
        openMessageActions()

        assertThat(actionListEvents.map { (it as ActionListEvent.ComputeForMessage).isContentHidden }).containsExactly(true, false).inOrder()
    }

    private fun enableTouchExploration() {
        val accessibilityManager = RuntimeEnvironment.getApplication().getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        shadowOf(accessibilityManager).setTouchExplorationEnabled(true)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.messageRow(): SemanticsNodeInteraction {
        return onAllNodes(hasCustomAccessibilityAction(messageActionsLabel)).onFirst()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.activateRow() {
        messageRow().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.openMessageActions() {
        messageRow().performCustomAccessibilityActionWithLabel(messageActionsLabel)
    }

    private val messageActionsLabel get() = RuntimeEnvironment.getApplication().getString(CommonStrings.common_message_actions)

    private fun AndroidComposeUiTest<ComponentActivity>.tapSticker() {
        onAllNodesWithTag(TestTags.messageBubble.value).onFirst().performClick()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.holdSticker() {
        onAllNodesWithTag(TestTags.messageBubble.value).onFirst().performTouchInput { longClick(Offset(8f, 8f)) }
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setMessagesView(
        content: TimelineItemStickerContent,
        isStickersEnabled: Boolean = true,
        isMediaHidden: Boolean = false,
    ) {
        val event = aTimelineItemEvent(isMine = false, content = content)
        val panelState = if (isStickersEnabled) RecordingPanelState(panelEvents) else ExpressionPanelState.Disabled
        setSafeContent {
            var protection by remember {
                mutableStateOf(if (isMediaHidden) ProtectionState.RenderOnly(persistentSetOf()) else ProtectionState.RenderAll)
            }
            val state = aMessagesState(
                timelineState = aTimelineState(timelineItems = persistentListOf(event)),
                timelineProtectionState = aTimelineProtectionState(
                    protectionState = protection,
                    eventSink = {
                        if (it is TimelineProtectionEvent.ShowContent) protection = ProtectionState.RenderOnly(persistentSetOf(it.eventId!!))
                    },
                ),
                messageMenuState = aMessageMenuState(eventSink = { menuEvents += it }),
                actionListState = anActionListState(eventSink = { actionListEvents += it }),
            ).copy(expressionPanelState = panelState)
            // The rich text editor does not run under Robolectric.
            CompositionLocalProvider(LocalInspectionMode provides true) {
                MessagesView(
                    state = state,
                    onBackClick = {},
                    onRoomDetailsClick = {},
                    onEventContentClick = { _, clicked ->
                        clicksWithoutSheet += clicked
                        false
                    },
                    onGalleryEventItemClick = { _, _, _ -> false },
                    onUserDataClick = {},
                    onLinkClick = { _, _ -> },
                    onSendLocationClick = {},
                    onCreatePollClick = {},
                    onJoinCallClick = {},
                    onViewAllPinnedMessagesClick = {},
                    onThreadsListClick = {},
                    knockRequestsBannerView = {},
                    customReactionBottomSheet = {},
                )
            }
        }
    }
}

private class RecordingPanelState(events: MutableList<ExpressionPanelEvent>) : ExpressionPanelState by ExpressionPanelState.Disabled {
    override val isEnabled = true
    override val eventSink: (ExpressionPanelEvent) -> Unit = { events += it }
}
