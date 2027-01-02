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
import androidx.compose.ui.test.LayoutDirection
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.then
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.TestParameter
import io.element.android.features.messages.impl.timeline.aTimelineItemEvent
import io.element.android.features.messages.impl.timeline.model.TimelineItemGroupPosition
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemStickerContent
import io.element.android.libraries.designsystem.chatbackground.LocalChatBackgroundActive
import io.element.android.libraries.testtags.TestTag
import io.element.android.libraries.testtags.TestTags
import io.element.android.tests.testutils.robolectric.RobolectricTestParameter
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test
import org.robolectric.annotation.GraphicsMode

@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TimelineItemEventRowStickerTest : RobolectricTestParameter() {
    @Test
    fun `the sender name does not overlap the sticker or the avatar`(
        @TestParameter("1.0", "1.3", "2.0") fontScale: Float,
        @TestParameter isOverWallpaper: Boolean,
        @TestParameter layoutDirection: LayoutDirection,
    ) = runAndroidComposeUiTest<ComponentActivity> {
        setSafeContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.FontScale(fontScale) then DeviceConfigurationOverride.LayoutDirection(layoutDirection)
            ) {
                CompositionLocalProvider(LocalChatBackgroundActive provides isOverWallpaper) {
                    ATimelineItemEventRow(
                        event = aTimelineItemEvent(content = aTimelineItemStickerContent(), groupPosition = TimelineItemGroupPosition.First)
                    )
                }
            }
        }

        val name = boundsOf(TestTags.timelineItemSenderName)
        val avatar = boundsOf(TestTags.timelineItemSenderAvatar)
        val sticker = onAllNodesWithContentDescription("a body", substring = true, useUnmergedTree = true).onFirst().getUnclippedBoundsInRoot()
        val row = onRoot().getUnclippedBoundsInRoot()

        assertThat((sticker.top - name.bottom).value).isAtLeast(2.5f)
        assertThat((sticker.top - name.bottom).value).isAtMost(4.5f)
        if (layoutDirection == LayoutDirection.Ltr) {
            assertThat(name.left).isAtLeast(avatar.right)
            assertThat(sticker.left - row.left).isLessThan(row.right - sticker.right)
        } else {
            assertThat(name.right).isAtMost(avatar.left)
            assertThat(row.right - sticker.right).isLessThan(sticker.left - row.left)
        }
        assertThat(sticker.bottom - sticker.top).isGreaterThan(0.dp)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.boundsOf(tag: TestTag): DpRect =
        onNodeWithTag(tag.value, useUnmergedTree = true).getUnclippedBoundsInRoot()
}
