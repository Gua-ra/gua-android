/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.api

import io.element.android.libraries.matrix.api.media.MediaPreviewValue
import io.element.android.libraries.matrix.api.media.isPreviewEnabled
import io.element.android.libraries.matrix.api.room.join.JoinRule

fun effectiveChatTheme(
    chatTheme: ChatTheme,
    defaultTheme: ChatTheme,
    roomIsPrivate: Boolean,
    mediaShown: Boolean,
): ChatTheme {
    if (chatTheme == ChatTheme.STOCK) return defaultTheme
    val isPhotoHidden = chatTheme.background is ChatBackground.Photo && isChatPhotoHidden(roomIsPrivate, mediaShown)
    return if (isPhotoHidden) defaultTheme else chatTheme
}

fun isChatPhotoHidden(roomIsPrivate: Boolean, mediaShown: Boolean) = !roomIsPrivate && !mediaShown

fun JoinRule?.isPrivateChat(): Boolean = MediaPreviewValue.Private.isPreviewEnabled(this)
