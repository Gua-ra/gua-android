/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.chatbackground.impl

import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundPhotoUpload
import io.element.android.libraries.chatbackground.api.ChatBubbleColor
import io.element.android.libraries.chatbackground.api.ChatTheme

data class ChatThemeState(
    val mode: ChatThemeMode,
    val current: ChatTheme,
    val defaultTheme: ChatTheme,
    /** Null until the permissions have loaded. */
    val hasPermission: Boolean?,
    val isPhotoHidden: Boolean,
    val page: ChatThemePage,
    val preview: ChatThemePreview?,
    val photoDraft: ChatBackgroundPhotoDraft?,
    val showsPhotoCredits: Boolean,
    val operation: ChatThemeOperation,
    val action: AsyncAction<Unit>,
    val eventSink: (ChatThemeEvent) -> Unit,
) {
    val canChange: Boolean
        get() = hasPermission == true

    val baseTheme: ChatTheme
        get() = baseChatTheme(mode, current, defaultTheme)

    val shownBase: ChatTheme
        get() = hidingPhoto(baseTheme)

    val defaultTile: ChatTheme
        get() = when (mode) {
            ChatThemeMode.Chat -> defaultTheme
            ChatThemeMode.Default -> ChatTheme.STOCK
        }

    fun canSave(theme: ChatTheme, isPickerChoice: Boolean = false) = canChange && isChange(theme, current, baseTheme, isPickerChoice)

    fun shownTheme(saving: ChatTheme): ChatTheme = if (saving == ChatTheme.STOCK) defaultTile else hidingPhoto(saving)

    private fun hidingPhoto(theme: ChatTheme) =
        if (isPhotoHidden && theme.background is ChatBackground.Photo) theme.copy(background = ChatBackground.None) else theme
}

internal fun isChange(theme: ChatTheme, current: ChatTheme, base: ChatTheme, isPickerChoice: Boolean) =
    theme != current && !(isPickerChoice && theme == base)

/** Excludes the photo of the personal default, which is private and must not be copied to a room. */
internal fun baseChatTheme(mode: ChatThemeMode, current: ChatTheme, defaultTheme: ChatTheme): ChatTheme =
    if (mode == ChatThemeMode.Chat && current == ChatTheme.STOCK) {
        if (defaultTheme.background is ChatBackground.Photo) defaultTheme.copy(background = ChatBackground.None) else defaultTheme
    } else {
        current
    }

sealed interface ChatThemePage {
    data object Gallery : ChatThemePage

    data class BubblePicker(
        val selection: ChatBubbleColor?,
        val selectionDark: ChatBubbleColor? = null,
    ) : ChatThemePage {
        fun appliedTo(theme: ChatTheme) = theme.copy(bubble = selection, bubbleDark = selectionDark)
    }

    data object WallpaperPicker : ChatThemePage
}

data class ChatThemePreview(
    val shown: ChatTheme,
    /** Theme to store. [ChatTheme.STOCK] removes the room theme, or the personal default in [ChatThemeMode.Default]. */
    val saved: ChatTheme,
    /** Null follows the app's appearance. */
    val isDarkPreview: Boolean? = null,
)

data class ChatBackgroundPhotoDraft(
    val upload: ChatBackgroundPhotoUpload,
    val dim: Int = ChatBackground.Photo.DEFAULT_DIM,
    val alignX: Int = ChatBackground.Photo.DEFAULT_ALIGN,
    val alignY: Int = ChatBackground.Photo.DEFAULT_ALIGN,
    /** Null follows the app's appearance. [dim] applies only in dark mode. */
    val isDarkPreview: Boolean? = null,
)

enum class ChatThemeOperation {
    PreparePhoto,
    Save,
}

class PhotoTooLargeException : Exception("The photo is over the server's upload limit")
