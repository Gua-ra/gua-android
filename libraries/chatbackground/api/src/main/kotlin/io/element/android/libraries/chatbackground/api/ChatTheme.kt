/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.api

import androidx.annotation.StringRes

/** A null [bubble] selects the standard outgoing bubble. A null [bubbleDark] falls back to [bubble] in dark mode. */
data class ChatTheme(
    val background: ChatBackground = ChatBackground.None,
    val bubble: ChatBubbleColor? = null,
    val bubbleDark: ChatBubbleColor? = null,
) {
    fun outgoingBubble(isLight: Boolean): ChatBubbleColor? = if (isLight) bubble else bubble?.let { bubbleDark ?: it }

    /** Canonical form for the wire format. [bubbleDark] is non-null only when [bubble] is set to a different colour. */
    fun normalized(): ChatTheme = if (bubbleDark != null && (bubble == null || bubbleDark == bubble)) copy(bubbleDark = null) else this

    companion object {
        val STOCK = ChatTheme()
    }
}

@StringRes
fun ChatTheme.nameRes(isLight: Boolean): Int = when (background) {
    ChatBackground.None -> outgoingBubble(isLight)?.nameRes ?: background.nameRes
    else -> background.nameRes
}
