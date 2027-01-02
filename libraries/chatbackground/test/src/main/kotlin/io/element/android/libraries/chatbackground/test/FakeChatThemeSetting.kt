/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.test

import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundCodec
import io.element.android.libraries.chatbackground.api.ChatBackgroundPhotoUpload
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.chatbackground.api.ChatThemeContent
import io.element.android.libraries.chatbackground.api.ChatThemeDefaultContent
import io.element.android.libraries.chatbackground.api.ChatThemeEdit
import io.element.android.libraries.chatbackground.api.ChatThemeEditTarget
import io.element.android.libraries.chatbackground.api.ChatThemeSetting
import kotlinx.coroutines.flow.MutableStateFlow

class FakeChatThemeSetting(
    initialTheme: ChatTheme = ChatTheme.STOCK,
    private val setResult: (ChatTheme) -> Result<Unit> = { Result.success(Unit) },
    initialContent: String? = null,
    private val setLocalPhotoResult: () -> Result<Unit> = { Result.success(Unit) },
) : ChatThemeSetting {
    override val theme = MutableStateFlow(initialContent?.let(ChatBackgroundCodec::decode) ?: initialTheme)
    var content: String? = initialContent ?: ChatBackgroundCodec.encode(initialTheme)
    override val isContentUnderstood = MutableStateFlow(ChatBackgroundCodec.isUnderstood(content))
    var showsLocalPhoto = false
    val sentEdits = mutableListOf<ChatThemeEdit>()
    val sentContents = mutableListOf<String>()
    val sentThemes = mutableListOf<ChatTheme>()
    val localPhotos = mutableListOf<LocalPhoto>()

    data class LocalPhoto(val photo: ChatBackgroundPhotoUpload, val dim: Int, val alignX: Int, val alignY: Int)

    override fun preload() = Unit

    override fun currentContent() = ChatThemeDefaultContent(contentJson = content, showsLocalPhoto = showsLocalPhoto)

    override suspend fun set(edit: ChatThemeEdit): Result<Unit> {
        val written = ChatThemeContent.applyEdit(content, edit, ChatThemeEditTarget.AccountData)
        val writtenTheme = ChatBackgroundCodec.decode(written)
        sentEdits += edit
        sentContents += written
        sentThemes += writtenTheme
        return setResult(writtenTheme).onSuccess {
            content = written
            isContentUnderstood.value = ChatBackgroundCodec.isUnderstood(written)
            if (edit !is ChatThemeEdit.Bubbles) showsLocalPhoto = false
            theme.value = if (showsLocalPhoto) writtenTheme.copy(background = theme.value.background) else writtenTheme
        }
    }

    override suspend fun setLocalPhoto(photo: ChatBackgroundPhotoUpload, dim: Int, alignX: Int, alignY: Int): Result<Unit> {
        localPhotos += LocalPhoto(photo, dim, alignX, alignY)
        return setLocalPhotoResult().onSuccess {
            showsLocalPhoto = true
            theme.value = theme.value.copy(background = aLocalPhoto(photo, dim, alignX, alignY))
        }
    }
}

fun aLocalPhoto(photo: ChatBackgroundPhotoUpload, dim: Int, alignX: Int, alignY: Int) = ChatBackground.Photo(
    url = "file:///data/chat-theme-default-photo/photo.jpg",
    mimetype = photo.mimetype,
    width = photo.width,
    height = photo.height,
    size = photo.data.size.toLong(),
    blurhash = photo.blurhash,
    dim = dim,
    alignX = alignX,
    alignY = alignY,
)
