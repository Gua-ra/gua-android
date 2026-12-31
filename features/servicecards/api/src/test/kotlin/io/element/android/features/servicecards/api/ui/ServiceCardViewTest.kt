/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import io.element.android.features.servicecards.api.R
import io.element.android.features.servicecards.api.card.CardRow
import io.element.android.features.servicecards.api.card.CardTone
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.assertNoNodeWithText
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.ensureCalledOnce
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import kotlinx.collections.immutable.persistentListOf
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class ServiceCardViewTest : RobolectricTest() {
    @Test
    fun `clicking See current values on a disconnected card invokes the callback`() = ensureCalledOnce { callback ->
        runAndroidComposeUiTest<ComponentActivity> {
            setCard(aServiceCardViewState(), onSeeCurrentValuesClick = callback)
            onNodeWithText("Values from December 1", substring = true).assertExists()
            clickOn(R.string.gua_service_card_see_current_values)
        }
    }

    @Test
    fun `the See current values button is hidden without a callback`() = runAndroidComposeUiTest<ComponentActivity> {
        setCard(aServiceCardViewState(), onSeeCurrentValuesClick = null)
        assertNoNodeWithText(R.string.gua_service_card_see_current_values)
    }

    @Test
    fun `the card shows when its values were last updated`() {
        val expectedTexts = mapOf(
            CardAge.Today("14:32") to "Updated today at 14:32",
            CardAge.Yesterday("14:32") to "Updated yesterday at 14:32",
            CardAge.Earlier("December 1") to "Updated on December 1",
            CardAge.MessageDate("December 1") to "Values from December 1",
        )
        for ((age, text) in expectedTexts) {
            runAndroidComposeUiTest<ComponentActivity> {
                setCard(aServiceCardViewState(freshness = CardFreshness.Connected(age, isReading = false, hasFailed = false)))
                onNodeWithText(text, substring = true).assertExists()
                assertNoNodeWithText(R.string.gua_service_card_try_again)
            }
        }
    }

    @Test
    fun `a failed refresh keeps the values and offers a retry`() = runAndroidComposeUiTest<ComponentActivity> {
        val events = EventsRecorder<ServiceCardViewEvent>()
        setCard(aServiceCardViewState(freshness = aConnectedCard(hasFailed = true), eventSink = events))
        onNodeWithText("4.350,00", substring = true).assertExists()
        onNodeWithText("Updated today at 14:32. Couldn’t update now.", substring = true).assertExists()
        clickOn(R.string.gua_service_card_try_again)
        events.assertSingle(ServiceCardViewEvent.TryAgain)
    }

    @Test
    fun `a card that is no longer available hides its caption and refresh buttons`() = runAndroidComposeUiTest<ComponentActivity> {
        setCard(aServiceCardViewState(freshness = CardFreshness.NotAvailable(CardAge.MessageDate("December 1"))))
        onNodeWithText("No longer available", substring = true).assertExists()
        onAllNodesWithText("Starts on March 15", substring = true).assertCountEquals(0)
        // The suffix "· Adults and children" is omitted because it duplicates the row labels.
        onNodeWithText("All tickets").assertExists()
        assertNoNodeWithText(R.string.gua_service_card_see_current_values)
        assertNoNodeWithText(R.string.gua_service_card_try_again)
    }

    @Test
    fun `a row detail keeps its no-break spaces only when every segment fits`() {
        val detail = "R$\u00A01,00\u00A0for\u00A0Adults and R$\u00A02,00\u00A0for\u00A0Children"
        val row = CardRow("Paid now", "R$\u00A03,00", detail, CardTone.Neutral, isSeparated = false)
        val state = aServiceCardViewState(content = aServiceCardViewState().content.copy(rows = persistentListOf(row)))
        val expectedDetails = mapOf(
            300.dp to detail,
            34.dp to "R$\u00A01,00 for Adults and R$\u00A02,00 for Children",
        )
        for ((width, expectedDetail) in expectedDetails) {
            runAndroidComposeUiTest<ComponentActivity> {
                setCard(state, onSeeCurrentValuesClick = null, modifier = Modifier.width(width))
                onNodeWithText(expectedDetail, substring = true).assertExists()
            }
        }
    }

    @Test
    fun `a card that cannot be refreshed does not show the age of its values`() = runAndroidComposeUiTest<ComponentActivity> {
        setCard(aServiceCardViewState(freshness = null))
        onAllNodesWithText("Values from", substring = true).assertCountEquals(0)
    }

    @Test
    fun `progress is exposed to accessibility services only through its text`() = runAndroidComposeUiTest<ComponentActivity> {
        setCard(ServiceCardViewStatePreviewParam().values.first { it.content.progress != null })
        onNodeWithText("36% paid", substring = true).assertExists()
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo), useUnmergedTree = true).assertCountEquals(0)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setCard(
        state: ServiceCardViewState,
        onSeeCurrentValuesClick: (() -> Unit)? = EnsureNeverCalled(),
        modifier: Modifier = Modifier,
    ) {
        setSafeContent(clearAndroidUiDispatcher = true) {
            ServiceCardView(state = state, onSeeCurrentValuesClick = onSeeCurrentValuesClick, modifier = modifier)
        }
    }
}
