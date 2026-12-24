/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.expressions.api.gif.GifAttribution
import io.element.android.features.expressions.api.gif.GifImageLoader
import io.element.android.features.expressions.api.gif.GifItem
import io.element.android.features.expressions.api.gif.GifRenditions
import io.element.android.features.expressions.impl.R
import io.element.android.libraries.androidutils.system.openUrlInExternalApp
import io.element.android.libraries.designsystem.theme.components.Button
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconButton
import io.element.android.libraries.designsystem.theme.components.SegmentedButton
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import io.element.android.features.expressions.api.R as ApiR

@Composable
internal fun GifsTabView(
    state: DefaultExpressionPanelState,
    imageLoader: GifImageLoader,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        if (state.showsChatGifs) {
            ChatGifsView(state.chatGifs, state.panelSink, Modifier.weight(1f).fillMaxWidth())
        } else {
            ProviderGifs(state, imageLoader, Modifier.weight(1f).fillMaxWidth())
            state.gifProvider?.attribution?.let { ProviderAttribution(it) }
        }
        GifsBottomBar(state, imageLoader)
    }
}

@Composable
private fun ProviderGifs(state: DefaultExpressionPanelState, imageLoader: GifImageLoader, modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when (val content = state.gifContent) {
            GifContent.Loading -> CircularProgressIndicator()
            GifContent.Error -> GifsLoadFailed(onRetry = { state.panelSink(PanelEvent.RetryGifs) })
            is GifContent.Loaded -> if (content.items.isEmpty()) {
                CentredMessage(R.string.gua_gifs_none_found)
            } else {
                GifGrid(content.items, key = { it.id }, onLoadMore = { state.panelSink(PanelEvent.LoadMoreGifs) }) { item ->
                    GifTile(item = item, isFavourite = item.favourite in state.favouriteGifs, imageLoader = imageLoader, eventSink = state.panelSink)
                }
            }
        }
    }
}

@Composable
internal fun GifsLoadFailed(onRetry: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CentredMessage(R.string.gua_gifs_load_failed)
        Button(text = stringResource(CommonStrings.action_try_again), onClick = onRetry)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GifSourceSwitch(state: DefaultExpressionPanelState, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        state.gifProviders.forEachIndexed { index, provider ->
            val label = stringResource(R.string.gua_a11y_gif_source, provider.name)
            SegmentedButton(
                index = index,
                count = state.gifProviders.size,
                selected = provider == state.gifProvider,
                onClick = { state.panelSink(PanelEvent.SelectGifSource(provider)) },
                text = provider.name,
                modifier = Modifier.semantics { contentDescription = label },
            )
        }
    }
}

@Composable
private fun ProviderAttribution(attribution: GifAttribution) {
    val context = LocalContext.current
    val url = attribution.url
    Text(
        text = attribution.text,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (url != null) Modifier.clickable(role = Role.Button) { context.openUrlInExternalApp(url) } else Modifier)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        style = ElementTheme.typography.fontBodySmRegular,
        color = ElementTheme.colors.textSecondary,
        textAlign = TextAlign.Center,
    )
}

@Composable
internal fun CentredMessage(@StringRes message: Int) {
    Text(
        text = stringResource(message),
        modifier = Modifier.padding(16.dp),
        style = ElementTheme.typography.fontBodyMdRegular,
        color = ElementTheme.colors.textSecondary,
        textAlign = TextAlign.Center,
    )
}

@Composable
internal fun <T> GifGrid(
    items: ImmutableList<T>,
    key: (T) -> String,
    onLoadMore: () -> Unit,
    tile: @Composable (T) -> Unit,
) {
    val gridState = rememberLazyStaggeredGridState()
    val currentItems by rememberUpdatedState(items)
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .filter { it >= currentItems.size - LOAD_MORE_THRESHOLD }
            .collect { currentOnLoadMore() }
    }
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(8.dp),
        verticalItemSpacing = 4.dp,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(items, key = { index, item -> "$index:${key(item)}" }) { _, item -> tile(item) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GifTile(
    item: GifItem,
    isFavourite: Boolean,
    imageLoader: GifImageLoader,
    eventSink: (PanelEvent) -> Unit,
) {
    val preview = item.preview ?: return
    val label = stringResource(ApiR.string.gua_a11y_gif, item.title.ifBlank { GifRenditions.DEFAULT_BODY })
    val favouriteLabel = stringResource(if (isFavourite) R.string.gua_stickers_remove_favourite else R.string.gua_stickers_add_favourite)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(preview.width.toFloat() / preview.height.coerceAtLeast(1))
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                onClick = { eventSink(PanelEvent.OpenGif(item)) },
                onLongClick = { eventSink(PanelEvent.ToggleGifFavourite(item)) },
            )
            .semantics {
                contentDescription = label
                customActions = listOf(
                    CustomAccessibilityAction(favouriteLabel) {
                        eventSink(PanelEvent.ToggleGifFavourite(item))
                        true
                    }
                )
            },
    ) {
        GifImageView(preview, imageLoader.forProvider(item.provider), contentDescription = null, modifier = Modifier.fillMaxSize())
        if (isFavourite) {
            Icon(
                imageVector = CompoundIcons.FavouriteSolid(),
                contentDescription = null,
                tint = ElementTheme.colors.iconOnSolidPrimary,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(16.dp),
            )
        }
    }
}

@Composable
private fun GifsBottomBar(state: DefaultExpressionPanelState, imageLoader: GifImageLoader) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrowseButton(GifBrowse.FromChats, stringResource(R.string.gua_gifs_chats), state) { BrowseIcon(CompoundIcons.Chat(), it) }
        BrowseButton(GifBrowse.Recent, stringResource(R.string.gua_stickers_section_recent), state) { BrowseIcon(CompoundIcons.Time(), it) }
        BrowseButton(GifBrowse.Favourites, stringResource(R.string.gua_stickers_section_favourites), state) { BrowseIcon(CompoundIcons.Favourite(), it) }
        BrowseButton(GifBrowse.Trending, stringResource(R.string.gua_gifs_trending), state) { BrowseIcon(CompoundIcons.Chart(), it) }
        state.gifProvider?.let { provider ->
            state.gifCategories.forEach { category ->
                BrowseButton(GifBrowse.Category(category.id), category.title, state) { isSelected ->
                    GifImageView(
                        file = category.cover,
                        imageLoader = imageLoader.forProvider(provider),
                        contentDescription = null,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .then(if (isSelected) Modifier.border(2.dp, ElementTheme.colors.iconAccentPrimary, CircleShape) else Modifier),
                        play = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowseButton(
    browse: GifBrowse,
    title: String,
    state: DefaultExpressionPanelState,
    content: @Composable (isSelected: Boolean) -> Unit,
) {
    val isSelected = state.gifQuery.isBlank() && state.gifBrowse == browse
    IconButton(
        onClick = { state.panelSink(PanelEvent.BrowseGifs(browse)) },
        modifier = Modifier.semantics {
            contentDescription = title
            selected = isSelected
        },
    ) {
        content(isSelected)
    }
}

@Composable
private fun BrowseIcon(imageVector: ImageVector, isSelected: Boolean) {
    Icon(
        imageVector = imageVector,
        contentDescription = null,
        tint = if (isSelected) ElementTheme.colors.iconAccentPrimary else ElementTheme.colors.iconSecondary,
    )
}

private const val LOAD_MORE_THRESHOLD = 6
