/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.messages.impl

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.panel.ExpressionPanelRenderer
import io.element.android.features.expressions.api.panel.ExpressionPanelState
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarMessage
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test
import org.robolectric.annotation.Config

class MessagesViewExpressionPanelTest : RobolectricTest() {
    @Test
    @Config(qualifiers = "h1024dp")
    fun `renders the open expression panel at its requested height`() = runAndroidComposeUiTest<ComponentActivity> {
        setMessagesView(aMessagesState().copy(expressionPanelState = OpenPanelState))

        onNodeWithTag(PANEL_TAG).assertHeightIsEqualTo(PANEL_HEIGHT)
    }

    @Test
    @Config(qualifiers = "h1024dp")
    fun `shows an actionable snackbar above the composer while the expression panel is open`() = runAndroidComposeUiTest<ComponentActivity> {
        var actionCount = 0
        val message = SnackbarMessage(CommonStrings.common_error, actionResId = CommonStrings.action_retry, action = { actionCount++ })
        setMessagesView(aMessagesState().copy(expressionPanelState = OpenPanelState, snackbarMessage = message))

        val retry = onNodeWithText(activity!!.getString(CommonStrings.action_retry))
        retry.assertIsDisplayed()
        val composer = onNodeWithTag(TestTags.textEditor.value, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertThat(retry.fetchSemanticsNode().boundsInRoot.bottom).isAtMost(composer.top)
        retry.performClick()
        waitForIdle()
        assertThat(actionCount).isEqualTo(1)
    }
}

private const val PANEL_TAG = "expression_panel"
private val PANEL_HEIGHT = 300.dp

private object OpenPanelState : ExpressionPanelState by ExpressionPanelState.Disabled {
    override val isEnabled = true
    override val isOpen = true
}

private object FixedHeightPanelRenderer : ExpressionPanelRenderer {
    @Composable
    override fun ToggleButton(state: ExpressionPanelState, onClick: () -> Unit) = Unit

    @Composable
    override fun Panel(state: ExpressionPanelState, keyboardHeight: Dp, modifier: Modifier) {
        if (state.isOpen) Box(modifier.height(PANEL_HEIGHT).testTag(PANEL_TAG))
    }

    @Composable
    override fun Overlays(state: ExpressionPanelState) = Unit
}

private fun AndroidComposeUiTest<ComponentActivity>.setMessagesView(state: MessagesState) {
    setSafeContent {
        // The rich text editor does not run under Robolectric.
        CompositionLocalProvider(LocalInspectionMode provides true) {
            MessagesView(
                state = state,
                onBackClick = {},
                onRoomDetailsClick = {},
                onEventContentClick = { _, _ -> false },
                onGalleryEventItemClick = { _, _, _ -> false },
                onUserDataClick = {},
                onLinkClick = { _, _ -> },
                onSendLocationClick = {},
                onCreatePollClick = {},
                onJoinCallClick = {},
                onViewAllPinnedMessagesClick = {},
                onThreadsListClick = {},
                knockRequestsBannerView = {},
                expressionPanelRenderer = FixedHeightPanelRenderer,
                customReactionBottomSheet = {},
            )
        }
    }
}
