/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.libraries.designsystem.utils.snackbar

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test

class SnackbarHostStateTest : RobolectricTest() {
    private val dispatcher = SnackbarDispatcher()
    private var actionCount = 0

    @Test
    fun `clicking the action runs it once and shows the next message`() = runAndroidComposeUiTest<ComponentActivity> {
        setSnackbarHost()
        dispatcher.post(aMessageWithAction())
        dispatcher.post(SnackbarMessage(CommonStrings.common_link_copied_to_clipboard))

        onText(CommonStrings.common_error).assertIsDisplayed()
        onText(CommonStrings.action_retry).performClick()
        waitForIdle()

        assertThat(actionCount).isEqualTo(1)
        onText(CommonStrings.action_retry).assertDoesNotExist()
        onText(CommonStrings.common_link_copied_to_clipboard).assertIsDisplayed()
    }

    @Test
    fun `a message is dismissed after its duration without running the action`() = runAndroidComposeUiTest<ComponentActivity> {
        setSnackbarHost()
        dispatcher.post(aMessageWithAction())

        onText(CommonStrings.action_retry).assertIsDisplayed()
        mainClock.advanceTimeBy(SHORT_MILLIS)
        onText(CommonStrings.action_retry).assertIsDisplayed()
        mainClock.advanceTimeBy(LONG_MILLIS)

        onText(CommonStrings.common_error).assertDoesNotExist()
        assertThat(actionCount).isEqualTo(0)
    }

    @Test
    fun `a message without an action shows no button and is dismissed after the short duration`() = runAndroidComposeUiTest<ComponentActivity> {
        setSnackbarHost()
        dispatcher.post(SnackbarMessage(CommonStrings.common_error))

        onText(CommonStrings.common_error).assertIsDisplayed()
        onNode(hasClickAction()).assertDoesNotExist()
        mainClock.advanceTimeBy(SHORT_MILLIS)
        onText(CommonStrings.common_error).assertDoesNotExist()
    }

    private fun aMessageWithAction() = SnackbarMessage(
        messageResId = CommonStrings.common_error,
        duration = SnackbarDuration.Long,
        actionResId = CommonStrings.action_retry,
        action = { actionCount++ },
    )

    private fun AndroidComposeUiTest<ComponentActivity>.onText(@StringRes resId: Int): SemanticsNodeInteraction =
        onNodeWithText(activity!!.getString(resId))

    private fun AndroidComposeUiTest<ComponentActivity>.setSnackbarHost() {
        setSafeContent {
            CompositionLocalProvider(LocalSnackbarDispatcher provides dispatcher) {
                val message by dispatcher.collectSnackbarMessageAsState()
                SnackbarHost(rememberSnackbarHostState(message))
            }
        }
    }

    private companion object {
        // SnackbarDuration.Short is 4 s and SnackbarDuration.Long is 10 s. The extra second allows for the fade-out animation.
        const val SHORT_MILLIS = 5_000L
        const val LONG_MILLIS = 11_000L
    }
}
