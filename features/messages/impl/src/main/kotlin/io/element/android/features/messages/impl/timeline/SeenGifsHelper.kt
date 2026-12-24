/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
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
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds

/** Reports the GIFs that stay on the user's screen, and not the ones that only arrive, scroll past or are under another screen. */
@Composable
internal fun SeenGifsHelper(
    lazyListState: LazyListState,
    timelineItems: ImmutableList<TimelineItem>,
    isCovered: Boolean,
    onSeeGifs: (List<SeenGif>) -> Unit,
) {
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    // The media viewer leaves the chat under it resumed.
    val isUnderOverlay = LocalLiveWallpaperHidden.current
    val isOnScreen = lifecycleState.isAtLeast(Lifecycle.State.RESUMED) && !isCovered && !isUnderOverlay
    val currentTimelineItems by rememberUpdatedState(timelineItems)
    val currentOnSeeGifs by rememberUpdatedState(onSeeGifs)
    val minVisibleHeight = with(LocalDensity.current) { MIN_VISIBLE_HEIGHT.roundToPx() }
    LaunchedEffect(lazyListState, isOnScreen, minVisibleHeight) {
        if (!isOnScreen) return@LaunchedEffect
        snapshotFlow { lazyListState.layoutInfo.gifsOnScreen(currentTimelineItems, minVisibleHeight) }
            .collectLatest { gifs ->
                if (gifs.isEmpty()) return@collectLatest
                delay(SEEN_DELAY)
                currentOnSeeGifs(gifs)
            }
    }
}

/** The newest message comes first. A row counts when half of it, or [minVisibleHeight] of a tall one, is visible. */
internal fun LazyListLayoutInfo.gifsOnScreen(timelineItems: List<TimelineItem>, minVisibleHeight: Int): List<SeenGif> {
    return visibleItemsInfo.mapNotNull { info ->
        val visibleHeight = min(info.offset + info.size, viewportEndOffset) - max(info.offset, viewportStartOffset)
        if (visibleHeight < min(info.size / 2, minVisibleHeight)) return@mapNotNull null
        // The layout can be older than the items.
        timelineItems.getOrNull(info.index)?.takeIf { it.identifier() == info.key }?.toSeenGif()
    }
}

private fun TimelineItem.toSeenGif(): SeenGif? {
    val event = this as? TimelineItem.Event ?: return null
    val image = (event.content as? TimelineItemImageContent)?.takeIf { it.isAnimated } ?: return null
    return SeenGif(eventId = event.eventId ?: return null, width = image.width, height = image.height)
}

private val MIN_VISIBLE_HEIGHT = 120.dp
private val SEEN_DELAY = 500.milliseconds
