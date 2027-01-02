/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.chatbackground.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.zacsweers.metro.Inject
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundService
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.chatbackground.api.ChatThemeContent
import io.element.android.libraries.chatbackground.api.ChatThemeEdit
import io.element.android.libraries.chatbackground.api.ChatThemeSetting
import io.element.android.libraries.chatbackground.api.isChatPhotoHidden
import io.element.android.libraries.chatbackground.api.isPrivateChat
import io.element.android.libraries.core.coroutine.mapState
import io.element.android.libraries.core.extensions.flatMap
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.media.MediaPreviewService
import io.element.android.libraries.matrix.api.media.isPreviewEnabled
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.canChangeChatBackground
import io.element.android.libraries.matrix.api.room.powerlevels.permissionsAsState
import io.element.android.libraries.matrix.api.room.powerlevels.use
import io.element.android.libraries.matrix.ui.chatbackground.collectThemeAsState

enum class ChatThemeMode {
    Chat,
    Default,
}

data class ChatThemeTargetState(
    val current: ChatTheme,
    val defaultTheme: ChatTheme,
    val hasPermission: Boolean?,
    val isPhotoHidden: Boolean,
    /** False if this version does not support the stored content. The displayed theme can then be saved to replace it. */
    val isCurrentUnderstood: Boolean,
    val hasOwnContent: Boolean,
    val isDefaultPhoto: Boolean,
)

interface ChatThemeTarget {
    val mode: ChatThemeMode

    @Composable
    fun present(): ChatThemeTargetState

    suspend fun set(edit: ChatThemeEdit): Result<Unit>

    suspend fun setPhoto(draft: ChatBackgroundPhotoDraft, onUploaded: (url: String) -> Unit): Result<Unit>
}

@Inject
class RoomChatThemeTarget(
    private val room: JoinedRoom,
    private val chatBackgroundService: ChatBackgroundService,
    private val chatThemeSetting: ChatThemeSetting,
    private val mediaPreviewService: MediaPreviewService,
    private val matrixClient: MatrixClient,
) : ChatThemeTarget {
    override val mode = ChatThemeMode.Chat

    @Composable
    override fun present(): ChatThemeTargetState {
        val current by chatBackgroundService.collectThemeAsState(room)
        val isCurrentUnderstood by remember { chatBackgroundService.isThemeUnderstoodFlow(room) }.collectAsState(true)
        val hasOwnContent by remember { chatBackgroundService.hasOwnThemeFlow(room) }.collectAsState(false)
        val defaultTheme by chatThemeSetting.theme.collectAsState()
        val isDefaultUnderstood by chatThemeSetting.isContentUnderstood.collectAsState()
        // isDefaultUnderstood is a key because an unsupported photo decodes to the same theme as no photo.
        val isDefaultPhoto = remember(defaultTheme, isDefaultUnderstood) { ChatThemeContent.hasPhoto(chatThemeSetting.currentContent()) }
        val hasPermission by room.permissionsAsState<Boolean?>(null) { it.canChangeChatBackground() }
        val mediaPreviewValue by remember { mediaPreviewService.mediaPreviewConfigFlow.mapState { it.mediaPreviewValue } }.collectAsState()
        val joinRule by remember { room.roomInfoFlow.mapState { it.joinRule } }.collectAsState()
        return ChatThemeTargetState(
            current = current,
            defaultTheme = defaultTheme,
            hasPermission = hasPermission,
            isPhotoHidden = isChatPhotoHidden(joinRule.isPrivateChat(), mediaPreviewValue.isPreviewEnabled(joinRule)),
            isCurrentUnderstood = isCurrentUnderstood,
            hasOwnContent = hasOwnContent,
            isDefaultPhoto = isDefaultPhoto,
        )
    }

    override suspend fun set(edit: ChatThemeEdit): Result<Unit> = chatBackgroundService.set(room, edit, chatThemeSetting.currentContent())

    override suspend fun setPhoto(draft: ChatBackgroundPhotoDraft, onUploaded: (url: String) -> Unit): Result<Unit> {
        // Recheck before uploading. The permission can be revoked while the confirmation is open, and an upload cannot be undone.
        if (!room.roomPermissions().use(false) { it.canChangeChatBackground() }) {
            return Result.failure(IllegalStateException("No permission to set the chat theme"))
        }
        val url = draft.uploadedUrl?.let { Result.success(it) }
            ?: matrixClient.uploadMedia(draft.upload.mimetype, draft.upload.data).onSuccess(onUploaded)
        return url.flatMap { set(ChatThemeEdit.Wallpaper(draft.toPhoto(it))) }
    }
}

@Inject
class PersonalDefaultChatThemeTarget(
    private val chatThemeSetting: ChatThemeSetting,
) : ChatThemeTarget {
    override val mode = ChatThemeMode.Default

    @Composable
    override fun present(): ChatThemeTargetState {
        val current by chatThemeSetting.theme.collectAsState()
        val isCurrentUnderstood by chatThemeSetting.isContentUnderstood.collectAsState()
        return ChatThemeTargetState(
            current = current,
            defaultTheme = current,
            hasPermission = true,
            isPhotoHidden = false,
            isCurrentUnderstood = isCurrentUnderstood,
            hasOwnContent = true,
            isDefaultPhoto = false,
        )
    }

    override suspend fun set(edit: ChatThemeEdit): Result<Unit> = chatThemeSetting.set(edit)

    override suspend fun setPhoto(draft: ChatBackgroundPhotoDraft, onUploaded: (url: String) -> Unit): Result<Unit> =
        chatThemeSetting.setLocalPhoto(draft.upload, draft.dim, draft.alignX, draft.alignY)
}

private fun ChatBackgroundPhotoDraft.toPhoto(url: String) = ChatBackground.Photo(
    url = url,
    mimetype = upload.mimetype,
    width = upload.width,
    height = upload.height,
    size = upload.data.size.toLong(),
    blurhash = upload.blurhash,
    dim = dim,
    alignX = alignX,
    alignY = alignY,
)
