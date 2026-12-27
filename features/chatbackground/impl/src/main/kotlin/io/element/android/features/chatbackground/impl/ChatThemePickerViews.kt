/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.chatbackground.impl

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBubbleColor
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.chatbackground.api.nameRes
import io.element.android.libraries.chatbackground.api.photoCredit
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.theme.components.Button
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.matrix.ui.chatbackground.ChatBackgroundCanvas
import io.element.android.libraries.matrix.ui.chatbackground.liveThumbnailViewport
import io.element.android.libraries.matrix.ui.chatbackground.outgoingBubbleColor
import io.element.android.libraries.matrix.ui.chatbackground.rememberLiveThumbnails
import io.element.android.libraries.matrix.ui.chatbackground.rememberUnavailableArtworks
import io.element.android.libraries.matrix.ui.chatbackground.resolved

private val BUBBLE_SWATCHES = listOf(null) + ChatBubbleColor.entries

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatBubblePickerView(
    state: ChatThemeState,
    picker: ChatThemePage.BubblePicker,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
) {
    val chosen = picker.appliedTo(state.baseTheme)
    val shownBubble = chosen.outgoingBubble(ElementTheme.isLightTheme)
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                titleStr = stringResource(R.string.gua_chat_theme_chat_bubble),
                navigationIcon = { BackButton(onClick = { state.eventSink(ChatThemeEvent.Cancel) }) },
            )
        },
        bottomBar = {
            Button(
                text = stringResource(R.string.gua_chat_theme_action_set),
                onClick = { state.eventSink(ChatThemeEvent.Save) },
                enabled = state.canSave(chosen, isPickerChoice = true),
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .verticalScroll(scrollState),
        ) {
            val shownTheme = state.shownTheme(saving = chosen)
            ChatThemePreviewCard(theme = shownTheme, modifier = Modifier.padding(16.dp))
            shownTheme.background.resolved(rememberUnavailableArtworks()).photoCredit(ElementTheme.isLightTheme)?.let { credit ->
                PhotoCreditLine(
                    credit = credit,
                    eventSink = state.eventSink,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BUBBLE_SWATCHES.forEach { bubble ->
                    val isSelected = bubble == shownBubble
                    BubbleSwatch(
                        bubble = bubble,
                        isSelected = isSelected,
                        enabled = state.canChange,
                        // Choosing the checked swatch again would drop the pair's other, unseen half.
                        onClick = { if (!isSelected) state.eventSink(ChatThemeEvent.SelectBubble(bubble)) },
                    )
                }
            }
            Text(
                text = stringResource(shownBubble?.nameRes ?: R.string.gua_chat_theme_bubble_standard),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                style = ElementTheme.typography.fontBodyMdMedium,
                color = ElementTheme.colors.textSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun BubbleSwatch(
    bubble: ChatBubbleColor?,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val name = stringResource(bubble?.nameRes ?: R.string.gua_chat_theme_bubble_standard)
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) ElementTheme.colors.borderInteractivePrimary else ElementTheme.colors.borderInteractiveSecondary,
                shape = CircleShape,
            )
            .selectable(selected = isSelected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name }
            .padding(if (isSelected) 4.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bubble.outgoingBubbleColor(), CircleShape),
        )
        if (isSelected) {
            SelectedBadge()
        }
    }
}

@Composable
internal fun ChatWallpaperPickerView(
    state: ChatThemeState,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val rowStates = ChatThemeSection.wallpaperSections.associateWith { rememberLazyListState() }
    val thumbnails = rememberLiveThumbnails(
        isCovered = state.isCovered,
        isScrolling = { scrollState.isScrollInProgress || rowStates.values.any { it.isScrollInProgress } },
    )
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                titleStr = stringResource(R.string.gua_chat_theme_wallpaper),
                navigationIcon = { BackButton(onClick = { state.eventSink(ChatThemeEvent.Cancel) }) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .liveThumbnailViewport(thumbnails)
                .verticalScroll(scrollState)
                .padding(bottom = 16.dp),
        ) {
            ChoosePhotoRow(
                caption = choosePhotoCaption(state),
                enabled = state.canChange,
                onClick = { state.eventSink(ChatThemeEvent.ChoosePhoto) },
            )
            val isNoWallpaper = state.baseTheme.background == ChatBackground.None
            ListItem(
                modifier = Modifier.semantics { selected = isNoWallpaper },
                content = { Text(stringResource(R.string.gua_chat_theme_no_wallpaper)) },
                leadingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.Block())),
                trailingContent = if (isNoWallpaper) ListItemContent.Icon(IconSource.Vector(CompoundIcons.Check())) else null,
                enabled = state.canChange,
                onClick = { state.eventSink(ChatThemeEvent.SelectWallpaper(ChatBackground.None)) },
            )
            val unavailable = rememberUnavailableArtworks()
            ChatThemeSection.wallpaperSections.forEach { section ->
                ChatThemeSectionTitle(section.titleRes, action = photoCreditsAction(section, state.eventSink))
                ChatThemeTileRow(state = rowStates.getValue(section)) {
                    items(section.themes.map { it.background }.filter { (it as? ChatBackground.Art)?.artwork !in unavailable }) { background ->
                        ChatThemeTile(
                            theme = ChatTheme(background),
                            label = stringResource(background.nameRes),
                            isSelected = background == state.baseTheme.background,
                            enabled = state.canChange,
                            showsBubbles = false,
                            thumbnails = thumbnails,
                            onClick = { state.eventSink(ChatThemeEvent.SelectWallpaper(background)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun photoCaption(mode: ChatThemeMode): String = when (mode) {
    ChatThemeMode.Chat -> stringResource(R.string.gua_chat_theme_photo_caption_chat)
    ChatThemeMode.Default -> stringResource(R.string.gua_chat_theme_photo_caption_default)
}

/** Null while the default is an uploaded photo, which the default's caption would contradict. */
@Composable
internal fun choosePhotoCaption(state: ChatThemeState): String? = if (state.showsUploadedDefaultPhoto) null else photoCaption(state.mode)

@Composable
internal fun ChoosePhotoRow(
    caption: String?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        content = { Text(stringResource(R.string.gua_chat_theme_choose_photo)) },
        // Unspecified keeps the list item's disabled colour.
        supportingContent = caption?.let { { Text(it, color = if (enabled) ElementTheme.colors.guaThemeSecondaryText else Color.Unspecified) } },
        leadingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.Image())),
        trailingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.ChevronRight())),
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
private fun ChatThemePreviewCard(
    theme: ChatTheme,
    modifier: Modifier = Modifier,
) {
    val shownName = stringResource(theme.resolved(rememberUnavailableArtworks()).nameRes(ElementTheme.isLightTheme))
    val description = "${stringResource(R.string.gua_chat_background_preview_a11y)}, $shownName"
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 220.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, ElementTheme.colors.borderInteractiveSecondary, RoundedCornerShape(16.dp))
            .clearAndSetSemantics { contentDescription = description },
    ) {
        ChatBackgroundCanvas(background = theme.background, modifier = Modifier.matchParentSize())
        ChatBackgroundSampleMessages(isOnBackground = theme.background != ChatBackground.None, theme = theme)
    }
}
