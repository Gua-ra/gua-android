/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.chatbackground.impl

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundPreset
import io.element.android.libraries.chatbackground.api.nameRes
import io.element.android.libraries.matrix.ui.chatbackground.aChatBackgroundPhoto
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.ensureCalledOnce
import io.element.android.tests.testutils.pressBack
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.annotation.Config

class ChatBackgroundViewTest : RobolectricTest() {
    @Test
    fun `clicking on back invokes the callback`() = runAndroidComposeUiTest {
        ensureCalledOnce {
            setChatBackgroundView(aChatBackgroundState(eventSink = EventsRecorder(expectEvents = false)), onBackClick = it)
            pressBack()
        }
    }

    @Test
    fun `the preview is announced with the name of the background`() = runAndroidComposeUiTest {
        setChatBackgroundView(aChatBackgroundState(current = aChatBackgroundPhoto()))
        val context: Context = activity!!
        onNodeWithContentDescription(
            "${context.getString(R.string.gua_chat_background_preview_a11y)}, ${context.getString(aChatBackgroundPhoto().nameRes)}"
        ).assertExists()
    }

    @Test
    fun `clicking on a preset selects it`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<ChatBackgroundEvent>()
        setChatBackgroundView(aChatBackgroundState(eventSink = eventsRecorder))
        onNodeWithText(activity!!.getString(ChatBackgroundPreset.Mint.nameRes)).performClick()
        eventsRecorder.assertSingle(ChatBackgroundEvent.SelectPreset(ChatBackgroundPreset.Mint))
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-420dpi")
    fun `presets have equal sizes when the available width does not divide evenly`() = runAndroidComposeUiTest {
        setChatBackgroundView(aChatBackgroundState())
        val sizes = ChatBackgroundPreset.entries.map { onNodeWithText(activity!!.getString(it.nameRes)).fetchSemanticsNode().size }
        assertThat(sizes.toSet()).hasSize(1)
    }

    @Test
    fun `the current preset is marked as selected`() = runAndroidComposeUiTest {
        setChatBackgroundView(aChatBackgroundState(current = ChatBackground.Preset(ChatBackgroundPreset.Sky)))
        onNodeWithText(activity!!.getString(ChatBackgroundPreset.Sky.nameRes)).assertIsSelected()
    }

    @Test
    fun `the set button is disabled until another background is selected`() = runAndroidComposeUiTest {
        setChatBackgroundView(aChatBackgroundState(eventSink = EventsRecorder(expectEvents = false)))
        clickOn(R.string.gua_chat_background_action_set)
    }

    @Test
    fun `clicking on set applies the selected background`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<ChatBackgroundEvent>()
        setChatBackgroundView(aChatBackgroundState(selection = ChatBackground.Preset(ChatBackgroundPreset.Night), eventSink = eventsRecorder))
        clickOn(R.string.gua_chat_background_action_set)
        eventsRecorder.assertSingle(ChatBackgroundEvent.Apply)
    }

    @Test
    fun `clicking on remove removes the current background`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<ChatBackgroundEvent>()
        setChatBackgroundView(aChatBackgroundState(current = ChatBackground.Preset(ChatBackgroundPreset.Sand), eventSink = eventsRecorder))
        clickOn(R.string.gua_chat_background_action_remove)
        eventsRecorder.assertSingle(ChatBackgroundEvent.Remove)
    }

    @Test
    fun `choose photo opens the photo picker`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<ChatBackgroundEvent>()
        setChatBackgroundView(aChatBackgroundState(eventSink = eventsRecorder))
        scrollToAndClick(R.string.gua_chat_background_choose_photo)
        eventsRecorder.assertSingle(ChatBackgroundEvent.ChoosePhoto)
    }

    @Test
    fun `presets and photos cannot be selected without permission`() = runAndroidComposeUiTest {
        setChatBackgroundView(aChatBackgroundState(canChange = false, eventSink = EventsRecorder(expectEvents = false)))
        onNodeWithText(activity!!.getString(ChatBackgroundPreset.Mint.nameRes)).performClick()
        scrollToAndClick(R.string.gua_chat_background_choose_photo)
    }

    @Test
    fun `a successful change closes the screen`() = runAndroidComposeUiTest {
        ensureCalledOnce {
            setChatBackgroundView(aChatBackgroundState(action = AsyncAction.Success(Unit)), onDone = it)
        }
    }

    @Test
    fun `the set button applies the photo and back discards it`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<ChatBackgroundEvent>()
        setChatBackgroundView(aChatBackgroundState(photoDraft = aChatBackgroundPhotoDraft(), eventSink = eventsRecorder))
        clickOn(R.string.gua_chat_background_preview_dark)
        clickOn(R.string.gua_chat_background_action_set)
        pressBack()
        eventsRecorder.assertList(
            listOf(ChatBackgroundEvent.SetDarkPreview(true), ChatBackgroundEvent.Apply, ChatBackgroundEvent.DiscardPhoto)
        )
    }

    @Test
    fun `accessibility actions move the photo in the labelled direction`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<ChatBackgroundEvent>()
        setChatBackgroundView(aChatBackgroundState(photoDraft = aChatBackgroundPhotoDraft(), eventSink = eventsRecorder))
        val context: Context = activity!!
        val frame = onNodeWithContentDescription(
            "${context.getString(R.string.gua_chat_background_preview_a11y)}, ${context.getString(R.string.gua_chat_background_position_hint)}"
        )
        listOf(
            R.string.gua_chat_background_a11y_move_left,
            R.string.gua_chat_background_a11y_move_right,
            R.string.gua_chat_background_a11y_move_up,
            R.string.gua_chat_background_a11y_move_down,
        ).forEach { label ->
            frame.performCustomAccessibilityActionWithLabel(context.getString(label))
        }
        val center = ChatBackground.Photo.DEFAULT_ALIGN
        eventsRecorder.assertList(
            listOf(
                ChatBackgroundEvent.SetPhotoAlign(center + 100, center),
                ChatBackgroundEvent.SetPhotoAlign(center - 100, center),
                ChatBackgroundEvent.SetPhotoAlign(center, center + 100),
                ChatBackgroundEvent.SetPhotoAlign(center, center - 100),
            )
        )
    }

    @Test
    fun `the photo preview cannot set the photo without permission`() = runAndroidComposeUiTest {
        setChatBackgroundView(
            aChatBackgroundState(photoDraft = aChatBackgroundPhotoDraft(), canChange = false, eventSink = EventsRecorder(expectEvents = false))
        )
        clickOn(R.string.gua_chat_background_action_set)
    }
}

private fun AndroidComposeUiTest<ComponentActivity>.scrollToAndClick(@StringRes res: Int) {
    onNode(hasText(activity!!.getString(res)) and hasClickAction()).performScrollTo().performClick()
}

private fun AndroidComposeUiTest<ComponentActivity>.setChatBackgroundView(
    state: ChatBackgroundState,
    onBackClick: () -> Unit = EnsureNeverCalled(),
    onDone: () -> Unit = EnsureNeverCalled(),
) {
    setContent {
        ChatBackgroundView(
            state = state,
            onBackClick = onBackClick,
            onDone = onDone,
        )
    }
}
