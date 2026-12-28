/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.messages.impl

import android.content.ClipData
import android.content.ClipDescription
import android.net.Uri
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ContentInfoCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.panel.ExpressionPanelEvent
import io.element.android.features.expressions.api.panel.ExpressionPanelRenderer
import io.element.android.features.expressions.api.panel.ExpressionPanelState
import io.element.android.features.expressions.api.panel.KeyboardContent
import io.element.android.features.messages.impl.crypto.identity.aRoomMemberIdentityStateChange
import io.element.android.features.messages.impl.crypto.identity.anIdentityChangeState
import io.element.android.features.messages.impl.messagecomposer.aMessageComposerState
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarMessage
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.textcomposer.model.aTextEditorStateMarkdown
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test
import org.robolectric.annotation.Config

class MessagesViewExpressionPanelTest : RobolectricTest() {
    @Test
    @Config(qualifiers = "h1024dp")
    fun `an open expression panel gets its own height under the composer`() = runAndroidComposeUiTest<ComponentActivity> {
        setMessagesView(aMessagesState().copy(expressionPanelState = OpenPanelState))

        onNodeWithTag(PANEL_TAG).assertHeightIsEqualTo(PANEL_HEIGHT)
    }

    @Test
    @Config(qualifiers = "h1024dp")
    fun `a message with an action shows above the composer while the expression panel is open`() = runAndroidComposeUiTest<ComponentActivity> {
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

    @Test
    @Config(qualifiers = "w411dp-h914dp")
    fun `a message with an action shows over the expression panel once the expanded panel leaves the chat no height`() =
        runAndroidComposeUiTest<ComponentActivity> {
            checkMessageOverPanel(panelHeight = 777.dp, keyboardHeight = 0.dp)
        }

    @Test
    @Config(qualifiers = "w411dp-h914dp")
    fun `a message with an action shows above the keyboard while the expression panel is searched`() =
        runAndroidComposeUiTest<ComponentActivity> {
            checkMessageOverPanel(panelHeight = 548.dp, keyboardHeight = 300.dp)
        }

    @Test
    @Config(qualifiers = "w411dp-h914dp")
    fun `the top bar and the composer stay in view while the expression panel is searched`() = runAndroidComposeUiTest<ComponentActivity> {
        checkSearchedPanel(panelHeight = 548.dp, keyboardHeight = 300.dp)
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp")
    fun `the top bar and the composer stay in view while the expanded expression panel is searched`() = runAndroidComposeUiTest<ComponentActivity> {
        checkSearchedPanel(panelHeight = 777.dp, keyboardHeight = 300.dp)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `the top bar and the composer stay in view on a small screen while the expression panel is searched`() =
        runAndroidComposeUiTest<ComponentActivity> {
            checkSearchedPanel(panelHeight = 384.dp, keyboardHeight = 260.dp)
        }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `the search field stays in view on a small screen with a security notice above the composer`() = runAndroidComposeUiTest<ComponentActivity> {
        val notice = anIdentityChangeState(roomMemberIdentityStateChanges = listOf(aRoomMemberIdentityStateChange()))
        setMessagesView(aMessagesState().copy(expressionPanelState = OpenPanelState, identityChangeState = notice), panelHeight = 384.dp)
        showSystemBarsAndKeyboard(260.dp)

        val composer = onNodeWithTag(TestTags.textEditor.value, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val panel = boundsOfPanel()
        assertThat(panel.top).isAtLeast(composer.bottom)
        assertThat(panel.height).isAtLeast(with(density) { 100.dp.toPx() })
    }

    @Test
    fun `a keyboard's sticker reaches the panel, which is switched on only after the chat opened`() = runAndroidComposeUiTest<ComponentActivity> {
        val events = mutableListOf<ExpressionPanelEvent>()
        val chat = aMessagesState(composerState = aMessageComposerState(textEditorState = aTextEditorStateMarkdown()))
        var state by mutableStateOf(chat.copy(expressionPanelState = ExpressionPanelState.Disabled))
        setMessagesView { state }
        waitForIdle()

        state = chat.copy(expressionPanelState = WatchedPanelState(isOpen = false, eventSink = events::add))
        waitForIdle()
        val sticker = Uri.parse("content://keyboard/sticker")
        val clip = ClipData(ClipDescription("", arrayOf("image/webp.wasticker")), ClipData.Item(sticker))
        runOnUiThread {
            ViewCompat.performReceiveContent(messageField(), ContentInfoCompat.Builder(clip, ContentInfoCompat.SOURCE_INPUT_METHOD).build())
        }

        val received = events.filterIsInstance<ExpressionPanelEvent.ReceiveKeyboardContent>().map { it.content }
        assertThat(received).containsExactly(KeyboardContent(sticker, "image/webp.wasticker", isFromInputMethod = true))
    }

    @Test
    fun `the open panel closes when the keyboard opens for the message field, which kept its focus`() = runAndroidComposeUiTest<ComponentActivity> {
        val events = setMessagesViewWithOpenPanel()
        focusMessageField()
        assertThat(events).isEmpty()

        showSystemBarsAndKeyboard(300.dp)
        assertThat(events).containsExactly(ExpressionPanelEvent.Close)
    }

    @Test
    fun `the open panel stays while its search has the keyboard, and closes when the message field takes it over`() =
        runAndroidComposeUiTest<ComponentActivity> {
            val events = setMessagesViewWithOpenPanel()
            showSystemBarsAndKeyboard(300.dp)
            assertThat(events).isEmpty()

            focusMessageField()
            assertThat(events).containsExactly(ExpressionPanelEvent.Close)
        }

    @Test
    fun `the open panel stays while a dialog in front of the chat has the keyboard`() = runAndroidComposeUiTest<ComponentActivity> {
        var isWindowFocused by mutableStateOf(true)
        val events = setMessagesViewWithOpenPanel(isWindowFocused = { isWindowFocused })
        focusMessageField()

        isWindowFocused = false
        showSystemBarsAndKeyboard(300.dp)
        assertThat(messageField().isFocused).isTrue()
        assertThat(events).isEmpty()

        isWindowFocused = true
        waitForIdle()
        assertThat(events).containsExactly(ExpressionPanelEvent.Close)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setMessagesViewWithOpenPanel(isWindowFocused: () -> Boolean = { true }): List<ExpressionPanelEvent> {
        val events = mutableListOf<ExpressionPanelEvent>()
        val chat = aMessagesState(composerState = aMessageComposerState(textEditorState = aTextEditorStateMarkdown()))
        setMessagesView(isWindowFocused = isWindowFocused) { chat.copy(expressionPanelState = WatchedPanelState(isOpen = true, eventSink = events::add)) }
        showSystemBarsAndKeyboard(0.dp)
        return events
    }

    private fun AndroidComposeUiTest<ComponentActivity>.focusMessageField() {
        runOnIdle { assertThat(messageField().requestFocus()).isTrue() }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.messageField(): View =
        activity!!.window.decorView.findViewWithTag(TestTags.plainTextEditor.value)

    private fun AndroidComposeUiTest<ComponentActivity>.checkSearchedPanel(panelHeight: Dp, keyboardHeight: Dp) {
        setMessagesView(aMessagesState().copy(expressionPanelState = OpenPanelState), panelHeight)
        showSystemBarsAndKeyboard(0.dp)
        val panelBefore = boundsOfPanel()

        showSystemBarsAndKeyboard(keyboardHeight)
        val backButton = onNodeWithContentDescription(activity!!.getString(CommonStrings.action_back)).fetchSemanticsNode().boundsInRoot
        val composer = onNodeWithTag(TestTags.textEditor.value, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val panel = boundsOfPanel()
        val window = onNode(isRoot()).fetchSemanticsNode().boundsInRoot
        with(density) {
            assertThat(backButton.top).isAtLeast(STATUS_BAR_HEIGHT.toPx())
            assertThat(backButton.height).isAtLeast(40.dp.toPx())
            assertThat(composer.top).isAtLeast(backButton.bottom)
            assertThat(panel.top).isAtLeast(composer.bottom)
            assertThat(panel.bottom).isWithin(1f).of(window.bottom - keyboardHeight.toPx())
        }

        showSystemBarsAndKeyboard(0.dp)
        assertThat(boundsOfPanel()).isEqualTo(panelBefore)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.boundsOfPanel() = onNodeWithTag(PANEL_TAG).fetchSemanticsNode().boundsInRoot

    private fun AndroidComposeUiTest<ComponentActivity>.checkMessageOverPanel(panelHeight: Dp, keyboardHeight: Dp) {
        var actionCount = 0
        val message = SnackbarMessage(CommonStrings.common_error, actionResId = CommonStrings.action_retry, action = { actionCount++ })
        setMessagesView(aMessagesState().copy(expressionPanelState = OpenPanelState, snackbarMessage = message), panelHeight)
        showSystemBarsAndKeyboard(keyboardHeight)

        val retry = onNodeWithText(activity!!.getString(CommonStrings.action_retry))
        retry.assertIsDisplayed()
        val bounds = retry.fetchSemanticsNode().boundsInRoot
        val panel = onNodeWithTag(PANEL_TAG).fetchSemanticsNode().boundsInRoot
        val window = onNode(isRoot()).fetchSemanticsNode().boundsInRoot
        assertThat(bounds.top).isAtLeast(panel.top)
        assertThat(bounds.bottom).isAtMost(window.bottom - with(density) { maxOf(keyboardHeight, NAVIGATION_BAR_HEIGHT).toPx() })
        retry.performClick()
        waitForIdle()
        assertThat(actionCount).isEqualTo(1)
    }
}

private fun AndroidComposeUiTest<ComponentActivity>.showSystemBarsAndKeyboard(keyboardHeight: Dp) {
    fun Dp.px() = with(density) { roundToPx() }
    runOnIdle {
        ViewCompat.dispatchApplyWindowInsets(
            activity!!.window.decorView,
            WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR_HEIGHT.px(), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, NAVIGATION_BAR_HEIGHT.px()))
                .setVisible(WindowInsetsCompat.Type.ime(), keyboardHeight > 0.dp)
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboardHeight.px()))
                .build()
        )
    }
    waitForIdle()
}

private const val PANEL_TAG = "expression_panel"
private val PANEL_HEIGHT = 300.dp
private val STATUS_BAR_HEIGHT = 52.dp
private val NAVIGATION_BAR_HEIGHT = 24.dp

private object OpenPanelState : ExpressionPanelState by ExpressionPanelState.Disabled {
    override val isEnabled = true
    override val isOpen = true
}

private class WatchedPanelState(
    override val isOpen: Boolean,
    override val eventSink: (ExpressionPanelEvent) -> Unit,
) : ExpressionPanelState by ExpressionPanelState.Disabled {
    override val isEnabled = true
}

private class FixedHeightPanelRenderer(private val height: Dp) : ExpressionPanelRenderer {
    @Composable
    override fun ToggleButton(state: ExpressionPanelState, onClick: () -> Unit) = Unit

    @Composable
    override fun Panel(state: ExpressionPanelState, keyboardHeight: Dp, modifier: Modifier) {
        if (state.isOpen) Box(modifier.height(height).testTag(PANEL_TAG))
    }

    @Composable
    override fun Overlays(state: ExpressionPanelState) = Unit
}

private fun AndroidComposeUiTest<ComponentActivity>.setMessagesView(state: MessagesState, panelHeight: Dp = PANEL_HEIGHT) =
    setMessagesView(panelHeight) { state }

private fun AndroidComposeUiTest<ComponentActivity>.setMessagesView(
    panelHeight: Dp = PANEL_HEIGHT,
    isWindowFocused: () -> Boolean = { true },
    state: () -> MessagesState,
) {
    val windowInfo = object : WindowInfo {
        override val isWindowFocused get() = isWindowFocused()
    }
    setSafeContent {
        // The rich text editor cannot run here.
        CompositionLocalProvider(LocalInspectionMode provides true, LocalWindowInfo provides windowInfo) {
            MessagesView(
                state = state(),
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
                expressionPanelRenderer = FixedHeightPanelRenderer(panelHeight),
                customReactionBottomSheet = {},
            )
        }
    }
}
