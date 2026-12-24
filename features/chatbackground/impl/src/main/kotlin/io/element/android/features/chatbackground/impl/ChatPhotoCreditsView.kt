/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.chatbackground.impl

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.theme.Theme
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatPhotoCredit
import io.element.android.libraries.chatbackground.api.ChatPhotoLicence
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.theme.components.ButtonSize
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextButton
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.matrix.ui.chatbackground.ChatBackgroundCanvas
import io.element.android.libraries.matrix.ui.chatbackground.rememberUnavailableArtworks

private val THUMBNAIL_SHAPE = RoundedCornerShape(8.dp)

@Composable
internal fun ChatPhotoLicence.displayName(): String = nameRes?.let { stringResource(it) } ?: manifestName

@Composable
internal fun photoCreditText(credit: ChatPhotoCredit, withLicence: Boolean): String {
    val text = credit.text
    return when {
        text == null && withLicence -> stringResource(R.string.gua_chat_theme_photo_credit_licence, credit.author, credit.licence.displayName())
        text == null -> stringResource(R.string.gua_chat_theme_photo_credit, credit.author)
        withLicence -> "$text · ${credit.licence.displayName()}"
        else -> text
    }
}

@Composable
internal fun PhotoCreditLine(
    credit: ChatPhotoCredit,
    eventSink: (ChatThemeEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button) {
                eventSink(if (credit.notice != null) ChatThemeEvent.OpenLicenceNotice(credit) else ChatThemeEvent.OpenPhotoCredits)
            }
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = photoCreditText(credit, withLicence = true),
            style = ElementTheme.typography.fontBodySmMedium,
            color = ElementTheme.colors.textSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

/** Never disabled, so members who cannot change the theme still reach the credits. */
@Composable
internal fun PhotoCreditsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(
        text = stringResource(R.string.gua_chat_theme_photo_credits),
        onClick = onClick,
        size = ButtonSize.Small,
        modifier = modifier,
    )
}

@Composable
internal fun ChatPhotoCreditsView(
    onBackClick: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenNotice: (ChatPhotoCredit) -> Unit,
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    val unavailable = rememberUnavailableArtworks()
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                titleStr = stringResource(R.string.gua_chat_theme_photo_credits),
                navigationIcon = { BackButton(onClick = onBackClick) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding),
            state = listState,
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.gua_chat_theme_photo_changes),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = ElementTheme.typography.fontBodyMdRegular,
                    color = ElementTheme.colors.textSecondary,
                )
            }
            items(ChatArtwork.photos.filterNot { it in unavailable }) { photo ->
                PhotoCredits(photo = photo, onOpenUrl = onOpenUrl, onOpenNotice = onOpenNotice)
            }
        }
    }
}

@Composable
private fun PhotoCredits(
    photo: ChatArtwork,
    onOpenUrl: (String) -> Unit,
    onOpenNotice: (ChatPhotoCredit) -> Unit,
) {
    if (photo.isPhotoPair) {
        Column {
            PhotoFileCredit(
                photo = photo,
                isLight = true,
                showsName = true,
                mark = stringResource(R.string.gua_chat_background_preview_light),
                onOpenUrl = onOpenUrl,
                onOpenNotice = onOpenNotice,
            )
            PhotoFileCredit(
                photo = photo,
                isLight = false,
                showsName = false,
                mark = stringResource(R.string.gua_chat_background_preview_dark),
                onOpenUrl = onOpenUrl,
                onOpenNotice = onOpenNotice,
            )
        }
    } else {
        PhotoFileCredit(
            photo = photo,
            isLight = ElementTheme.isLightTheme,
            showsName = true,
            mark = null,
            onOpenUrl = onOpenUrl,
            onOpenNotice = onOpenNotice,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhotoFileCredit(
    photo: ChatArtwork,
    isLight: Boolean,
    showsName: Boolean,
    mark: String?,
    onOpenUrl: (String) -> Unit,
    onOpenNotice: (ChatPhotoCredit) -> Unit,
) {
    val credit = requireNotNull(photo.credit(isLight))
    val name = stringResource(photo.nameRes)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { isTraversalGroup = true }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .width(40.dp)
                .aspectRatio(9f / 16f)
                .clip(THUMBNAIL_SHAPE)
                .border(1.dp, ElementTheme.colors.borderInteractiveSecondary, THUMBNAIL_SHAPE),
        ) {
            ElementTheme(theme = if (isLight) Theme.Light else Theme.Dark, applySystemBarsUpdate = false) {
                ChatBackgroundCanvas(background = ChatBackground.Art(photo), modifier = Modifier.fillMaxSize())
            }
        }
        Column {
            Column(modifier = Modifier.semantics(mergeDescendants = true) {}) {
                if (showsName) {
                    Text(
                        text = name,
                        style = ElementTheme.typography.fontBodyLgMedium,
                        color = ElementTheme.colors.textPrimary,
                    )
                }
                if (mark != null) {
                    Text(
                        text = mark,
                        style = ElementTheme.typography.fontBodyMdMedium,
                        color = ElementTheme.colors.textPrimary,
                    )
                }
                Text(
                    text = photoCreditText(credit, withLicence = false),
                    style = ElementTheme.typography.fontBodyMdRegular,
                    color = ElementTheme.colors.textSecondary,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val file = listOfNotNull(name, mark).joinToString(", ")
                val licence = credit.licence.displayName()
                val deedUrl = credit.licence.deedUrl
                when {
                    credit.notice != null -> CreditLink(text = licence, file = file, isExternal = false, onClick = { onOpenNotice(credit) })
                    deedUrl != null -> CreditLink(text = licence, file = file, isExternal = true, onClick = { onOpenUrl(deedUrl) })
                }
                credit.sourceUrl?.let { url ->
                    CreditLink(text = stringResource(R.string.gua_chat_theme_photo_source), file = file, isExternal = true, onClick = { onOpenUrl(url) })
                }
            }
        }
    }
}

@Composable
private fun CreditLink(
    text: String,
    file: String,
    isExternal: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        modifier = Modifier
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "$file, $text" }
            .padding(vertical = 4.dp),
        style = ElementTheme.typography.fontBodyMdRegular,
        color = if (isExternal) ElementTheme.colors.textLinkExternal else ElementTheme.colors.textActionAccent,
        textDecoration = TextDecoration.Underline,
    )
}
