/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.expressions.api.gif.GifItem
import io.element.android.features.expressions.api.gif.GifLibrarySetting
import io.element.android.features.expressions.api.gif.GifPage
import io.element.android.features.expressions.api.gif.GifProvider
import io.element.android.features.expressions.api.gif.GifSender
import io.element.android.features.expressions.api.gif.RecentGifsStore
import io.element.android.features.expressions.api.panel.ExpressionComposer
import io.element.android.features.expressions.api.panel.ExpressionPanelEvent
import io.element.android.features.expressions.api.panel.ExpressionPanelPresenter
import io.element.android.features.expressions.api.panel.ExpressionPanelState
import io.element.android.features.expressions.api.panel.KeyboardContent
import io.element.android.features.expressions.api.sticker.RecentStickersStore
import io.element.android.features.expressions.api.sticker.StickerImage
import io.element.android.features.expressions.api.sticker.StickerLibrarySetting
import io.element.android.features.expressions.api.sticker.StickerLimitReachedException
import io.element.android.features.expressions.api.sticker.StickerPack
import io.element.android.features.expressions.api.sticker.StickerPackReader
import io.element.android.features.expressions.api.sticker.StickerRelation
import io.element.android.features.expressions.api.sticker.StickerSendException
import io.element.android.features.expressions.api.sticker.StickerSender
import io.element.android.features.expressions.impl.R
import io.element.android.features.expressions.impl.editor.EditorFrame
import io.element.android.features.expressions.impl.editor.EditorGeometry
import io.element.android.features.expressions.impl.editor.StickerEditorEngine
import io.element.android.features.expressions.impl.expressionErrorMessage
import io.element.android.features.expressions.impl.keyboard.KeyboardStickers
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarDispatcher
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarMessage
import io.element.android.libraries.di.RoomScope
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.emoji.api.picker.EmojiPickerPresenter
import io.element.android.libraries.emoji.api.recentemojis.AddRecentEmoji
import io.element.android.libraries.emoji.api.recentemojis.GetRecentEmojis
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.mediapickers.api.PickerProvider
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

private data class StickerReply(val answered: EventId?, val relation: StickerRelation)

