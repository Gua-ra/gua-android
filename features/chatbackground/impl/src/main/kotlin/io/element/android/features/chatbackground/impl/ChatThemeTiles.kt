/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.chatbackground.impl

import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.designsystem.chatbackground.LocalChatBackgroundActive
import io.element.android.libraries.designsystem.chatbackground.bubbleBackground
import io.element.android.libraries.designsystem.chatbackground.incomingBubbleStyle
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.matrix.ui.chatbackground.ChatBackgroundCanvas
import io.element.android.libraries.matrix.ui.chatbackground.LiveThumbnails
import io.element.android.libraries.matrix.ui.chatbackground.outgoingBubbleColor

private val TILE_WIDTH = 88.dp
private val TILE_SHAPE = RoundedCornerShape(10.dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatThemeSectionTitle(
    @StringRes titleRes: Int,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    // Under large text the action wraps below the title.
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(end = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(titleRes),
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
            style = ElementTheme.typography.fontBodyLgMedium,
            color = ElementTheme.colors.textPrimary,
        )
        if (action != null) {
            Box(modifier = Modifier.padding(top = 8.dp)) { action() }
        }
    }
}

/** Where a screen with a row of tiles per section is scrolled. */
internal data class ChatThemeTilesScrollState(val screen: ScrollState, val rows: Map<ChatThemeSection, LazyListState>) {
    val isScrollInProgress: Boolean
        get() = screen.isScrollInProgress || rows.values.any { it.isScrollInProgress }
}

@Composable
internal fun ChatThemeTileRow(
    state: LazyListState,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    val density = LocalDensity.current
    // A lazy row is only as tall as its visible tiles, so it keeps its tallest height and never moves the rows below while scrolling.
    var minHeight by remember { mutableStateOf(0.dp) }
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .onSizeChanged { size ->
                val height = with(density) { size.height.toDp() }
                if (height > minHeight) minHeight = height
            }
            .selectableGroup(),
        state = state,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** [photoName] names the photo of a tile whose [label] says something else. */
@Composable
internal fun ChatThemeTile(
    theme: ChatTheme,
    label: String,
    isSelected: Boolean,
    enabled: Boolean,
    showsBubbles: Boolean,
    thumbnails: LiveThumbnails?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showsLabel: Boolean = true,
    photoName: String? = null,
) {
    val bubbleDescription = if (showsBubbles) {
        val bubble = theme.outgoingBubble(ElementTheme.isLightTheme)
        stringResource(R.string.gua_chat_theme_bubble_a11y, stringResource(bubble?.nameRes ?: R.string.gua_chat_theme_bubble_standard))
    } else {
        null
    }
    val isLive = (theme.background as? ChatBackground.Art)?.artwork?.isLive == true
    val liveDescription = if (isLive) stringResource(R.string.gua_chat_theme_live_badge) else null
    val description = listOfNotNull(label, photoName, liveDescription, bubbleDescription).joinToString(", ")
    Column(
        modifier = modifier
            .width(TILE_WIDTH)
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = isSelected, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(9f / 16f)
                .clip(TILE_SHAPE)
                .border(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) ElementTheme.colors.borderInteractivePrimary else ElementTheme.colors.borderInteractiveSecondary,
                    shape = TILE_SHAPE,
                )
                .clearAndSetSemantics { contentDescription = description },
        ) {
            ChatBackgroundCanvas(background = theme.background, modifier = Modifier.fillMaxSize(), thumbnails = thumbnails)
            // The badge stays off the top edge, where a long translation would run into the selection check.
            if (showsBubbles) {
                TileBubbles(theme = theme, isLive = isLive)
            } else if (isLive) {
                LiveBadge(modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp))
            }
            if (isSelected) {
                SelectedBadge(modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
        }
        listOfNotNull(label.takeIf { showsLabel }, photoName).forEach { name ->
            Text(
                text = name,
                // The tile's description already reads the name.
                modifier = Modifier.clearAndSetSemantics {},
                style = ElementTheme.typography.fontBodySmRegular,
                color = if (enabled) ElementTheme.colors.textPrimary else ElementTheme.colors.textDisabled,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TileBubbles(theme: ChatTheme, isLive: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom),
    ) {
        // The incoming bubble follows the tile's wallpaper, not the screen's.
        CompositionLocalProvider(LocalChatBackgroundActive provides (theme.background != ChatBackground.None)) {
            val incoming = incomingBubbleStyle()
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.65f)
                    .height(14.dp)
                    .bubbleBackground(incoming.color, RoundedCornerShape(7.dp), incoming.hasShadow),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.End)
                .fillMaxWidth(0.65f)
                .height(14.dp)
                .background(theme.outgoingBubbleColor(), RoundedCornerShape(7.dp)),
        )
        if (isLive) {
            LiveBadge(modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun LiveBadge(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.gua_chat_theme_live_badge),
        modifier = modifier
            // At a large font scale a translation can be wider than the tile; it stays whole and centred.
            .wrapContentWidth(unbounded = true)
            .background(ElementTheme.colors.bgCanvasDefault, CircleShape)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        style = ElementTheme.typography.fontBodyXsMedium,
        color = ElementTheme.colors.textPrimary,
        maxLines = 1,
    )
}

@Composable
internal fun SelectedBadge(modifier: Modifier = Modifier) {
    Icon(
        imageVector = CompoundIcons.CheckCircleSolid(),
        contentDescription = null,
        tint = ElementTheme.colors.iconAccentPrimary,
        modifier = modifier
            .size(20.dp)
            .background(ElementTheme.colors.bgCanvasDefault, CircleShape),
    )
}

@Composable
internal fun RoundOptionButton(
    label: String,
    currentValue: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { stateDescription = currentValue }
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .border(1.dp, ElementTheme.colors.borderInteractiveSecondary, CircleShape),
        ) {
            content()
        }
        Text(
            text = label,
            style = ElementTheme.typography.fontBodyMdMedium,
            color = if (enabled) ElementTheme.colors.textPrimary else ElementTheme.colors.textDisabled,
            textAlign = TextAlign.Center,
        )
    }
}
