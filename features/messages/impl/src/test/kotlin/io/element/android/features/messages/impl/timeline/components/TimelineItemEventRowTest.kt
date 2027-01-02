/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.messages.impl.timeline.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.TestParameter
import io.element.android.features.messages.impl.timeline.aTimelineItemEvent
import io.element.android.features.messages.impl.timeline.model.TimelineItemGroupPosition
import io.element.android.libraries.designsystem.chatbackground.LocalChatBackgroundActive
import io.element.android.libraries.testtags.TestTag
import io.element.android.libraries.testtags.TestTags
import io.element.android.tests.testutils.robolectric.RobolectricTestParameter
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test
import org.robolectric.annotation.GraphicsMode

@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TimelineItemEventRowTest : RobolectricTestParameter() {
    @Test
    fun `the sender name is clear of the bubble and the avatar overlaps its corner`(
        @TestParameter("1.0", "1.3", "2.0") fontScale: Float,
        @TestParameter isOverWallpaper: Boolean,
    ) = runAndroidComposeUiTest<ComponentActivity> {
        setSafeContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
                CompositionLocalProvider(LocalChatBackgroundActive provides isOverWallpaper) {
                    ATimelineItemEventRow(event = aTimelineItemEvent(groupPosition = TimelineItemGroupPosition.First))
                }
            }
        }

        val bubbleTop = boundsOf(TestTags.messageBubble).top
        // Without its capsule, the name is shorter than the avatar at the default text size, so the avatar sets the distance.
        val expectedGap = if (fontScale == 1f && !isOverWallpaper) 4.dp else 3.dp
        assertThat((bubbleTop - boundsOf(TestTags.timelineItemSenderName).bottom).value).isWithin(0.5f).of(expectedGap.value)
        assertThat((bubbleTop - boundsOf(TestTags.timelineItemSenderAvatar).bottom).value).isWithin(0.5f).of(NEGATIVE_MARGIN_FOR_BUBBLE.value)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.boundsOf(tag: TestTag): DpRect =
        onNodeWithTag(tag.value, useUnmergedTree = true).getUnclippedBoundsInRoot()
}
