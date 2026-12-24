/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.cash.molecule.RecompositionMode
import app.cash.molecule.moleculeFlow
import app.cash.turbine.TurbineTestContext
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.impl.gif.ChatGifsFixture
import io.element.android.features.expressions.impl.gif.ChatGifsFixture.Companion.FAMILY
import io.element.android.features.expressions.impl.gif.ChatGifsFixture.Companion.OPEN_GROUP
import io.element.android.features.expressions.impl.gif.ChatGifsFixture.Companion.aGifMessage
import io.element.android.features.expressions.impl.gif.ChatGifsFixture.Companion.eventId
import io.element.android.features.expressions.impl.gif.DefaultSeenGifs
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarDispatcher
import io.element.android.libraries.matrix.api.media.MediaPreviewValue
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatGifsPresenterTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private var isShown by mutableStateOf(true)

    @Test
    fun `without entries the section is empty and has no menu`() = runTest {
        testPresenter(aFixture()) {
            val state = awaitNames()

            assertThat(state.hasEntries).isFalse()
            assertThat(state.hiddenChatCount).isEqualTo(0)
        }
    }

    @Test
    fun `no message is read until the section is opened, and all are read again on the next opening`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a", "b")
        isShown = false
        testPresenter(fixture) {
            assertThat(awaitItem().content).isEqualTo(ChatGifsContent.Loading)
            expectNoEvents()
            assertThat(fixture.readMessages).isEmpty()

            isShown = true
            awaitNames("a", "b")
            isShown = false
            consumeItemsUntilPredicate { it.content == ChatGifsContent.Loading }

            fixture.messages[eventId("a")] = Result.success(null)
            isShown = true
            awaitNames("b")
        }
    }

    @Test
    fun `more GIFs load at the end of the grid`() = runTest {
        val fixture = aFixture()
        val names = Array(DefaultSeenGifs.PAGE_SIZE + 1) { "g$it" }
        fixture.see(FAMILY, *names)
        testPresenter(fixture) {
            val first = awaitNames(*names.copyOf(DefaultSeenGifs.PAGE_SIZE).requireNoNulls())
            assertThat((first.content as ChatGifsContent.Loaded).hasNext).isTrue()

            first.eventSink(ChatGifsEvent.LoadMore)
            val all = awaitNames(*names)
            assertThat((all.content as ChatGifsContent.Loaded).hasNext).isFalse()
        }
    }

    @Test
    fun `hiding a chat takes its GIFs away, and the menu can show the chat again`() = runTest {
        val fixture = aFixture()
        fixture.see(OPEN_GROUP, "b")
        fixture.see(FAMILY, "a")
        testPresenter(fixture) {
            awaitNames("a", "b").eventSink(ChatGifsEvent.HideChat(FAMILY))
            awaitNames("b")
            val hidden = consumeItemsUntilPredicate { it.hiddenChatCount == 1 && it.names() == listOf("b") }.last()

            hidden.eventSink(ChatGifsEvent.ShowHiddenChats)
            consumeItemsUntilPredicate { it.hiddenChatCount == 0 }
            assertThat(fixture.rememberedNames()).containsExactly("b")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `hiding a chat shows a picture that was left out because the chat had it too`() = runTest {
        val fixture = aFixture()
        fixture.see(OPEN_GROUP, "copy")
        fixture.see(FAMILY, "a")
        fixture.messages[eventId("copy")] = Result.success(aGifMessage("copy", url = "mxc://gua.global/a"))
        testPresenter(fixture) {
            awaitNames("a").eventSink(ChatGifsEvent.HideChat(FAMILY))
            awaitNames("copy")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `clearing empties the section`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a")
        testPresenter(fixture) {
            awaitNames("a").eventSink(ChatGifsEvent.Clear)
            awaitNames()
            assertThat(fixture.rememberedNames()).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `turning media previews off takes the GIFs away at once`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a")
        testPresenter(fixture) {
            awaitNames("a")
            fixture.hideMedia(MediaPreviewValue.Off)
            awaitNames()
            assertThat(fixture.rememberedNames()).containsExactly("a")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `when no message can be read now it can be tried again`() = runTest {
        val fixture = aFixture()
        fixture.see(FAMILY, "a")
        fixture.messages[eventId("a")] = Result.failure(Exception("offline"))
        testPresenter(fixture) {
            val failed = consumeItemsUntilPredicate { it.content == ChatGifsContent.Error }.last()

            fixture.messages[eventId("a")] = Result.success(aGifMessage("a"))
            failed.eventSink(ChatGifsEvent.Retry)
            awaitNames("a")
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun ChatGifsState.names(): List<String>? =
        (content as? ChatGifsContent.Loaded)?.items?.map { it.entry.eventId.value.drop(1) }

    private suspend fun TurbineTestContext<ChatGifsState>.awaitNames(vararg names: String): ChatGifsState =
        consumeItemsUntilPredicate { it.names() == names.toList() }.last().also { assertThat(it.names()).isEqualTo(names.toList()) }

    private fun TestScope.aFixture() = ChatGifsFixture(temporaryFolder.newFolder(), backgroundScope)

    private suspend fun TestScope.testPresenter(fixture: ChatGifsFixture, validate: suspend TurbineTestContext<ChatGifsState>.() -> Unit) {
        val presenter = ChatGifsPresenter(
            seenGifs = fixture.seenGifs,
            mediaPreviewService = fixture.mediaPreviewService,
            snackbarDispatcher = SnackbarDispatcher(),
            sessionCoroutineScope = backgroundScope,
        )
        moleculeFlow(RecompositionMode.Immediate) { presenter.present(isShown) }.test(validate = validate)
    }
}
