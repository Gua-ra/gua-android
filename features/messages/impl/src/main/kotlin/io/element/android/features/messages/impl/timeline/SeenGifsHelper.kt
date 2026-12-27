/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.element.android.features.expressions.api.gif.SeenGif
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemImageContent
import io.element.android.libraries.matrix.ui.chatbackground.LocalLiveWallpaperHidden
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds

/**
 * Reports all the GIFs that are on the user's screen: the ones that stay there, not the ones that only arrive, scroll past or are under another screen.
 * One is reported until its message is out of view. If only the keyboard or the panel pushed it out, it is reported until the user scrolls, because it
 * comes back without the user looking for it.
 */
@Composable
internal fun SeenGifsHelper(
    lazyListState: LazyListState,
    timelineItems: ImmutableList<TimelineItem>,
    isCovered: Boolean,
    isPushedUp: Boolean,
    onGifsOnScreen: (List<SeenGif>) -> Unit,
) {
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    // The media viewer leaves the chat under it resumed.
    val isUnderOverlay = LocalLiveWallpaperHidden.current
    val isOnScreen = lifecycleState.isAtLeast(Lifecycle.State.RESUMED) && !isCovered && !isUnderOverlay
    val currentTimelineItems by rememberUpdatedState(timelineItems)
    var areOthersPushedOut by remember(isPushedUp) { mutableStateOf(isPushedUp) }
    val currentAreOthersPushedOut by rememberUpdatedState(areOthersPushedOut)
    val currentOnGifsOnScreen by rememberUpdatedState(onGifsOnScreen)
    val minVisibleHeight = with(LocalDensity.current) { MIN_VISIBLE_HEIGHT.roundToPx() }
    LaunchedEffect(lazyListState, isPushedUp) {
        lazyListState.interactionSource.interactions.first { it is DragInteraction.Start }
        areOthersPushedOut = false
    }
    var gifsOnScreen by remember { mutableStateOf(emptyList<SeenGif>()) }
    LaunchedEffect(lazyListState, isOnScreen, minVisibleHeight) {
        if (!isOnScreen) return@LaunchedEffect
        snapshotFlow { lazyListState.layoutInfo.visibleGifs(currentTimelineItems, minVisibleHeight) to currentAreOthersPushedOut }
            .collectLatest { (visibleGifs, areOthersStillThere) ->
                delay(SEEN_DELAY)
                val stillThere = gifsOnScreen.filter { gif -> areOthersStillThere || visibleGifs.any { it.gif.eventId == gif.eventId } }
                val gifs = (visibleGifs.filter { it.isInView }.map { it.gif } + stillThere).distinctBy { it.eventId }
                if (gifs.isEmpty() && gifsOnScreen.isEmpty()) return@collectLatest
                gifsOnScreen = gifs
                // Also without a change: a GIF was not remembered if its chat was hidden, and it may not be any more.
                currentOnGifsOnScreen(gifs)
            }
    }
}

private data class VisibleGif(
    val gif: SeenGif,
    val isInView: Boolean,
)

/** The newest message comes first. A row is in view when half of it, or [minVisibleHeight] of a tall one, is visible. */
private fun LazyListLayoutInfo.visibleGifs(timelineItems: List<TimelineItem>, minVisibleHeight: Int): List<VisibleGif> {
    return visibleItemsInfo.mapNotNull { info ->
        val visibleHeight = min(info.offset + info.size, viewportEndOffset) - max(info.offset, viewportStartOffset)
        if (visibleHeight <= 0) return@mapNotNull null
        // The layout can be older than the items.
        val gif = timelineItems.getOrNull(info.index)?.takeIf { it.identifier() == info.key }?.toSeenGif() ?: return@mapNotNull null
        VisibleGif(gif, isInView = visibleHeight >= min(info.size / 2, minVisibleHeight))
    }
}

private fun TimelineItem.toSeenGif(): SeenGif? {
    val event = this as? TimelineItem.Event ?: return null
    val image = (event.content as? TimelineItemImageContent)?.takeIf { it.isAnimated } ?: return null
    return SeenGif(eventId = event.eventId ?: return null, width = image.width, height = image.height)
}

private val MIN_VISIBLE_HEIGHT = 120.dp
private val SEEN_DELAY = 500.milliseconds
