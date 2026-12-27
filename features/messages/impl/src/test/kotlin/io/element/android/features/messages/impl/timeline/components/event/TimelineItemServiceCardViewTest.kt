/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components.event

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import io.element.android.features.messages.impl.timeline.aTimelineItemEvent
import io.element.android.features.messages.impl.timeline.components.ATimelineItemEventRow
import io.element.android.features.messages.impl.timeline.di.LocalTimelineItemPresenterFactories
import io.element.android.features.messages.impl.timeline.di.aFakeTimelineItemPresenterFactories
import io.element.android.features.messages.impl.timeline.servicecards.A_DETAILS_ACTION
import io.element.android.features.messages.impl.timeline.servicecards.A_PAY_ACTION
import io.element.android.features.messages.impl.timeline.servicecards.aContentWithServiceCard
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.sheet.ConnectReason
import io.element.android.features.servicecards.api.sheet.LocalServiceCardSheetSink
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetEvent
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetTarget
import io.element.android.features.servicecards.api.ui.CardPayAction
import io.element.android.features.servicecards.api.ui.aServiceCardViewState
import io.element.android.features.servicecards.test.A_CARD_REF
import io.element.android.features.servicecards.test.aServiceCardSource
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.ensureCalledOnce
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import io.element.android.wysiwyg.link.Link
import org.junit.Test
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
class TimelineItemServiceCardViewTest : RobolectricTest() {
    private val content = aContentWithServiceCard()
    private val links = EventsRecorder<Link>()
    private val sheetEvents = EventsRecorder<ServiceCardSheetEvent>()
    private val payLink = Link(url = A_PAY_ACTION.url, text = A_PAY_ACTION.label)
    private val target = ServiceCardSheetTarget(
        source = aServiceCardSource(),
        ref = A_CARD_REF,
        title = "Pottery",
        payUrl = A_PAY_ACTION.url,
        detailsUrl = A_DETAILS_ACTION.url,
    )

    @Test
    fun `the pay button opens the sheet, the question or the page`() {
        val expectedEvents = mapOf(
            CardPayAction.OpenSheet to ServiceCardSheetEvent.Pay(target),
            CardPayAction.Connect to ServiceCardSheetEvent.AskToConnect(target, ConnectReason.Pay),
        )
        for ((payAction, event) in expectedEvents) {
            sheetEvents.clear()
            runAndroidComposeUiTest<ComponentActivity> {
                setCard(payAction)
                onNodeWithText(A_PAY_ACTION.label).performClick()
                sheetEvents.assertSingle(event)
            }
        }
        links.assertEmpty()
        sheetEvents.clear()
        runAndroidComposeUiTest<ComponentActivity> {
            setCard(CardPayAction.OpenUrl)
            onNodeWithText(A_PAY_ACTION.label).performClick()
            links.assertSingle(payLink)
            sheetEvents.assertEmpty()
        }
    }

    @Test
    fun `without a pay action the other buttons stay`() = runAndroidComposeUiTest<ComponentActivity> {
        setCard(CardPayAction.None)
        onAllNodesWithText(A_PAY_ACTION.label).assertCountEquals(0)
        onNodeWithText(A_DETAILS_ACTION.label).performClick()
        links.assertSingle(Link(url = A_DETAILS_ACTION.url, text = A_DETAILS_ACTION.label))
    }

    @Test
    fun `the current values ask to connect first`() = runAndroidComposeUiTest<ComponentActivity> {
        setCard(CardPayAction.Connect)
        onNodeWithText(SEE_CURRENT_VALUES).performClick()
        sheetEvents.assertSingle(ServiceCardSheetEvent.AskToConnect(target, ConnectReason.SeeCurrentValues))
    }

    @Test
    fun `holding a button of the card is a long click on the message and opens nothing`() {
        for (label in listOf(A_PAY_ACTION.label, A_DETAILS_ACTION.label, SEE_CURRENT_VALUES)) {
            ensureCalledOnce { onLongClick ->
                runAndroidComposeUiTest<ComponentActivity> {
                    setCard(CardPayAction.Connect, onLongClick = onLongClick)
                    onNodeWithText(label).performTouchInput { longClick() }
                }
            }
        }
        links.assertEmpty()
        sheetEvents.assertEmpty()
    }

    @Test
    fun `holding the card beside its buttons is left to the bubble`() = runAndroidComposeUiTest<ComponentActivity> {
        setCard(CardPayAction.Connect, onLongClick = EnsureNeverCalled())
        onNodeWithText(target.title, useUnmergedTree = true).performTouchInput { longClick() }
        links.assertEmpty()
        sheetEvents.assertEmpty()
    }

