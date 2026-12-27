/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.ImageLoader
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.expressions.api.gif.GifImageLoader
import io.element.android.features.expressions.api.gif.GifItem
import io.element.android.features.expressions.api.gif.GifRenditions
import io.element.android.features.expressions.api.sticker.StickerContent
import io.element.android.features.expressions.api.sticker.StickerImage
import io.element.android.features.expressions.impl.R
import io.element.android.features.expressions.impl.editor.StickerEditorView
import io.element.android.features.expressions.impl.gif.ChatGif
import io.element.android.libraries.designsystem.components.dialogs.ConfirmationDialog
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Button
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.IconToggleButton
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.ModalBottomSheet
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextField
import io.element.android.libraries.matrixmedia.api.LocalPlayGifsAutomatically
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.collections.immutable.ImmutableList
import io.element.android.features.expressions.api.R as ApiR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpressionOverlaysView(
    state: DefaultExpressionPanelState,
    gifImageLoader: GifImageLoader,
) {
    val dismiss = { state.panelSink(PanelEvent.DismissOverlay) }
    when (val overlay = state.overlay) {
        is ExpressionOverlay.StickerActions -> ModalBottomSheet(onDismissRequest = dismiss, scrollable = false) {
            StickerActionsContent(
                image = overlay.tile.image,
                actions = stickerActions(overlay.tile, overlay.section, overlay.tile.image.url in state.favouriteStickerUrls, state.panelSink),
            )
        }
        is ExpressionOverlay.ConfirmDelete -> ConfirmationDialog(
            title = stringResource(R.string.gua_stickers_delete_title),
            content = stringResource(R.string.gua_stickers_delete_message),
            submitText = stringResource(CommonStrings.action_delete),
            destructiveSubmit = true,
            onSubmitClick = { state.panelSink(PanelEvent.ConfirmDeleteSticker) },
            onDismiss = dismiss,
        )
        is ExpressionOverlay.GifPreview -> ModalBottomSheet(
            onDismissRequest = dismiss,
            scrollable = true,
            // Half open, the sheet ends above its send button.
            sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        ) {
            GifPreviewContent(
                item = overlay.item,
                isFavourite = overlay.item.favourite in state.favouriteGifs,
                isSending = overlay.isSending,
                imageLoader = gifImageLoader.forProvider(overlay.item.provider),
                onToggleFavourite = { state.panelSink(PanelEvent.ToggleGifFavourite(overlay.item)) },
                onSend = { caption -> state.panelSink(PanelEvent.SendGif(overlay.item, caption)) },
            )
        }
        is ExpressionOverlay.ChatGifPreview -> ModalBottomSheet(
            onDismissRequest = dismiss,
            scrollable = true,
            sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        ) {
            ChatGifPreviewContent(
                gif = overlay.gif,
                isSending = overlay.isSending,
                onSend = { caption -> state.panelSink(PanelEvent.SendChatGif(overlay.gif, caption)) },
            )
        }
        is ExpressionOverlay.ChatGifActions -> ModalBottomSheet(onDismissRequest = dismiss, scrollable = false) {
            ChatGifActionsContent(
                gif = overlay.gif,
                onHide = { state.panelSink(PanelEvent.HideGifsFromChat(overlay.gif.entry.roomId)) },
            )
        }
        ExpressionOverlay.ConfirmClearChatGifs -> ConfirmationDialog(
            title = stringResource(R.string.gua_gifs_chats_clear_title),
            content = stringResource(R.string.gua_gifs_chats_clear_message),
            submitText = stringResource(CommonStrings.action_clear),
            destructiveSubmit = true,
            onSubmitClick = { state.panelSink(PanelEvent.ConfirmClearChatGifs) },
            onDismiss = dismiss,
        )
        is ExpressionOverlay.TimelineSticker -> ModalBottomSheet(onDismissRequest = dismiss, scrollable = false) {
            TimelineStickerSheetContent(
                image = overlay.image,
                packName = overlay.packName,
                isSaved = overlay.image.url in state.savedStickerUrls,
                isFavourite = overlay.image.url in state.favouriteStickerUrls,
                eventSink = state.panelSink,
            )
        }
        is ExpressionOverlay.Editor -> Dialog(
            onDismissRequest = dismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            StickerEditorView(editor = overlay.editor, eventSink = state.panelSink)
        }
        null -> Unit
    }
}

@Composable
private fun LargeSticker(image: StickerImage) {
    // Opening a sticker is a request to see it move, whatever the GIF autoplay switch says.
    CompositionLocalProvider(LocalPlayGifsAutomatically provides true) {
        StickerImageView(
            image = image,
            contentDescription = stringResource(ApiR.string.gua_a11y_sticker, image.body ?: StickerContent.DEFAULT_BODY),
            modifier = Modifier
                .padding(16.dp)
                .size(192.dp),
        )
    }
}

@Composable
internal fun StickerActionsContent(
    image: StickerImage,
    actions: ImmutableList<Pair<String, () -> Unit>>,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        LargeSticker(image)
        actions.forEach { (label, action) ->
            ListItem(onClick = action, modifier = Modifier.fillMaxWidth()) { Text(label) }
        }
    }
}

