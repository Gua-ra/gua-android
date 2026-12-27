/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.chatbackground.impl

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundPhotoProcessor
import io.element.android.libraries.chatbackground.api.ChatBackgroundPhotoUpload
import io.element.android.libraries.chatbackground.api.ChatPhotoCredit
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.chatbackground.api.ChatThemeEdit
import io.element.android.libraries.core.extensions.flatMap
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarDispatcher
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarMessage
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.mediapickers.api.PickerProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@AssistedInject
class ChatThemePresenter(
    @Assisted private val target: ChatThemeTarget,
    private val matrixClient: MatrixClient,
    private val photoProcessor: ChatBackgroundPhotoProcessor,
    private val mediaPickerProvider: PickerProvider,
    private val snackbarDispatcher: SnackbarDispatcher,
    @SessionCoroutineScope private val sessionCoroutineScope: CoroutineScope,
) : Presenter<ChatThemeState> {
    @AssistedFactory
    fun interface Factory {
        fun create(target: ChatThemeTarget): ChatThemePresenter
    }

    @Composable
    override fun present(): ChatThemeState {
        val coroutineScope = rememberCoroutineScope()
        val targetState = target.present()
        val current = targetState.current
        val base = baseChatTheme(target.mode, current, targetState.defaultTheme, targetState.hasOwnContent, targetState.isDefaultPhoto)
        val canChange = targetState.hasPermission == true
        var page by remember { mutableStateOf<ChatThemePage>(ChatThemePage.Gallery) }
        var preview by remember { mutableStateOf<ChatThemePreview?>(null) }
        var photoDraft by remember { mutableStateOf<ChatBackgroundPhotoDraft?>(null) }
        var showsPhotoCredits by remember { mutableStateOf(false) }
        var licenceNoticeCredit by remember { mutableStateOf<ChatPhotoCredit?>(null) }
        var operation by remember { mutableStateOf(ChatThemeOperation.Save) }
        val action = remember { mutableStateOf<AsyncAction<Unit>>(AsyncAction.Uninitialized) }

        val photoPicker = mediaPickerProvider.registerGalleryImagePicker { uri ->
            uri ?: return@registerGalleryImagePicker
            operation = ChatThemeOperation.PreparePhoto
            coroutineScope.preparePhoto(uri, action) { photoDraft = ChatBackgroundPhotoDraft(it) }
        }

        fun onSaved() {
            photoDraft = null
            preview = null
            page = ChatThemePage.Gallery
        }

        fun editToSave(): ChatThemeEdit? {
            val shown = preview
            if (shown == null) {
                val chosen = (page as? ChatThemePage.BubblePicker)?.appliedTo(base)?.normalized() ?: return null
                if (!isChange(chosen, current, base, isPickerChoice = true)) return null
                return ChatThemeEdit.Bubbles(chosen.bubble, chosen.bubbleDark)
            }
            val isPickerChoice = page == ChatThemePage.WallpaperPicker
            if (!isChoiceChange(shown.saved, current, base, isPickerChoice, targetState.isCurrentUnderstood)) return null
            return when {
                isPickerChoice -> ChatThemeEdit.Wallpaper(shown.saved.background)
                shown.saved == ChatTheme.STOCK -> ChatThemeEdit.Remove
                else -> ChatThemeEdit.Theme(shown.saved)
            }
        }

        fun save() {
            val draft = photoDraft
            val write: suspend () -> Result<Unit> = if (draft != null) {
                { target.setPhoto(draft) { url -> photoDraft = photoDraft?.copy(uploadedUrl = url) } }
            } else {
                val edit = editToSave() ?: return
                { target.set(edit) }
            }
            operation = ChatThemeOperation.Save
            coroutineScope.save(action, ::onSaved, write)
        }

        fun previewOf(theme: ChatTheme): ChatThemePreview {
            val shown = if (theme == ChatTheme.STOCK && target.mode == ChatThemeMode.Chat) targetState.defaultTheme else theme
            return ChatThemePreview(shown = shown, saved = theme)
        }

        fun handleEvent(event: ChatThemeEvent) {
            when (event) {
                is ChatThemeEvent.SelectTheme -> if (canChange) preview = previewOf(event.theme)
                ChatThemeEvent.SelectDefault -> if (canChange) preview = previewOf(ChatTheme.STOCK)
                ChatThemeEvent.OpenBubblePicker -> if (canChange) page = ChatThemePage.BubblePicker(base.bubble, base.bubbleDark)
                is ChatThemeEvent.SelectBubble -> if (page is ChatThemePage.BubblePicker) page = ChatThemePage.BubblePicker(selection = event.bubble)
                ChatThemeEvent.OpenWallpaperPicker -> if (canChange) page = ChatThemePage.WallpaperPicker
                is ChatThemeEvent.SelectWallpaper -> if (canChange) preview = previewOf(base.copy(background = event.background))
                ChatThemeEvent.ChoosePhoto -> if (canChange) photoPicker.launch()
                is ChatThemeEvent.SetPhotoDim -> photoDraft = photoDraft?.copy(
                    dim = event.dim.coerceIn(0, ChatBackground.Photo.MAX_DIM),
                    isDarkPreview = true,
                )
                is ChatThemeEvent.SetPhotoAlign -> photoDraft = photoDraft?.copy(
                    alignX = event.x.coerceIn(0, ChatBackground.Photo.MAX_ALIGN),
                    alignY = event.y.coerceIn(0, ChatBackground.Photo.MAX_ALIGN),
                )
                is ChatThemeEvent.SetDarkPreview -> {
                    val draft = photoDraft
                    if (draft != null) {
                        photoDraft = draft.copy(isDarkPreview = event.isDark)
                    } else {
                        preview = preview?.copy(isDarkPreview = event.isDark)
                    }
                }
                ChatThemeEvent.OpenPhotoCredits -> showsPhotoCredits = true
                is ChatThemeEvent.OpenLicenceNotice -> if (event.credit.notice != null) licenceNoticeCredit = event.credit
                ChatThemeEvent.Save -> if (canChange) {
                    if (photoDraft != null && target.mode == ChatThemeMode.Chat) action.value = AsyncAction.ConfirmingNoParams else save()
                }
                // Not ignored without permission: the target checks it again and answers with the error.
                ChatThemeEvent.SharePhoto -> if (action.value.isConfirming()) save()
                ChatThemeEvent.Cancel -> when {
                    action.value.isConfirming() -> action.value = AsyncAction.Uninitialized
                    licenceNoticeCredit != null -> licenceNoticeCredit = null
                    showsPhotoCredits -> showsPhotoCredits = false
                    photoDraft != null -> photoDraft = null
                    preview != null -> preview = null
                    else -> page = ChatThemePage.Gallery
                }
                ChatThemeEvent.ClearError -> action.value = AsyncAction.Uninitialized
            }
        }

        return ChatThemeState(
            mode = target.mode,
            current = current,
            defaultTheme = targetState.defaultTheme,
            hasPermission = targetState.hasPermission,
            isPhotoHidden = targetState.isPhotoHidden,
            isCurrentUnderstood = targetState.isCurrentUnderstood,
            hasOwnContent = targetState.hasOwnContent,
            isDefaultPhoto = targetState.isDefaultPhoto,
            page = page,
            preview = preview,
            photoDraft = photoDraft,
            showsPhotoCredits = showsPhotoCredits,
            licenceNoticeCredit = licenceNoticeCredit,
            operation = operation,
            action = action.value,
            eventSink = ::handleEvent,
        )
    }

    private fun CoroutineScope.preparePhoto(uri: Uri, action: MutableState<AsyncAction<Unit>>, onPrepared: (ChatBackgroundPhotoUpload) -> Unit) = launch {
        action.value = AsyncAction.Loading
        photoProcessor.process(uri)
            .flatMap { upload ->
                // The personal default's photo is never uploaded, so the server's limit does not apply.
                val maxSize = if (target.mode == ChatThemeMode.Chat) matrixClient.getMaxFileUploadSize().getOrNull() else null
                if (maxSize != null && upload.data.size > maxSize) Result.failure(PhotoTooLargeException()) else Result.success(upload)
            }
            .onSuccess {
                onPrepared(it)
                action.value = AsyncAction.Uninitialized
            }
            .onFailure { action.value = AsyncAction.Failure(it) }
    }

    private fun CoroutineScope.save(action: MutableState<AsyncAction<Unit>>, onSaved: () -> Unit, write: suspend () -> Result<Unit>) {
        // Before launching, so a second tap on Share wallpaper no longer finds a confirmation.
        action.value = AsyncAction.Loading
        val screenScope = this
        sessionCoroutineScope.launch {
            write()
                .onSuccess {
                    onSaved()
                    action.value = AsyncAction.Uninitialized
                }
                .onFailure {
                    if (screenScope.isActive) {
                        action.value = AsyncAction.Failure(it)
                    } else {
                        snackbarDispatcher.post(SnackbarMessage(R.string.gua_chat_background_error_generic))
                    }
                }
        }
    }
}
