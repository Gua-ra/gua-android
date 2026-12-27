/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.expressions.api.gif.GifRenditions
import io.element.android.features.expressions.impl.R
import io.element.android.features.expressions.impl.gif.ChatGif
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.DropdownMenu
import io.element.android.libraries.designsystem.theme.components.DropdownMenuItem
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconButton
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.ui.strings.CommonStrings

@Composable
internal fun ChatGifsView(
    state: ChatGifsState,
    panelSink: (PanelEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        ChatGifsHeader(state, onClear = { panelSink(PanelEvent.RequestClearChatGifs) })
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (val content = state.content) {
                ChatGifsContent.Loading -> CircularProgressIndicator()
                ChatGifsContent.Error -> GifsLoadFailed(onRetry = { state.eventSink(ChatGifsEvent.Retry) })
                is ChatGifsContent.Loaded -> if (content.items.isEmpty()) {
                    CentredMessage(R.string.gua_gifs_chats_empty)
                } else {
                    GifGrid(
                        items = content.items,
                        key = { it.entry.eventId.value },
                        onLoadMore = { state.eventSink(ChatGifsEvent.LoadMore) },
                    ) { gif ->
                        ChatGifTile(gif, panelSink)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatGifsHeader(state: ChatGifsState, onClear: () -> Unit) {
    var isMenuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.gua_gifs_chats),
            modifier = Modifier.weight(1f).semantics { heading() },
            style = ElementTheme.typography.fontBodyMdMedium,
            color = ElementTheme.colors.textSecondary,
        )
        if (state.hasEntries || state.hiddenChatCount > 0) {
            Box {
                IconButton(onClick = { isMenuOpen = true }) {
                    Icon(CompoundIcons.OverflowHorizontal(), contentDescription = stringResource(R.string.gua_a11y_gifs_chats_menu))
                }
                DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
                    if (state.hiddenChatCount > 0) {
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = pluralStringResource(R.plurals.gua_gifs_chats_hidden_plural, state.hiddenChatCount, state.hiddenChatCount),
                                        style = ElementTheme.typography.fontBodySmRegular,
                                        color = ElementTheme.colors.textSecondary,
                                    )
                                    Text(stringResource(R.string.gua_gifs_chats_show_again))
                                }
                            },
                            onClick = {
                                isMenuOpen = false
                                state.eventSink(ChatGifsEvent.ShowHiddenChats)
                            },
                        )
                    }
                    if (state.hasEntries) {
                        DropdownMenuItem(
                            text = { Text(stringResource(CommonStrings.action_clear)) },
                            onClick = {
                                isMenuOpen = false
                                onClear()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatGifTile(gif: ChatGif, panelSink: (PanelEvent) -> Unit) {
    val label = gif.label()
    val hideLabel = stringResource(R.string.gua_gifs_chats_hide)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(gif.aspectRatio)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                onClick = { panelSink(PanelEvent.OpenChatGif(gif)) },
                onLongClick = { panelSink(PanelEvent.ShowChatGifActions(gif)) },
            )
            .semantics {
                contentDescription = label
                customActions = listOf(
                    CustomAccessibilityAction(hideLabel) {
                        panelSink(PanelEvent.HideGifsFromChat(gif.entry.roomId))
                        true
                    }
                )
            },
    ) {
        ChatGifImageView(gif, contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}

/** Says which chat the GIF is from. */
@Composable
internal fun ChatGif.label(): String = roomName?.let { stringResource(R.string.gua_gifs_chats_from, it) } ?: GifRenditions.DEFAULT_BODY

/** The sender's app wrote the size, so it can be anything. */
internal val ChatGif.aspectRatio: Float
    get() {
        val width = entry.width?.takeIf { it > 0 } ?: return 1f
        val height = entry.height?.takeIf { it > 0 } ?: return 1f
        return (width.toFloat() / height).coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
    }

private const val MIN_ASPECT_RATIO = 0.4f
private const val MAX_ASPECT_RATIO = 2.5f