@Composable
internal fun TimelineStickerSheetContent(
    image: StickerImage,
    packName: String?,
    isSaved: Boolean,
    isFavourite: Boolean,
    eventSink: (PanelEvent) -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        LargeSticker(image)
        if (packName != null) {
            Text(
                text = stringResource(R.string.gua_stickers_from_pack, packName),
                style = ElementTheme.typography.fontBodyMdRegular,
                color = ElementTheme.colors.textSecondary,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        if (!isSaved) {
            ListItem(
                leadingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.Plus())),
                onClick = { eventSink(PanelEvent.SaveSticker(image)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(ApiR.string.gua_stickers_save)) }
        }
        ListItem(
            leadingContent = ListItemContent.Icon(
                IconSource.Vector(if (isFavourite) CompoundIcons.FavouriteSolid() else CompoundIcons.Favourite())
            ),
            onClick = { eventSink(PanelEvent.ToggleStickerFavourite(image)) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(if (isFavourite) R.string.gua_stickers_remove_favourite else R.string.gua_stickers_add_favourite)) }
    }
}

@Composable
internal fun GifPreviewContent(
    item: GifItem,
    isFavourite: Boolean,
    isSending: Boolean,
    imageLoader: ImageLoader,
    onToggleFavourite: () -> Unit,
    onSend: (String) -> Unit,
) {
    val shown = GifRenditions.forSending(item)?.file ?: item.preview
    GifPreviewLayout(
        isSending = isSending,
        onSend = onSend,
        picture = {
            if (shown != null) {
                GifImageView(
                    file = shown,
                    imageLoader = imageLoader,
                    contentDescription = stringResource(ApiR.string.gua_a11y_gif, item.title.ifBlank { GifRenditions.DEFAULT_BODY }),
                    modifier = Modifier.previewPicture(shown.width.toFloat() / shown.height.coerceAtLeast(1)),
                    play = true,
                )
            }
        },
        source = item.credit,
        action = {
            IconToggleButton(checked = isFavourite, onCheckedChange = { onToggleFavourite() }) {
                Icon(
                    imageVector = if (isFavourite) CompoundIcons.FavouriteSolid() else CompoundIcons.Favourite(),
                    contentDescription = stringResource(if (isFavourite) R.string.gua_stickers_remove_favourite else R.string.gua_stickers_add_favourite),
                )
            }
        },
    )
}

@Composable
internal fun ChatGifPreviewContent(
    gif: ChatGif,
    isSending: Boolean,
    onSend: (String) -> Unit,
) {
    GifPreviewLayout(
        isSending = isSending,
        onSend = onSend,
        picture = { PlayingChatGif(gif, Modifier.previewPicture(gif.aspectRatio)) },
        source = gif.label(),
    )
}

@Composable
internal fun ChatGifActionsContent(gif: ChatGif, onHide: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        PlayingChatGif(gif, Modifier.padding(16.dp).size(192.dp).clip(RoundedCornerShape(12.dp)))
        Text(
            text = gif.label(),
            style = ElementTheme.typography.fontBodyMdRegular,
            color = ElementTheme.colors.textSecondary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )
        ListItem(
            leadingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.VisibilityOff())),
            onClick = onHide,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.gua_gifs_chats_hide)) }
    }
}

@Composable
private fun PlayingChatGif(gif: ChatGif, modifier: Modifier = Modifier) {
    // Opening a GIF is a request to see it move, whatever the GIF autoplay switch says.
    CompositionLocalProvider(LocalPlayGifsAutomatically provides true) {
        ChatGifImageView(gif, contentDescription = GifRenditions.DEFAULT_BODY, modifier = modifier)
    }
}

// Without fillMaxWidth, which makes a square or tall picture ignore the height limit and run under the caption.
private fun Modifier.previewPicture(aspectRatio: Float) = heightIn(max = 320.dp)
    .aspectRatio(aspectRatio)
    .clip(RoundedCornerShape(12.dp))

@Composable
private fun GifPreviewLayout(
    isSending: Boolean,
    onSend: (String) -> Unit,
    picture: @Composable () -> Unit,
    source: String?,
    action: @Composable () -> Unit = {},
) {
    var caption by rememberSaveable { mutableStateOf("") }
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(modifier = Modifier.align(Alignment.CenterHorizontally)) { picture() }
        if (source != null) {
            Text(
                text = source,
                style = ElementTheme.typography.fontBodySmRegular,
                color = ElementTheme.colors.textSecondary,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = caption,
                onValueChange = { caption = it },
                placeholder = stringResource(R.string.gua_gifs_caption),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            action()
        }
        Button(
            text = stringResource(CommonStrings.action_send),
            onClick = { onSend(caption) },
            showProgress = isSending,
            enabled = !isSending,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@PreviewsDayNight
@Composable
internal fun GifPreviewContentPreview(@PreviewParameter(GifItemPreviewParam::class) item: GifItem) = ElementPreview {
    val context = LocalContext.current
    GifPreviewContent(
        item = item,
        isFavourite = true,
        isSending = false,
        imageLoader = remember { ImageLoader(context) },
        onToggleFavourite = {},
        onSend = {},
    )
}

@PreviewsDayNight
@Composable
internal fun ChatGifPreviewContentPreview() = ElementPreview {
    ChatGifPreviewContent(gif = aChatGif("party"), isSending = false, onSend = {})
}

@PreviewsDayNight
@Composable
internal fun ChatGifActionsContentPreview() = ElementPreview {
    ChatGifActionsContent(gif = aChatGif("party"), onHide = {})
}

@PreviewsDayNight
@Composable
internal fun TimelineStickerSheetContentPreview() = ElementPreview {
    TimelineStickerSheetContent(
        image = aStickerImage("party"),
        packName = "Family",
        isSaved = false,
        isFavourite = true,
        eventSink = {},
    )
}
