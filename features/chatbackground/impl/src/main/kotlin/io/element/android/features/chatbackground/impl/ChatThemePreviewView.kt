/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.chatbackground.impl

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.theme.Theme
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatPhotoCredit
import io.element.android.libraries.chatbackground.api.photoCredit
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.theme.components.Button
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.SegmentedButton
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextButton
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.matrix.ui.chatbackground.ChatBackgroundCanvas
import io.element.android.libraries.matrix.ui.chatbackground.LiveWallpaperCues
import io.element.android.libraries.matrix.ui.chatbackground.rememberUnavailableArtworks
import io.element.android.libraries.matrix.ui.chatbackground.resolved
import io.element.android.libraries.ui.strings.CommonStrings

@Composable
internal fun ChatThemePreviewView(
    preview: ChatThemePreview,
    title: String,
    saveLabel: String,
    canChange: Boolean,
    eventSink: (ChatThemeEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDarkPreview = preview.isDarkPreview ?: !ElementTheme.isLightTheme
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                titleStr = title,
                navigationIcon = { BackButton(onClick = { eventSink(ChatThemeEvent.Cancel) }) },
            )
        },
    ) { padding ->
        // The controls overlap the frame like the composer, so an artwork is cropped exactly as in the chat.
        val framePadding = PaddingValues(top = padding.calculateTopPadding())
        Box(
            modifier = Modifier
                .padding(framePadding)
                .consumeWindowInsets(framePadding)
                .fillMaxSize(),
        ) {
            ElementTheme(theme = if (isDarkPreview) Theme.Dark else Theme.Light, applySystemBarsUpdate = false) {
                Box(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .fillMaxSize()
                        .background(ElementTheme.colors.bgCanvasDefault),
                ) {
                    ChatBackgroundCanvas(
                        background = preview.shown.background,
                        modifier = Modifier.fillMaxSize(),
                        live = LiveWallpaperCues(),
                        loadsBothAppearances = true,
                    )
                    ChatBackgroundSampleMessages(
                        isOnBackground = preview.shown.background != ChatBackground.None,
                        theme = preview.shown,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
            PreviewControls(
                credit = preview.shown.background.resolved(rememberUnavailableArtworks()).photoCredit(isLight = !isDarkPreview),
                isDarkPreview = isDarkPreview,
                saveLabel = saveLabel,
                canChange = canChange,
                eventSink = eventSink,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun PreviewControls(
    credit: ChatPhotoCredit?,
    isDarkPreview: Boolean,
    saveLabel: String,
    canChange: Boolean,
    eventSink: (ChatThemeEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ElementTheme.colors.bgCanvasDefault)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Scrolls under the largest text on a small screen, so Set and Cancel keep their full size.
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .leavingFrameVisible()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (credit != null) {
                PhotoCreditLine(
                    credit = credit,
                    eventSink = eventSink,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
            LightDarkPreviewToggle(isDarkPreview = isDarkPreview, eventSink = eventSink)
        }
        Button(
            text = saveLabel,
            onClick = { eventSink(ChatThemeEvent.Save) },
            enabled = canChange,
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(
            text = stringResource(CommonStrings.action_cancel),
            onClick = { eventSink(ChatThemeEvent.Cancel) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private val MIN_VISIBLE_FRAME = 160.dp
private val MIN_SCROLLING_HEIGHT = 56.dp

/**
 * For the weighted, scrolling part of the preview controls: it gives up height before the frame above the controls does,
 * so at least [MIN_VISIBLE_FRAME] of the frame stays in view, unless that would leave it less than [MIN_SCROLLING_HEIGHT].
 */
internal fun Modifier.leavingFrameVisible(): Modifier = layout { measurable, constraints ->
    val maxHeight = if (constraints.hasBoundedHeight) {
        maxOf(constraints.maxHeight - MIN_VISIBLE_FRAME.roundToPx(), minOf(MIN_SCROLLING_HEIGHT.roundToPx(), constraints.maxHeight))
    } else {
        constraints.maxHeight
    }
    val placeable = measurable.measure(constraints.copy(minHeight = minOf(constraints.minHeight, maxHeight), maxHeight = maxHeight))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LightDarkPreviewToggle(
    isDarkPreview: Boolean,
    eventSink: (ChatThemeEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val note = stringResource(R.string.gua_chat_background_preview_appearance_note)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Screen readers read the note once, as the description of the buttons' group.
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) { contentDescription = note },
        ) {
            SegmentedButton(
                index = 0,
                count = 2,
                selected = !isDarkPreview,
                onClick = { eventSink(ChatThemeEvent.SetDarkPreview(false)) },
                text = stringResource(R.string.gua_chat_background_preview_light),
            )
            SegmentedButton(
                index = 1,
                count = 2,
                selected = isDarkPreview,
                onClick = { eventSink(ChatThemeEvent.SetDarkPreview(true)) },
                text = stringResource(R.string.gua_chat_background_preview_dark),
            )
        }
        Text(
            text = note,
            modifier = Modifier.semantics { hideFromAccessibility() },
            style = ElementTheme.typography.fontBodySmRegular,
            color = ElementTheme.colors.guaThemeSecondaryText,
        )
    }
}
