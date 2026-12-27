/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.messages.impl.timeline

import androidx.activity.ComponentActivity
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.gif.SeenGif
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemImageContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemImageContent
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.ui.chatbackground.LocalLiveWallpaperHidden
import io.element.android.tests.testutils.FakeLifecycleOwner
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.runBlocking
import org.junit.Test

class SeenGifsHelperTest : RobolectricTest() {
    private val reports = mutableListOf<List<SeenGif>>()
    private val timelineItems = mutableStateOf(persistentListOf<TimelineItem>())
    private val isCovered = mutableStateOf(false)
    private val isUnderMediaViewer = mutableStateOf(false)
    private val isPushedUp = mutableStateOf(false)
    private val listHeight = mutableStateOf(LIST_HEIGHT)
    private val lifecycleOwner = FakeLifecycleOwner(Lifecycle.State.RESUMED)
    private val lazyListState = LazyListState()

    @Test
    fun `a GIF that stays on screen is seen once, a picture is not`() = runAndroidComposeUiTest {
        show(aGif("a"), anEvent("picture", isAnimated = false), aGif("b"))
        advanceTimeBy(400)
        assertThat(reports).isEmpty()

        advanceTimeBy(2_000)

        assertThat(reports).containsExactly(listOf(aSeenGif("a"), aSeenGif("b")))
    }

    @Test
    fun `a GIF that is only passed or is barely visible is not seen`() = runAndroidComposeUiTest {
        // The newest message is at the bottom of the list.
        val older = Array(9) { anEvent("$it", isAnimated = false) }
        show(aGif("newest"), anEvent("picture", isAnimated = false), aGif("cut", height = 260), aGif("passed"), *older)
        advanceTimeBy(1_000)
        assertThat(reports.last()).containsExactly(aSeenGif("newest"))

        runOnIdle { runBlocking { lazyListState.scrollToItem(3) } }
        advanceTimeBy(300)
        runOnIdle { runBlocking { lazyListState.scrollToItem(6) } }
        advanceTimeBy(1_000)

        assertThat(reports.flatten().toSet()).containsExactly(aSeenGif("newest"))
    }

    @Test
    fun `a GIF under another screen is seen only when the chat is back`() = runAndroidComposeUiTest {
        isCovered.value = true
        show(aGif("a"))
        advanceTimeBy(1_000)
        runOnIdle {
            isUnderMediaViewer.value = true
            isCovered.value = false
        }
        advanceTimeBy(1_000)
        runOnIdle {
            lifecycleOwner.givenState(Lifecycle.State.STARTED)
            isUnderMediaViewer.value = false
        }
        advanceTimeBy(1_000)
        assertThat(reports).isEmpty()

        runOnIdle { lifecycleOwner.givenState(Lifecycle.State.RESUMED) }
        advanceTimeBy(1_000)

        assertThat(reports).containsExactly(listOf(aSeenGif("a")))
    }

    @Test
    fun `a GIF is on screen until its message is out of view`() = runAndroidComposeUiTest {
        val older = Array(9) { anEvent("$it", isAnimated = false) }
        show(aGif("a"), *older)
        advanceTimeBy(1_000)

        scrollTo(0, offset = HEIGHT - 10)
        assertThat(reports.last()).containsExactly(aSeenGif("a"))
        scrollTo(2)
        assertThat(reports.last()).isEmpty()
        scrollTo(0)
        assertThat(reports.last()).containsExactly(aSeenGif("a"))
    }

    @Test
    fun `a GIF that the keyboard or the panel pushes out of view stays on screen`() = runAndroidComposeUiTest {
        show(aGif("a"), anEvent("picture", isAnimated = false), aGif("b"))
        advanceTimeBy(1_000)

        runOnIdle {
            isPushedUp.value = true
            listHeight.value = HEIGHT
        }
        advanceTimeBy(1_000)
        runOnIdle {
            isPushedUp.value = false
            listHeight.value = LIST_HEIGHT
        }
        advanceTimeBy(1_000)

        assertThat(reports.distinct()).containsExactly(listOf(aSeenGif("a"), aSeenGif("b")))
    }