    /** The card and the sheet it opens follow the language of its approval, while the rest of the app keeps its own. */
    @Test
    @Config(qualifiers = "+en")
    fun `the card speaks the language of its approval`() = runAndroidComposeUiTest<ComponentActivity> {
        setCard(CardPayAction.Connect, locale = ServiceLocale.BrazilianPortuguese, senderDisplayName = "Craft")
        onNodeWithText("Ver valores atuais").performClick()
        sheetEvents.assertSingle(
            ServiceCardSheetEvent.AskToConnect(
                target.copy(locale = ServiceLocale.BrazilianPortuguese, senderDisplayName = "Craft"),
                ConnectReason.SeeCurrentValues,
            )
        )
    }

    @Test
    fun `a screen without a sheet opens the page`() = runAndroidComposeUiTest<ComponentActivity> {
        setCard(CardPayAction.OpenSheet, hasSheet = false)
        onAllNodesWithText(SEE_CURRENT_VALUES).assertCountEquals(0)
        onNodeWithText(A_PAY_ACTION.label).performClick()
        links.assertSingle(payLink)
    }

    @Test
    fun `everything that can be tapped is hidden from screen readers while the row is a selection toggle`() {
        val hiddenAncestor = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
        val hidden = SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility)
        for (isToggle in listOf(false, true)) {
            runAndroidComposeUiTest<ComponentActivity> {
                setCard(CardPayAction.Connect, hideActionsFromAccessibility = isToggle)
                for (text in listOf(A_PAY_ACTION.label, A_DETAILS_ACTION.label, SEE_CURRENT_VALUES)) {
                    onNodeWithText(text).assert(if (isToggle) hiddenAncestor or hidden else !hiddenAncestor and !hidden)
                }
            }
        }
    }

    @Test
    fun `the touch targets of the buttons are 48 dp high and do not overlap`() = runAndroidComposeUiTest<ComponentActivity> {
        setCard(CardPayAction.OpenSheet)
        val (pay, details) = listOf(A_PAY_ACTION, A_DETAILS_ACTION).map { action ->
            onNodeWithText(action.label).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).fetchSemanticsNode().touchBoundsInRoot
        }
        for (bounds in listOf(pay, details)) assertThat(with(density) { bounds.height.toDp() }).isAtLeast(48.dp)
        assertThat(details.top).isAtLeast(pay.bottom)
    }

    @Test
    fun `in the bubble the card stands for the text, and the time is below the buttons`() = runAndroidComposeUiTest<ComponentActivity> {
        val event = aTimelineItemEvent(isMine = false, content = content)
        setSafeContent(clearAndroidUiDispatcher = true) {
            CompositionLocalProvider(LocalTimelineItemPresenterFactories provides aFakeTimelineItemPresenterFactories()) {
                ATimelineItemEventRow(event = event)
            }
        }
        onNodeWithText("Pottery", useUnmergedTree = true).assertExists()
        onAllNodesWithText(content.body, useUnmergedTree = true).assertCountEquals(0)
        val details = onNodeWithText(A_DETAILS_ACTION.label).fetchSemanticsNode()
        val time = onNodeWithText(event.sentTime, useUnmergedTree = true).fetchSemanticsNode()
        assertThat(time.boundsInRoot.top).isAtLeast(details.touchBoundsInRoot.bottom)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setCard(
        payAction: CardPayAction,
        hasSheet: Boolean = true,
        hideActionsFromAccessibility: Boolean = false,
        locale: ServiceLocale? = null,
        senderDisplayName: String? = null,
        onLongClick: () -> Unit = EnsureNeverCalled(),
    ) {
        val message = checkNotNull(content.serviceCard).copy(locale = locale, senderDisplayName = senderDisplayName)
        setSafeContent(clearAndroidUiDispatcher = true) {
            CompositionLocalProvider(LocalServiceCardSheetSink provides sheetEvents.takeIf { hasSheet }) {
                TimelineItemServiceCardView(
                    state = aServiceCardViewState(card = message.card, payAction = payAction),
                    message = message,
                    actions = content.actions,
                    onLinkClick = links,
                    onLinkLongClick = {},
                    onLongClick = onLongClick,
                    hideActionsFromAccessibility = hideActionsFromAccessibility,
                )
            }
        }
    }

    private companion object {
        const val SEE_CURRENT_VALUES = "See current values"
    }
}
