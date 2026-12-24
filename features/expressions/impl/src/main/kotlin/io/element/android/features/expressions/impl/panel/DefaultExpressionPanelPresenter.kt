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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.expressions.api.gif.GifCategory
import io.element.android.features.expressions.api.gif.GifItem
import io.element.android.features.expressions.api.gif.GifLibrarySetting
import io.element.android.features.expressions.api.gif.GifPage
import io.element.android.features.expressions.api.gif.GifProvider
import io.element.android.features.expressions.api.gif.GifProviders
import io.element.android.features.expressions.api.gif.GifSendException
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
import io.element.android.features.expressions.api.sticker.StickerPack
import io.element.android.features.expressions.api.sticker.StickerPackReader
import io.element.android.features.expressions.api.sticker.StickerSender
import io.element.android.features.expressions.impl.R
import io.element.android.features.expressions.impl.editor.EditorFrame
import io.element.android.features.expressions.impl.editor.EditorGeometry
import io.element.android.features.expressions.impl.editor.StickerEditorEngine
import io.element.android.features.expressions.impl.expressionErrorMessage
import io.element.android.features.expressions.impl.gif.ChatGif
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
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.mediapickers.api.PickerProvider
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.time.Duration.Companion.milliseconds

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
    private val gifProviders: GifProviders,
    private val chatGifsPresenter: ChatGifsPresenter,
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
        val availableGifProviders by gifProviders.providers.collectAsState()
        var gifSource by remember { mutableStateOf<String?>(null) }
        val gifProvider = availableGifProviders.firstOrNull { it.description.id == gifSource } ?: availableGifProviders.firstOrNull()
        val gifProviderId = gifProvider?.description?.id
        var isOpen by remember { mutableStateOf(false) }
        var hasOpened by remember { mutableStateOf(false) }
        var tab by remember { mutableStateOf(ExpressionTab.Stickers) }
        val shownTab = if (tab == ExpressionTab.Gif && gifProvider == null) ExpressionTab.Stickers else tab
        val stickerSearch = remember { TextFieldState() }
        val stickerQuery = stickerSearch.text.toString()
        // They start over with another provider, so that none is asked for what was typed or picked in another.
        val gifSearch = remember(gifProviderId) { TextFieldState() }
        val gifQuery = gifSearch.text.toString()
        var providerBrowse by remember(gifProviderId) { mutableStateOf<GifBrowse>(GifBrowse.Trending) }
        var gifCategories by remember(gifProviderId) { mutableStateOf<ImmutableList<GifCategory>>(persistentListOf()) }
        var gifContent by remember(gifProviderId) { mutableStateOf<GifContent>(GifContent.Loading) }
        // The user's chats belong to no provider, so they stay open when the provider changes.
        var isBrowsingChats by remember { mutableStateOf(false) }
        val gifBrowse = if (isBrowsingChats) GifBrowse.FromChats else providerBrowse
        var gifReload by remember { mutableIntStateOf(0) }
        var nextGifPage by remember { mutableIntStateOf(2) }
        var packs by remember { mutableStateOf<List<StickerPack>>(emptyList()) }
        var sendingStickerUrls by remember { mutableStateOf(emptySet<String>()) }
        var overlay by remember { mutableStateOf<ExpressionOverlay?>(null) }
        var loadMoreJob by remember { mutableStateOf<Job?>(null) }

        val library by stickerLibrarySetting.library.collectAsState()
        val gifLibrary by gifLibrarySetting.library.collectAsState()
        val recentStickers by remember { recentStickersStore.recents }.collectAsState(initial = emptyList())
        val roomInfo by room.roomInfoFlow.collectAsState()
        val emojiPickerState = if (hasOpened) emojiPickerPresenter.present() else null

        LaunchedEffect(Unit) {
            // Before the tab, so that the GIF tab does not open with another source first.
            gifSource = panelStore.lastGifSource()
            panelStore.lastTab()?.let { tab = it }
        }

        suspend fun loadPacks() {
            stickerPackReader.packs(room.roomId, roomInfo.name.orEmpty(), roomInfo.avatarUrl).onSuccess { packs = it }
        }

        LaunchedEffect(hasOpened) {
            if (hasOpened) loadPacks()
        }

        val favouriteGifIds = gifLibrary.favourites.filter { it.provider == gifProviderId }.map { it.id }
        // Keyed, because a collected state keeps its value when its flow changes: one provider would be asked for the ids of another.
        val recentGifIds by key(gifProviderId) {
            remember { gifProviderId?.let(recentGifsStore::recents) ?: flowOf(emptyList()) }.collectAsState(initial = emptyList())
        }

        suspend fun fetchGifs(provider: GifProvider, ids: List<String>): Result<GifPage> =
            provider.items(ids).map { GifPage(items = it, page = 1, hasNext = false) }

        suspend fun fetchGifs(provider: GifProvider, page: Int): Result<GifPage> {
            if (gifQuery.isNotBlank()) return provider.search(gifQuery.trim(), page)
            return when (val browse = gifBrowse) {
                GifBrowse.FromChats -> Result.success(GifPage(items = emptyList(), page = page, hasNext = false))
                GifBrowse.Trending -> provider.trending(page)
                GifBrowse.Recent -> fetchGifs(provider, recentGifIds)
                GifBrowse.Favourites -> fetchGifs(provider, favouriteGifIds)
                is GifBrowse.Category -> provider.category(browse.id, page)
            }
        }

        val isGifTabShown = isOpen && shownTab == ExpressionTab.Gif
        val showsChatGifs = isBrowsingChats && gifQuery.isBlank()
        val chatGifsState = chatGifsPresenter.present(isShown = isEnabled && isGifTabShown && showsChatGifs)

        val gifRequestKey: Any = when {
            gifQuery.isNotBlank() -> gifQuery.trim()
            gifBrowse == GifBrowse.Recent -> recentGifIds
            gifBrowse == GifBrowse.Favourites -> favouriteGifIds
            else -> gifBrowse
        }
        LaunchedEffect(isOpen, shownTab, gifProvider, gifRequestKey, gifReload) {
            if (!isGifTabShown || showsChatGifs || gifProvider == null) return@LaunchedEffect
            loadMoreJob?.cancel()
            gifContent = GifContent.Loading
            if (gifQuery.isNotBlank()) delay(SEARCH_DEBOUNCE)
            nextGifPage = 2
            gifContent = fetchGifs(gifProvider, page = 1).fold(
                onSuccess = { GifContent.Loaded(it.items.toImmutableList(), hasNext = it.hasNext, isLoadingMore = false) },
                onFailure = { GifContent.Error },
            )
        }

        LaunchedEffect(isOpen, shownTab, showsChatGifs, gifProvider, gifReload) {
            if (!isGifTabShown || showsChatGifs || gifCategories.isNotEmpty()) return@LaunchedEffect
            gifProvider?.categories()
                ?.onSuccess { gifCategories = it.toImmutableList() }
                ?.onFailure { Timber.w(it, "Showing GIFs without their categories") }
        }

        fun loadMoreGifs() {
            val provider = gifProvider ?: return
            val loaded = gifContent as? GifContent.Loaded ?: return
            if (!loaded.hasNext || loaded.isLoadingMore) return
            gifContent = loaded.copy(isLoadingMore = true)
            loadMoreJob = coroutineScope.launch {
                fetchGifs(provider, nextGifPage)
                    .onSuccess { page ->
                        nextGifPage++
                        gifContent = loaded.copy(items = (loaded.items + page.items).toImmutableList(), hasNext = page.hasNext, isLoadingMore = false)
                    }
                    .onFailure { gifContent = loaded.copy(hasNext = false, isLoadingMore = false) }
            }
        }

        fun showError(error: Throwable, @StringRes fallback: Int = CommonStrings.error_unknown, retry: (() -> Unit)? = null) {
            val message = error.expressionErrorMessage() ?: fallback
            snackbarDispatcher.post(
                if (retry != null) {
                    SnackbarMessage(messageResId = message, duration = SnackbarDuration.Long, actionResId = CommonStrings.action_retry, action = retry)
                } else {
                    SnackbarMessage(messageResId = message)
                }
            )
        }

        fun sendSticker(image: StickerImage) {
            if (image.url in sendingStickerUrls) return
            sendingStickerUrls = sendingStickerUrls + image.url
            sessionCoroutineScope.launch {
                stickerSender.send(image, composer.stickerRelation())
                    .onSuccess {
                        recentStickersStore.add(image)
                        composer.onSent()
                    }
                    .onFailure { showError(it, R.string.gua_sticker_send_failed) { sendSticker(image) } }
                sendingStickerUrls = sendingStickerUrls - image.url
            }
        }

        fun sendGif(item: GifItem, caption: String) {
            val preview = overlay as? ExpressionOverlay.GifPreview
            if (preview?.isSending == true) return
            if (preview != null) overlay = preview.copy(isSending = true)
            sessionCoroutineScope.launch {
                gifSender.send(item, caption, composer.inReplyToEventId, composer.timelineMode)
                    .onSuccess {
                        recentGifsStore.add(item.id, item.provider.id)
                        composer.onSent()
                        if ((overlay as? ExpressionOverlay.GifPreview)?.item == item) overlay = null
                    }
                    .onFailure {
                        // The preview would cover the message. The retry keeps the caption.
                        if ((overlay as? ExpressionOverlay.GifPreview)?.item == item) overlay = null
                        showError(it, R.string.gua_gif_send_failed) { sendGif(item, caption) }
                    }
            }
        }

        fun sendChatGif(gif: ChatGif, caption: String) {
            val preview = overlay as? ExpressionOverlay.ChatGifPreview
            if (preview?.isSending == true) return
            if (preview != null) overlay = preview.copy(isSending = true)
            sessionCoroutineScope.launch {
                val result = if (chatGifsPresenter.isStillThere(gif)) {
                    gifSender.sendCopy(gif.source, caption, composer.inReplyToEventId, composer.timelineMode)
                } else {
                    Result.failure(GifSendException.MessageGone())
                }
                result
                    .onSuccess {
                        composer.onSent()
                        if ((overlay as? ExpressionOverlay.ChatGifPreview)?.gif == gif) overlay = null
                    }
                    .onFailure {
                        if ((overlay as? ExpressionOverlay.ChatGifPreview)?.gif == gif) overlay = null
                        showError(it, R.string.gua_gif_send_failed) { sendChatGif(gif, caption) }
                    }
            }
        }

        fun updateEditor(update: (StickerEditorState) -> StickerEditorState) {
            (overlay as? ExpressionOverlay.Editor)?.let { overlay = ExpressionOverlay.Editor(update(it.editor)) }
        }

        val imagePicker = pickerProvider.registerGalleryImagePicker { uri ->
            if (uri == null) return@registerGalleryImagePicker
            coroutineScope.launch {
                val showsNote = !panelStore.hasShownEditorNote()
                overlay = ExpressionOverlay.Editor(
                    StickerEditorState(picture = null, cutOut = null, isCutOutOn = false, text = "", isSaving = false, showsNote = showsNote)
                )
                val picture = editorEngine.load(uri)
                if (picture == null) {
                    overlay = null
                    snackbarDispatcher.post(SnackbarMessage(R.string.gua_stickers_editor_unreadable))
                    return@launch
                }
                updateEditor { it.copy(picture = picture) }
                val cutOut = editorEngine.cutOut(picture)
                updateEditor { it.copy(cutOut = cutOut, isCutOutOn = cutOut != null) }
            }
        }

        fun saveCreatedSticker(frame: EditorFrame, send: Boolean) {
            val editor = (overlay as? ExpressionOverlay.Editor)?.editor ?: return
            val picture = editor.shownPicture ?: return
            if (editor.isSaving) return
            updateEditor { it.copy(isSaving = true) }
            sessionCoroutineScope.launch {
                val result = runCatchingExceptions {
                    val canvas = editorEngine.render(picture, frame, editor.text)
                    val file = editorEngine.encode(canvas, editor.text) ?: error("Nothing to keep in the picture")
                    val image = stickerSender.upload(file).getOrThrow()
                    stickerLibrarySetting.add(image).getOrThrow()
                    image
                }
                result
                    .onSuccess { image ->
                        overlay = null
                        panelStore.setEditorNoteShown()
                        if (send) sendSticker(image)
                    }
                    .onFailure {
                        updateEditor { current -> current.copy(isSaving = false) }
                        showError(it)
                    }
            }
        }

        // Not tied to the screen: an edit can wait for a sync, and its result still matters after leaving the room.
        fun launchLibraryEdit(edit: suspend () -> Result<Unit>) {
            sessionCoroutineScope.launch {
                edit().onFailure {
                    // These sheets stay open after an edit and would cover the message.
                    if (overlay is ExpressionOverlay.TimelineSticker || overlay is ExpressionOverlay.GifPreview) overlay = null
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
            if (gifProvider == null && event.needsGifs()) return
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
                is PanelEvent.SelectGifSource -> {
                    gifSource = event.provider.id
                    coroutineScope.launch { panelStore.setLastGifSource(event.provider.id) }
                }
                is PanelEvent.BrowseGifs -> {
                    gifSearch.clearText()
                    isBrowsingChats = event.browse == GifBrowse.FromChats
                    if (!isBrowsingChats) providerBrowse = event.browse
                }
                PanelEvent.LoadMoreGifs -> loadMoreGifs()
                PanelEvent.RetryGifs -> gifReload++
                is PanelEvent.OpenGif -> overlay = ExpressionOverlay.GifPreview(event.item, isSending = false)
                is PanelEvent.ToggleGifFavourite -> {
                    val (id, provider) = event.item.favourite
                    val isFavourite = event.item.favourite in gifLibrary.favourites
                    launchLibraryEdit {
                        if (isFavourite) {
                            gifLibrarySetting.unfavourite(id, provider)
                        } else {
                            gifLibrarySetting.favourite(id, provider)
                        }
                    }
                }
                is PanelEvent.SendGif -> sendGif(event.item, event.caption)
                is PanelEvent.OpenChatGif -> overlay = ExpressionOverlay.ChatGifPreview(event.gif, isSending = false)
                is PanelEvent.ShowChatGifActions -> overlay = ExpressionOverlay.ChatGifActions(event.gif)
                is PanelEvent.SendChatGif -> sendChatGif(event.gif, event.caption)
                is PanelEvent.HideGifsFromChat -> {
                    overlay = null
                    chatGifsState.eventSink(ChatGifsEvent.HideChat(event.roomId))
                }
                PanelEvent.RequestClearChatGifs -> overlay = ExpressionOverlay.ConfirmClearChatGifs
                PanelEvent.ConfirmClearChatGifs -> {
                    overlay = null
                    chatGifsState.eventSink(ChatGifsEvent.Clear)
                }
                PanelEvent.CreateSticker -> imagePicker.launch()
                is PanelEvent.SetCutOut -> updateEditor { it.copy(isCutOutOn = event.isOn && it.cutOut != null) }
                is PanelEvent.UpdateStickerText -> updateEditor { it.copy(text = EditorGeometry.limitText(event.text)) }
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
                    gifProviders.preload()
                }
                ExpressionPanelEvent.Close -> isOpen = false
                is ExpressionPanelEvent.ShowTimelineSticker -> {
                    overlay = ExpressionOverlay.TimelineSticker(event.image, packName = packs.packNameOf(event.image.url))
                    if (!hasOpened) {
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
            gifProviders = availableGifProviders.map { it.description }.toImmutableList(),
            gifProvider = gifProvider?.description,
            stickerSearch = stickerSearch,
            gifSearch = gifSearch,
            emojiPickerState = emojiPickerState,
            stickerSections = if (isEnabled) sections else persistentListOf(),
            sendingStickerUrls = sendingStickerUrls.toImmutableSet(),
            favouriteStickerUrls = library.favourites.map { it.url }.toImmutableSet(),
            savedStickerUrls = library.stickers.map { it.image.url }.toImmutableSet(),
            gifCategories = gifCategories,
            gifBrowse = gifBrowse,
            gifContent = gifContent,
            chatGifs = chatGifsState,
            favouriteGifs = gifLibrary.favourites.toImmutableSet(),
            overlay = overlay,
            panelSink = ::handlePanelEvent,
            eventSink = ::handleEvent,
        )
    }

    private fun List<StickerPack>.packNameOf(url: String): String? = firstOrNull { pack -> pack.stickers.any { it.image.url == url } }?.displayName

    private fun PanelEvent.needsGifs(): Boolean = when (this) {
        is PanelEvent.SelectTab -> tab == ExpressionTab.Gif
        is PanelEvent.SelectGifSource,
        is PanelEvent.BrowseGifs,
        PanelEvent.LoadMoreGifs,
        PanelEvent.RetryGifs,
        is PanelEvent.OpenGif,
        is PanelEvent.ToggleGifFavourite,
        is PanelEvent.SendGif,
        is PanelEvent.OpenChatGif,
        is PanelEvent.ShowChatGifActions,
        is PanelEvent.SendChatGif,
        is PanelEvent.HideGifsFromChat,
        PanelEvent.RequestClearChatGifs,
        PanelEvent.ConfirmClearChatGifs -> true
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
