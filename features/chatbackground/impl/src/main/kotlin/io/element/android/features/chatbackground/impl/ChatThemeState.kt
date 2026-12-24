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
import io.element.android.libraries.chatbackground.api.ChatPhotoCredit
import io.element.android.libraries.chatbackground.api.ChatTheme

data class ChatThemeState(
    val mode: ChatThemeMode,
    val current: ChatTheme,
    val defaultTheme: ChatTheme,
    /** Null until the permissions have loaded. */
    val hasPermission: Boolean?,
    val isPhotoHidden: Boolean,
    val isCurrentUnderstood: Boolean,
    val hasOwnContent: Boolean,
    val isDefaultPhoto: Boolean,
    val page: ChatThemePage,
    val preview: ChatThemePreview?,
    val photoDraft: ChatBackgroundPhotoDraft?,
    val showsPhotoCredits: Boolean,
    /** The credit whose licence notice shows, over the screen it was opened from. */
    val licenceNoticeCredit: ChatPhotoCredit?,
    val operation: ChatThemeOperation,
    val action: AsyncAction<Unit>,
    val eventSink: (ChatThemeEvent) -> Unit,
) {
    val canChange: Boolean
        get() = hasPermission == true

    /** A progress, confirmation or error dialog is over the screen. */
    val isCovered: Boolean
        get() = !action.isUninitialized()

    val baseTheme: ChatTheme
        get() = baseChatTheme(mode, current, defaultTheme, hasOwnContent, isDefaultPhoto)

    val shownBase: ChatTheme
        get() = hidingPhoto(baseTheme)

    /** Only an earlier version uploaded the personal default's photo. */
    val showsUploadedDefaultPhoto: Boolean
        get() = mode == ChatThemeMode.Default && (current.background as? ChatBackground.Photo)?.url?.startsWith("mxc://") == true

    val defaultTile: ChatTheme
        get() = when (mode) {
            ChatThemeMode.Chat -> defaultTheme
            ChatThemeMode.Default -> ChatTheme.STOCK
        }

    fun canSave(theme: ChatTheme, isPickerChoice: Boolean = false) = canChange && isChange(theme, current, baseTheme, isPickerChoice)

    /** Wallpaper, tile and Default choices replace stored content this build does not show as stored. */
    fun canSaveChoice(theme: ChatTheme, isPickerChoice: Boolean) = canChange && isChoiceChange(theme, current, baseTheme, isPickerChoice, isCurrentUnderstood)

    /** Saving no theme makes a chat follow the default, so its preview shows that. */
    fun shownTheme(saving: ChatTheme): ChatTheme = if (saving == ChatTheme.STOCK) defaultTile else hidingPhoto(saving)

    private fun hidingPhoto(theme: ChatTheme) =
        if (isPhotoHidden && theme.background is ChatBackground.Photo) theme.copy(background = ChatBackground.None) else theme
}

/** Pickers start from [base], so choosing it again is not a change. */
internal fun isChange(theme: ChatTheme, current: ChatTheme, base: ChatTheme, isPickerChoice: Boolean) =
    theme != current && !(isPickerChoice && theme == base)

internal fun isChoiceChange(theme: ChatTheme, current: ChatTheme, base: ChatTheme, isPickerChoice: Boolean, isCurrentUnderstood: Boolean) =
    !isCurrentUnderstood || isChange(theme, current, base, isPickerChoice)

/** A chat following the default starts from it without its photo, which stays private. */
internal fun baseChatTheme(mode: ChatThemeMode, current: ChatTheme, defaultTheme: ChatTheme, hasOwnContent: Boolean, isDefaultPhoto: Boolean): ChatTheme =
    if (mode == ChatThemeMode.Chat && !hasOwnContent && current == ChatTheme.STOCK) {
        if (isDefaultPhoto || defaultTheme.background is ChatBackground.Photo) defaultTheme.copy(background = ChatBackground.None) else defaultTheme
    } else {
        current
    }

sealed interface ChatThemePage {
    data object Gallery : ChatThemePage

    /** Choosing a swatch sets one colour for both appearances, dropping [selectionDark]. */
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
    /** [ChatTheme.STOCK] for the first tile, which removes the theme rather than copying the default into it. */
    val saved: ChatTheme,
    /** Null follows the app's appearance. */
    val isDarkPreview: Boolean? = null,
)

data class ChatBackgroundPhotoDraft(
    val upload: ChatBackgroundPhotoUpload,
    val dim: Int = ChatBackground.Photo.DEFAULT_DIM,
    val alignX: Int = ChatBackground.Photo.DEFAULT_ALIGN,
    val alignY: Int = ChatBackground.Photo.DEFAULT_ALIGN,
    /** Null follows the app's appearance. The dim applies only in dark. */
    val isDarkPreview: Boolean? = null,
    /** Set once a chat's photo is uploaded, so a retry does not upload it again. */
    val uploadedUrl: String? = null,
)

enum class ChatThemeOperation {
    PreparePhoto,
    Save,
}

class PhotoTooLargeException : Exception("The photo is over the server's upload limit")
