/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Inject
import io.element.android.features.expressions.impl.gif.ChatGif
import io.element.android.features.expressions.impl.gif.ChatGifEntry
import io.element.android.features.expressions.impl.gif.DefaultSeenGifs
import io.element.android.features.expressions.impl.gif.RememberedGifs
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarDispatcher
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarMessage
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.matrix.api.media.MediaPreviewService
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** The section "From your chats" of the GIF tab. */
@Inject
class ChatGifsPresenter(
    private val seenGifs: DefaultSeenGifs,
    private val mediaPreviewService: MediaPreviewService,
    private val snackbarDispatcher: SnackbarDispatcher,
    @SessionCoroutineScope private val sessionCoroutineScope: CoroutineScope,
) {
    suspend fun isStillThere(gif: ChatGif): Boolean = seenGifs.isStillThere(gif)

    @Composable
    fun present(isShown: Boolean): ChatGifsState {
        val coroutineScope = rememberCoroutineScope()
        // Not followed while the section is closed, because every GIF seen in the chat changes it.
        val remembered by key(isShown) {
            remember { if (isShown) seenGifs.content else flowOf(RememberedGifs()) }.collectAsState(initial = RememberedGifs())
        }
        val mediaPreviewConfig by mediaPreviewService.mediaPreviewConfigFlow.collectAsState()
        var content by remember { mutableStateOf<ChatGifsContent>(ChatGifsContent.Loading) }
        var unread by remember { mutableStateOf(emptyList<ChatGifEntry>()) }
        var reload by remember { mutableIntStateOf(0) }
        var loadMoreJob by remember { mutableStateOf<Job?>(null) }

        LaunchedEffect(isShown, mediaPreviewConfig, reload) {
            loadMoreJob?.cancel()
            if (!isShown) {
                // The messages are read again on every opening, so that one deleted or hidden since then is not shown.
                content = ChatGifsContent.Loading
                return@LaunchedEffect
            }
            val page = seenGifs.page(seenGifs.content.first().entries, shown = emptyList())
            unread = page.rest
            content = if (page.isUnavailable) {
                ChatGifsContent.Error
            } else {
                ChatGifsContent.Loaded(page.gifs.toImmutableList(), hasNext = page.rest.isNotEmpty(), isLoadingMore = false)
            }
        }

        fun loadMore() {
            val loaded = content as? ChatGifsContent.Loaded ?: return
            if (!loaded.hasNext || loaded.isLoadingMore) return
            content = loaded.copy(isLoadingMore = true)
            loadMoreJob = coroutineScope.launch {
                val page = seenGifs.page(unread, shown = loaded.items)
                unread = page.rest
                // Not the items from before the wait: a chat may have been hidden since.
                val items = (content as? ChatGifsContent.Loaded)?.items ?: return@launch
                content = ChatGifsContent.Loaded(
                    items = (items + page.gifs).toImmutableList(),
                    hasNext = page.rest.isNotEmpty() && !page.isUnavailable,
                    isLoadingMore = false,
                )
            }
        }

        // Not tied to the screen, so that leaving the chat does not undo what the user asked for.
        fun launchEdit(edit: suspend () -> Result<Unit>, onSuccess: () -> Unit = {}) {
            sessionCoroutineScope.launch {
                edit()
                    .onSuccess { onSuccess() }
                    .onFailure { snackbarDispatcher.post(SnackbarMessage(CommonStrings.error_unknown)) }
            }
        }

        fun handleEvent(event: ChatGifsEvent) {
            when (event) {
                ChatGifsEvent.LoadMore -> loadMore()
                ChatGifsEvent.Retry -> {
                    content = ChatGifsContent.Loading
                    reload++
                }
                is ChatGifsEvent.HideChat -> launchEdit({ seenGifs.hideRoom(event.roomId) }) {
                    (content as? ChatGifsContent.Loaded)?.let { loaded ->
                        content = loaded.copy(items = loaded.items.filterNot { it.entry.roomId == event.roomId }.toImmutableList())
                    }
                    // A picture that was left out as the same one may still be in another chat.
                    reload++
                }
                ChatGifsEvent.ShowHiddenChats -> launchEdit(seenGifs::showHiddenRooms)
                ChatGifsEvent.Clear -> launchEdit(seenGifs::clear) { reload++ }
            }
        }

        return ChatGifsState(
            content = content,
            hasEntries = remembered.entries.isNotEmpty(),
            hiddenChatCount = remembered.hiddenRooms.size,
            eventSink = ::handleEvent,
        )
    }
}