@AssistedInject
class DefaultExpressionPanelPresenter(
    @Assisted private val composer: ExpressionComposer,
    private val room: JoinedRoom,
    private val featureFlagService: FeatureFlagService,
    private val stickerLibrarySetting: StickerLibrarySetting,
    private val gifLibrarySetting: GifLibrarySetting,
    private val recentStickersStore: RecentStickersStore,
    private val recentGifsStore: RecentGifsStore,
    private val stickerSender: StickerSender,
    private val gifSender: GifSender,
    private val gifProvider: GifProvider,
    private val stickerPackReader: StickerPackReader,
    private val emojiPickerPresenterFactory: EmojiPickerPresenter.Factory,
    private val getRecentEmojis: GetRecentEmojis,
    private val addRecentEmoji: AddRecentEmoji,
    private val pickerProvider: PickerProvider,
    private val editorEngine: StickerEditorEngine,
    private val keyboardStickers: KeyboardStickers,
    private val panelStore: ExpressionPanelStore,
    private val snackbarDispatcher: SnackbarDispatcher,
    @SessionCoroutineScope private val sessionCoroutineScope: CoroutineScope,
) : ExpressionPanelPresenter {
    @AssistedFactory
    @ContributesBinding(RoomScope::class)
    interface Factory : ExpressionPanelPresenter.Factory {
        override fun create(composer: ExpressionComposer): DefaultExpressionPanelPresenter
    }

    private val emojiPickerPresenter by lazy { emojiPickerPresenterFactory.create(getRecentEmojis) }

    @Composable
    override fun present(): ExpressionPanelState {
        val coroutineScope = rememberCoroutineScope()
        val isEnabled by remember { featureFlagService.isFeatureEnabledFlow(FeatureFlags.StickersAndGifs) }.collectAsState(initial = false)
        val showsGifs by remember { featureFlagService.isFeatureEnabledFlow(FeatureFlags.GifSearch) }.collectAsState(initial = false)
        var isOpen by remember { mutableStateOf(false) }
        var hasOpened by remember { mutableStateOf(false) }
        var tab by remember { mutableStateOf(ExpressionTab.Stickers) }
        val shownTab = if (tab == ExpressionTab.Gif && !showsGifs) ExpressionTab.Stickers else tab
        val stickerSearch = remember { TextFieldState() }
        val stickerQuery = stickerSearch.text.toString()
        val gifSearch = remember { TextFieldState() }
        val gifQuery = gifSearch.text.toString()
        var gifBrowse by remember { mutableStateOf<GifBrowse>(GifBrowse.Trending) }
        var gifContent by remember { mutableStateOf<GifContent>(GifContent.Loading) }
        var gifReload by remember { mutableIntStateOf(0) }
        var nextGifPage by remember { mutableIntStateOf(2) }
        var packs by remember { mutableStateOf<List<StickerPack>>(emptyList()) }
        var hasLoadedPacks by remember { mutableStateOf(false) }
        var sendingStickerUrls by remember { mutableStateOf(emptySet<String>()) }
        var overlay by remember { mutableStateOf<ExpressionOverlay?>(null) }
        var editorId by remember { mutableIntStateOf(0) }
        var loadMoreJob by remember { mutableStateOf<Job?>(null) }

        val library by stickerLibrarySetting.library.collectAsState()
        val gifLibrary by gifLibrarySetting.library.collectAsState()
        val recentStickers by remember { recentStickersStore.recents }.collectAsState(initial = emptyList())
        val roomInfo by room.roomInfoFlow.collectAsState()
        val emojiPickerState = if (hasOpened) emojiPickerPresenter.present() else null

        LaunchedEffect(Unit) {
            panelStore.lastTab()?.let { tab = it }
        }

        suspend fun loadPacks() {
            stickerPackReader.packs(room.roomId, roomInfo.name.orEmpty(), roomInfo.avatarUrl).onSuccess {
                packs = it
                hasLoadedPacks = true
            }
        }

        // Every opening tries again until the packs were read once.
        LaunchedEffect(isOpen) {
            if (isOpen && !hasLoadedPacks) loadPacks()
        }

        val favouriteGifIds = gifLibrary.favourites.filter { it.provider == gifProvider.id }.map { it.id }
        val recentGifIds by remember { recentGifsStore.recents }.collectAsState(initial = emptyList())

        suspend fun fetchGifs(page: Int): Result<GifPage> = when {
            gifQuery.isNotBlank() -> gifProvider.search(gifQuery.trim(), page)
            gifBrowse == GifBrowse.Trending -> gifProvider.trending(page)
            else -> {
                val ids = if (gifBrowse == GifBrowse.Recent) recentGifIds else favouriteGifIds
                gifProvider.items(ids).map { GifPage(items = it, page = 1, hasNext = false) }
            }
        }

        val gifRequestKey: Any = when {
            gifQuery.isNotBlank() -> gifQuery.trim()
            gifBrowse == GifBrowse.Recent -> recentGifIds
            gifBrowse == GifBrowse.Favourites -> favouriteGifIds
            else -> gifBrowse
        }
        LaunchedEffect(isOpen, shownTab, gifRequestKey, gifReload) {
            if (!isOpen || shownTab != ExpressionTab.Gif) return@LaunchedEffect
            loadMoreJob?.cancel()
            if (!gifProvider.isAvailable) {
                gifContent = GifContent.Unavailable
                return@LaunchedEffect
            }
            gifContent = GifContent.Loading
            if (gifQuery.isNotBlank()) delay(SEARCH_DEBOUNCE)
            nextGifPage = 2
            gifContent = fetchGifs(page = 1).fold(
                onSuccess = { GifContent.Loaded(it.items.toImmutableList(), hasNext = it.hasNext, isLoadingMore = false) },
                onFailure = { GifContent.Error },
            )
        }

        fun loadMoreGifs() {
            val loaded = gifContent as? GifContent.Loaded ?: return
            if (!loaded.hasNext || loaded.isLoadingMore) return
            gifContent = loaded.copy(isLoadingMore = true)
            loadMoreJob = coroutineScope.launch {
                fetchGifs(nextGifPage)
                    .onSuccess { page ->
                        nextGifPage++
                        gifContent = loaded.copy(items = (loaded.items + page.items).toImmutableList(), hasNext = page.hasNext, isLoadingMore = false)
                    }
                    .onFailure { gifContent = loaded.copy(hasNext = false, isLoadingMore = false) }
            }
        }

        fun isScreenGone(): Boolean = coroutineScope.coroutineContext[Job]?.isActive == false

        fun showError(error: Throwable, @StringRes fallback: Int = CommonStrings.error_unknown, retry: (() -> Unit)? = null) {
            val message = error.expressionErrorMessage() ?: fallback
            snackbarDispatcher.post(
                // The room is closed together with its screen, so a retry from another screen would always fail.
                if (retry != null && !isScreenGone()) {
                    SnackbarMessage(messageResId = message, duration = SnackbarDuration.Long, actionResId = CommonStrings.action_retry, action = retry)
                } else {
                    SnackbarMessage(messageResId = message)
                }
            )
        }

        /** A retry passes [firstReply], the reply of the first attempt: another one can be open by then. */
        fun sendSticker(image: StickerImage, firstReply: StickerReply? = null) {
            if (image.url in sendingStickerUrls) return
            sendingStickerUrls = sendingStickerUrls + image.url
            sessionCoroutineScope.launch {
                val reply = firstReply ?: StickerReply(composer.inReplyToEventId, composer.stickerRelation())
                stickerSender.send(image, reply.relation)
                    .onSuccess {
                        recentStickersStore.add(image)
                        composer.onSent(reply.answered)
                    }
                    .onFailure { showError(it, R.string.gua_sticker_send_failed) { sendSticker(image, reply) } }
                sendingStickerUrls = sendingStickerUrls - image.url
            }
        }

        fun sendGif(item: GifItem, caption: String, answered: EventId?) {
            val preview = overlay as? ExpressionOverlay.GifPreview
            if (preview?.isSending == true) return
            if (preview != null) overlay = preview.copy(isSending = true)
            sessionCoroutineScope.launch {
                gifSender.send(item, caption, answered, composer.timelineMode)
                    .onSuccess {
                        recentGifsStore.add(item.id)
                        composer.onSent(answered)
                        if ((overlay as? ExpressionOverlay.GifPreview)?.item == item) overlay = null
                    }
                    .onFailure {
                        (overlay as? ExpressionOverlay.GifPreview)?.let { current -> overlay = current.copy(isSending = false) }
                        showError(it, R.string.gua_gif_send_failed) { sendGif(item, caption, answered) }
                    }
            }
        }

        /** Null once the editor is closed. Whatever it started and still runs must then change nothing. */
        fun openEditor(id: Int): StickerEditorState? = (overlay as? ExpressionOverlay.Editor)?.takeIf { it.id == id }?.editor

        fun updateEditor(id: Int, update: (StickerEditorState) -> StickerEditorState) {
            openEditor(id)?.let { overlay = ExpressionOverlay.Editor(id, update(it)) }
        }

        val imagePicker = pickerProvider.registerGalleryImagePicker { uri ->
            if (uri == null) return@registerGalleryImagePicker
            coroutineScope.launch {
                val showsNote = !panelStore.hasShownEditorNote()
                val id = ++editorId
                overlay = ExpressionOverlay.Editor(
                    id,
                    StickerEditorState(
                        picture = null,
                        cutOut = null,
                        isCutOutOn = false,
                        text = "",
                        isSaving = false,
                        showsNote = showsNote,
                        errorResId = null,
                    ),
                )
                val picture = editorEngine.load(uri)
                if (openEditor(id) == null) return@launch
                if (picture == null) {
                    overlay = null
                    snackbarDispatcher.post(SnackbarMessage(R.string.gua_stickers_editor_unreadable))
                    return@launch
                }
                updateEditor(id) { it.copy(picture = picture) }
                val cutOut = editorEngine.cutOut(picture)
                updateEditor(id) { it.copy(cutOut = cutOut, isCutOutOn = cutOut != null) }
            }
        }

        fun saveCreatedSticker(frame: EditorFrame, send: Boolean) {
            val id = editorId
            val editor = openEditor(id) ?: return
            val picture = editor.shownPicture ?: return
            if (editor.isSaving) return
            updateEditor(id) { it.copy(isSaving = true, errorResId = null) }
            sessionCoroutineScope.launch {
                runCatchingExceptions {
                    val canvas = editorEngine.render(picture, frame, editor.text)
                    val file = editorEngine.encode(canvas, editor.text) ?: error("Nothing to keep in the picture")
                    val image = stickerSender.upload(file).getOrThrow()
                    if (openEditor(id) == null) return@launch
                    val libraryError = stickerLibrarySetting.add(image).exceptionOrNull()
                    if (openEditor(id) == null) {
                        // A write that has begun cannot be stopped, only undone.
                        if (libraryError == null) stickerLibrarySetting.deleteByUrl(image.url)
                        return@launch
                    }
                    // A sticker needs no place in My stickers to be sent.
                    if (libraryError != null && !(send && libraryError is StickerLimitReachedException)) throw libraryError
                    image to libraryError
                }
                    .onSuccess { (image, libraryError) ->
                        overlay = null
                        panelStore.setEditorNoteShown()
                        if (send) sendSticker(image)
                        libraryError?.let { showError(it) }
                    }
                    .onFailure { error ->
                        // The upload fails with a message about sending, also when the sticker was only to be saved.
                        val message = if (!send && error is StickerSendException) null else error.expressionErrorMessage()
                        val errorResId = message ?: CommonStrings.error_unknown
                        // The editor covers the chat and its snackbar, but it goes away with the screen.
                        if (isScreenGone() && openEditor(id) != null) snackbarDispatcher.post(SnackbarMessage(errorResId))
                        updateEditor(id) { it.copy(isSaving = false, errorResId = errorResId) }
                    }
            }
        }

        // Not tied to the screen: an edit can wait for a sync, and its result still matters after leaving the room.
        fun launchLibraryEdit(edit: suspend () -> Result<Unit>) {
            sessionCoroutineScope.launch {
                edit().onFailure {
                    // This sheet stays open after an edit and would cover the message.
                    if (overlay is ExpressionOverlay.TimelineSticker) overlay = null
                    showError(it)
                }
            }
        }

        fun saveSticker(image: StickerImage) {
            overlay = null
            launchLibraryEdit {
                stickerLibrarySetting.add(image)
                    .onSuccess { snackbarDispatcher.post(SnackbarMessage(R.string.gua_stickers_saved)) }
            }
        }

        fun handlePanelEvent(event: PanelEvent) {
            if (!showsGifs && event.needsGifs()) return
            when (event) {
                is PanelEvent.SelectTab -> {
                    tab = event.tab
                    coroutineScope.launch { panelStore.setLastTab(event.tab) }
                }
                is PanelEvent.InsertEmoji -> {
                    composer.insertEmoji(event.emoji)
                    coroutineScope.launch { addRecentEmoji(event.emoji) }
                }
                is PanelEvent.SendSticker -> sendSticker(event.image)
                is PanelEvent.ShowStickerActions -> overlay = ExpressionOverlay.StickerActions(event.tile, event.section)
                is PanelEvent.ToggleStickerFavourite -> {
                    if (overlay is ExpressionOverlay.StickerActions) overlay = null
                    val isFavourite = library.isFavourite(event.image.url)
                    launchLibraryEdit {
                        if (isFavourite) {
                            stickerLibrarySetting.unfavourite(event.image.url)
                        } else {
                            stickerLibrarySetting.favourite(event.image)
                        }
                    }
                }
                is PanelEvent.RemoveRecentSticker -> {
                    overlay = null
                    coroutineScope.launch { recentStickersStore.remove(event.url) }
                }
                is PanelEvent.RequestDeleteSticker -> overlay = ExpressionOverlay.ConfirmDelete(event.shortcode)
                PanelEvent.ConfirmDeleteSticker -> {
                    val shortcode = (overlay as? ExpressionOverlay.ConfirmDelete)?.shortcode ?: return
                    overlay = null
                    launchLibraryEdit { stickerLibrarySetting.delete(shortcode) }
                }
                is PanelEvent.SaveSticker -> saveSticker(event.image)
                is PanelEvent.BrowseGifs -> {
                    gifSearch.clearText()
                    gifBrowse = event.browse
                }
                PanelEvent.LoadMoreGifs -> loadMoreGifs()
                PanelEvent.RetryGifs -> gifReload++
                is PanelEvent.OpenGif -> overlay = ExpressionOverlay.GifPreview(event.item, isSending = false)
                is PanelEvent.ToggleGifFavourite -> {
                    val isFavourite = event.item.id in favouriteGifIds
                    launchLibraryEdit {
                        if (isFavourite) {
                            gifLibrarySetting.unfavourite(event.item.id)
                        } else {
                            gifLibrarySetting.favourite(event.item.id)
                        }
                    }
                }
                is PanelEvent.SendGif -> sendGif(event.item, event.caption, composer.inReplyToEventId)
                PanelEvent.CreateSticker -> imagePicker.launch()
                is PanelEvent.SetCutOut -> updateEditor(editorId) { it.copy(isCutOutOn = event.isOn && it.cutOut != null) }
                is PanelEvent.UpdateStickerText -> updateEditor(editorId) { it.copy(text = EditorGeometry.limitText(event.text)) }
                is PanelEvent.SaveCreatedSticker -> saveCreatedSticker(event.frame, event.send)
                PanelEvent.DismissOverlay -> {
                    if (overlay is ExpressionOverlay.Editor) coroutineScope.launch { panelStore.setEditorNoteShown() }
                    overlay = null
                }
            }
        }

        fun receiveKeyboardContent(content: KeyboardContent, fallback: () -> Unit) {
            val received = keyboardStickers.take(content) ?: return fallback()
            sessionCoroutineScope.launch {
                when (val outcome = keyboardStickers.send(received, composer)) {
                    KeyboardStickers.Outcome.NotOurs -> fallback()
                    is KeyboardStickers.Outcome.SentSticker -> recentStickersStore.add(outcome.image)
                    KeyboardStickers.Outcome.SentGif -> Unit
                    is KeyboardStickers.Outcome.Failed -> showError(outcome.error)
                }
            }
        }

        fun handleEvent(event: ExpressionPanelEvent) {
            if (!isEnabled) {
                if (event is ExpressionPanelEvent.ReceiveKeyboardContent) event.fallback()
                return
            }
            when (event) {
                ExpressionPanelEvent.Open -> {
                    isOpen = true
                    hasOpened = true
                }
                ExpressionPanelEvent.Close -> isOpen = false
                is ExpressionPanelEvent.ShowTimelineSticker -> {
                    overlay = ExpressionOverlay.TimelineSticker(event.image, packName = packs.packNameOf(event.image.url))
                    if (!hasLoadedPacks) {
                        coroutineScope.launch {
                            loadPacks()
                            (overlay as? ExpressionOverlay.TimelineSticker)?.let { current ->
                                overlay = current.copy(packName = packs.packNameOf(current.image.url))
                            }
                        }
                    }
                }
                is ExpressionPanelEvent.SaveTimelineSticker -> saveSticker(event.image)
                is ExpressionPanelEvent.ReceiveKeyboardContent -> receiveKeyboardContent(event.content, event.fallback)
            }
        }

        val sections = remember(recentStickers, library, packs, stickerQuery) {
            StickerSections.build(recentStickers, library, packs, stickerQuery)
        }

        return DefaultExpressionPanelState(
            isEnabled = isEnabled,
            isOpen = isEnabled && isOpen,
            tab = shownTab,
            showsGifs = showsGifs,
            stickerSearch = stickerSearch,
            gifSearch = gifSearch,
            emojiPickerState = emojiPickerState,
            stickerSections = if (isEnabled) sections else persistentListOf(),
            sendingStickerUrls = sendingStickerUrls.toImmutableSet(),
            favouriteStickerUrls = library.favourites.map { it.url }.toImmutableSet(),
            savedStickerUrls = library.stickers.map { it.image.url }.toImmutableSet(),
            gifBrowse = gifBrowse,
            gifContent = gifContent,
            favouriteGifIds = favouriteGifIds.toImmutableSet(),
            overlay = overlay,
            panelSink = ::handlePanelEvent,
            eventSink = ::handleEvent,
        )
    }

    private suspend fun StickerLibrarySetting.deleteByUrl(url: String) {
        library.value.stickers.firstOrNull { it.image.url == url }?.let { delete(it.shortcode) }
    }

    private fun List<StickerPack>.packNameOf(url: String): String? = firstOrNull { pack -> pack.stickers.any { it.image.url == url } }?.displayName

    private fun PanelEvent.needsGifs(): Boolean = when (this) {
        is PanelEvent.SelectTab -> tab == ExpressionTab.Gif
        is PanelEvent.BrowseGifs,
        PanelEvent.LoadMoreGifs,
        PanelEvent.RetryGifs,
        is PanelEvent.OpenGif,
        is PanelEvent.ToggleGifFavourite,
        is PanelEvent.SendGif -> true
        is PanelEvent.InsertEmoji,
        is PanelEvent.SendSticker,
        is PanelEvent.ShowStickerActions,
        is PanelEvent.ToggleStickerFavourite,
        is PanelEvent.RemoveRecentSticker,
        is PanelEvent.RequestDeleteSticker,
        PanelEvent.ConfirmDeleteSticker,
        is PanelEvent.SaveSticker,
        PanelEvent.CreateSticker,
        is PanelEvent.SetCutOut,
        is PanelEvent.UpdateStickerText,
        is PanelEvent.SaveCreatedSticker,
        PanelEvent.DismissOverlay -> false
    }

    private companion object {
        val SEARCH_DEBOUNCE = 300.milliseconds
    }
}
