/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.messages.impl.timeline.components.event

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import io.element.android.features.messages.impl.timeline.aTimelineItemEvent
import io.element.android.features.messages.impl.timeline.actions.MessageAction
import io.element.android.features.messages.impl.timeline.components.ATimelineItemEventRow
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemTextContent
import io.element.android.libraries.testtags.TestTags
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.ensureCalledOnce
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import io.element.android.wysiwyg.link.Link
import kotlinx.collections.immutable.persistentListOf
import org.junit.Test

class TimelineItemMessageActionsViewTest : RobolectricTest() {
    private val first = MessageAction(label = "View programme", url = "https://craft.example.org/programme")
    private val second = MessageAction(label = "Download the PDF", url = "https://craft.example.org/programme.pdf")
    private val message = aTimelineItemTextContent(body = "Autumn programme").copy(actions = persistentListOf(first, second))

    @Test
    fun `clicking an action button invokes the link click callback with its URL`() = runAndroidComposeUiTest<ComponentActivity> {
        val onLinkClick = EventsRecorder<Link>()
        setContent {
            TimelineItemMessageActionsView(actions = persistentListOf(first, second), onLinkClick = onLinkClick, onLongClick = EnsureNeverCalled())
        }
        onNodeWithText(second.label).performClick()
        onLinkClick.assertSingle(Link(url = second.url, text = second.label))
    }

    @Test
    fun `long-pressing an action button triggers the message long-press action without opening the URL`() {
        listOf(first, second).forEach { action ->
            ensureCalledOnce { onLongClick ->
                runAndroidComposeUiTest<ComponentActivity> {
                    setMessage(onLinkClick = EventsRecorder(expectEvents = false), onLongClick = onLongClick)
                    onNodeWithText(action.label).performTouchInput { longClick() }
                }
            }
        }
    }

    @Test
    fun `long-pressing the message outside its action buttons triggers the long-press action once`() = ensureCalledOnce { onLongClick ->
        runAndroidComposeUiTest<ComponentActivity> {
            setMessage(onLinkClick = EventsRecorder(expectEvents = false), onLongClick = onLongClick)
            onNodeWithTag(TestTags.messageBubble.value).performTouchInput { longClick(Offset(8f, 8f)) }
        }
    }

    @Test
    fun `clicking an action button after a long press opens its URL`() = runAndroidComposeUiTest<ComponentActivity> {
        val onLinkClick = EventsRecorder<Link>()
        setMessage(onLinkClick = onLinkClick, onLongClick = {})
        onNodeWithText(first.label).performTouchInput { longClick() }
        onLinkClick.assertEmpty()
        onNodeWithText(first.label).performClick()
        onLinkClick.assertSingle(Link(url = first.url, text = first.label))
    }

    @Test
    fun `each action is a button with a touch target of at least 48 dp`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent {
            TimelineItemMessageActionsView(
                actions = persistentListOf(first, second),
                onLinkClick = EventsRecorder(expectEvents = false),
                onLongClick = EnsureNeverCalled(),
            )
        }
        listOf(first, second).forEach { action ->
            val button = onNodeWithText(action.label)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .fetchSemanticsNode()
            assertThat(with(density) { button.touchBoundsInRoot.height.toDp() }).isAtLeast(48.dp)
        }
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setMessage(onLinkClick: (Link) -> Unit, onLongClick: () -> Unit) {
        setSafeContent(clearAndroidUiDispatcher = true) {
            ATimelineItemEventRow(event = aTimelineItemEvent(content = message), onLinkClick = onLinkClick, onLongClick = onLongClick)
        }
    }
}
