/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.api

/** Bubbles and wallpaper edits start from the stored content, so what this build cannot read survives them. */
sealed interface ChatThemeEdit {
    /** Such an edit must start from content that was read, or it erases the part it leaves alone. */
    val keepsStoredContent: Boolean
        get() = this is Bubbles || this is Wallpaper

    /** Null removes the key, which is the standard bubble. */
    data class Bubbles(val bubble: ChatBubbleColor?, val bubbleDark: ChatBubbleColor?) : ChatThemeEdit

    data class Wallpaper(val background: ChatBackground) : ChatThemeEdit

    data class Theme(val theme: ChatTheme) : ChatThemeEdit

    data object Remove : ChatThemeEdit
}

sealed interface ChatThemeEditTarget {
    data object AccountData : ChatThemeEditTarget

    data class Room(val default: ChatThemeDefaultContent) : ChatThemeEditTarget
}

/** The raw account data content a chat without a theme of its own starts from. */
data class ChatThemeDefaultContent(
    val contentJson: String? = null,
    val showsLocalPhoto: Boolean = false,
)