    @Test
    fun `a GIF that the user scrolls away leaves the screen, also while the keyboard shows`() = runAndroidComposeUiTest {
        val older = Array(9) { anEvent("$it", isAnimated = false) }
        show(aGif("a"), *older)
        advanceTimeBy(1_000)
        runOnIdle { isPushedUp.value = true }
        advanceTimeBy(1_000)

        runOnIdle { (lazyListState.interactionSource as MutableInteractionSource).tryEmit(DragInteraction.Start()) }
        scrollTo(2)
        assertThat(reports.last()).isEmpty()
        scrollTo(0)
        assertThat(reports.last()).containsExactly(aSeenGif("a"))
    }

    @Test
    fun `a GIF stays on screen while another screen is over the chat, and is reported again after that`() = runAndroidComposeUiTest {
        show(aGif("a"))
        advanceTimeBy(1_000)

        runOnIdle { isUnderMediaViewer.value = true }
        advanceTimeBy(1_000)
        assertThat(reports).hasSize(1)
        runOnIdle { isUnderMediaViewer.value = false }
        advanceTimeBy(1_000)

        assertThat(reports).containsExactly(listOf(aSeenGif("a")), listOf(aSeenGif("a")))
    }

    @Test
    fun `a GIF being sent is seen once it has an event id`() = runAndroidComposeUiTest {
        val sending = aGif("a").copy(eventId = null)
        show(sending)
        advanceTimeBy(1_000)
        assertThat(reports).isEmpty()

        runOnIdle { timelineItems.value = persistentListOf(sending.copy(eventId = EventId("\$a"))) }
        advanceTimeBy(1_000)

        assertThat(reports).containsExactly(listOf(aSeenGif("a")))
    }

    private fun AndroidComposeUiTest<ComponentActivity>.show(vararg events: TimelineItem.Event) {
        timelineItems.value = persistentListOf(*events)
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(
                LocalLifecycleOwner provides lifecycleOwner,
                LocalLiveWallpaperHidden provides isUnderMediaViewer.value,
            ) {
                LazyColumn(modifier = Modifier.height(listHeight.value.dp), state = lazyListState, reverseLayout = true) {
                    items(timelineItems.value, key = { it.identifier() }) { item ->
                        val image = (item as TimelineItem.Event).content as TimelineItemImageContent
                        Spacer(Modifier.fillMaxWidth().height(image.height!!.dp))
                    }
                }
                SeenGifsHelper(
                    lazyListState = lazyListState,
                    timelineItems = timelineItems.value,
                    isCovered = isCovered.value,
                    isPushedUp = isPushedUp.value,
                    onGifsOnScreen = { reports += it },
                )
            }
        }
    }

    private fun AndroidComposeUiTest<ComponentActivity>.advanceTimeBy(milliseconds: Long) {
        // The clock is stopped, so what a frame changes reaches the helper only when the main thread is idle.
        repeat(2) {
            mainClock.advanceTimeByFrame()
            waitForIdle()
        }
        mainClock.advanceTimeBy(milliseconds)
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.scrollTo(index: Int, offset: Int = 0) {
        val scrollOffset = with(density) { offset.dp.roundToPx() }
        runOnIdle { runBlocking { lazyListState.scrollToItem(index, scrollOffset) } }
        advanceTimeBy(1_000)
    }

    private fun aGif(name: String, height: Int = HEIGHT) = anEvent(name, isAnimated = true, height = height)

    private fun anEvent(name: String, isAnimated: Boolean, height: Int = HEIGHT) = aTimelineItemEvent(
        eventId = EventId("\$$name"),
        content = aTimelineItemImageContent(width = 200, height = height).copy(isAnimated = isAnimated),
    )

    private fun aSeenGif(name: String) = SeenGif(eventId = EventId("\$$name"), width = 200, height = HEIGHT)
}

private const val LIST_HEIGHT = 280
private const val HEIGHT = 90
