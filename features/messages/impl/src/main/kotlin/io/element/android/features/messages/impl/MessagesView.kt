/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.expressions.api.panel.ExpressionPanelEvent
import io.element.android.features.expressions.api.panel.ExpressionPanelRenderer
import io.element.android.features.expressions.api.panel.ExpressionPanelState
import io.element.android.features.expressions.api.panel.KeyboardContent
import io.element.android.features.expressions.api.panel.NoOpExpressionPanelRenderer
import io.element.android.features.location.api.LiveLocationSharingBanner
import io.element.android.features.messages.api.timeline.voicemessages.composer.VoiceMessageComposerEvent
import io.element.android.features.messages.impl.actionlist.ActionListEvent
import io.element.android.features.messages.impl.actionlist.ActionListView
import io.element.android.features.messages.impl.actionlist.model.TimelineItemAction
import io.element.android.features.messages.impl.chatbackground.liveWallpaperCues
import io.element.android.features.messages.impl.crypto.identity.IdentityChangeStateView
import io.element.android.features.messages.impl.link.LinkEvent
import io.element.android.features.messages.impl.link.LinkView
import io.element.android.features.messages.impl.messagecomposer.AttachmentsBottomSheet
import io.element.android.features.messages.impl.messagecomposer.DisabledComposerView
import io.element.android.features.messages.impl.messagecomposer.MessageComposerEvent
import io.element.android.features.messages.impl.messagecomposer.MessageComposerView
import io.element.android.features.messages.impl.messagecomposer.suggestions.SuggestionsPickerView
import io.element.android.features.messages.impl.messagemenu.MessageMenuEvent
import io.element.android.features.messages.impl.messagemenu.MessageMenuGesture
import io.element.android.features.messages.impl.messagemenu.MessageMenuHost
import io.element.android.features.messages.impl.messagemenu.MessageMenuOverlay
import io.element.android.features.messages.impl.messagemenu.MessageMenuState
import io.element.android.features.messages.impl.messagemenu.MessageTextSelectionSheet
import io.element.android.features.messages.impl.messagemenu.messageMenuBackdrop
import io.element.android.features.messages.impl.messagemenu.rememberMessageMenuController
import io.element.android.features.messages.impl.pinned.banner.PinnedMessagesBannerState
import io.element.android.features.messages.impl.pinned.banner.PinnedMessagesBannerView
import io.element.android.features.messages.impl.pinned.banner.PinnedMessagesBannerViewDefaults
import io.element.android.features.messages.impl.timeline.FOCUS_ON_PINNED_EVENT_DEBOUNCE_DURATION_IN_MILLIS
import io.element.android.features.messages.impl.timeline.SelectionAction
import io.element.android.features.messages.impl.timeline.SelectionState
import io.element.android.features.messages.impl.timeline.TimelineEvent
import io.element.android.features.messages.impl.timeline.TimelineView
import io.element.android.features.messages.impl.timeline.aGroupedEvents
import io.element.android.features.messages.impl.timeline.aTimelineItemDaySeparator
import io.element.android.features.messages.impl.timeline.aTimelineItemEvent
import io.element.android.features.messages.impl.timeline.aTimelineItemList
import io.element.android.features.messages.impl.timeline.aTimelineState
import io.element.android.features.messages.impl.timeline.canApplyTo
import io.element.android.features.messages.impl.timeline.components.CallMenuItem
import io.element.android.features.messages.impl.timeline.components.customreaction.CustomReactionEvent
import io.element.android.features.messages.impl.timeline.components.reactionsummary.ReactionSummaryEvent
import io.element.android.features.messages.impl.timeline.components.reactionsummary.ReactionSummaryView
import io.element.android.features.messages.impl.timeline.components.receipt.bottomsheet.ReadReceiptBottomSheet
import io.element.android.features.messages.impl.timeline.components.receipt.bottomsheet.ReadReceiptBottomSheetEvent
import io.element.android.features.messages.impl.timeline.isSelectionModeActive
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.TimelineItemGroupPosition
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemStickerContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemStateEventContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemTextContent
import io.element.android.features.messages.impl.timeline.protection.TimelineProtectionEvent
import io.element.android.features.messages.impl.timeline.selectedCount
import io.element.android.features.messages.impl.timeline.sendfailure.SendFailureDialogView
import io.element.android.features.messages.impl.topbars.MessagesViewTopBar
import io.element.android.features.messages.impl.topbars.SelectionModeTopBar
import io.element.android.features.messages.impl.topbars.ThreadTopBar
import io.element.android.features.messages.impl.voicemessages.composer.VoiceMessagePermissionRationaleDialog
import io.element.android.features.messages.impl.voicemessages.composer.VoiceMessageSendingFailedDialog
import io.element.android.features.roomcall.api.RoomCallState
import io.element.android.features.servicecards.api.sheet.LocalServiceCardSheetSink
import io.element.android.libraries.androidutils.ui.hideKeyboard
import io.element.android.libraries.androidutils.ui.showKeyboard
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.designsystem.atomic.molecules.ComposerAlertMolecule
import io.element.android.libraries.designsystem.chatbackground.LocalChatBackgroundActive
import io.element.android.libraries.designsystem.chatbackground.LocalOutgoingBubbleColor
import io.element.android.libraries.designsystem.components.ExpandableBottomSheetLayout
import io.element.android.libraries.designsystem.components.ExpandableBottomSheetLayoutState
import io.element.android.libraries.designsystem.components.dialogs.ConfirmationDialog
import io.element.android.libraries.designsystem.components.dialogs.TextFieldDialog
import io.element.android.libraries.designsystem.components.rememberExpandableBottomSheetLayoutState
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.text.toAnnotatedString
import io.element.android.libraries.designsystem.text.toDp
import io.element.android.libraries.designsystem.theme.components.BottomSheetDragHandle
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.utils.HideKeyboardWhenDisposed
import io.element.android.libraries.designsystem.utils.KeepScreenOn
import io.element.android.libraries.designsystem.utils.OnLifecycleEvent
import io.element.android.libraries.designsystem.utils.scaffoldScrollableContentInsets
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarHost
import io.element.android.libraries.designsystem.utils.snackbar.rememberSnackbarHostState
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.encryption.identity.IdentityState
import io.element.android.libraries.matrix.api.room.tombstone.SuccessorRoom
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.api.timeline.item.event.LocalEventSendState
import io.element.android.libraries.matrix.api.user.MatrixUser
import io.element.android.libraries.matrix.ui.chatbackground.ChatBackgroundCanvas
import io.element.android.libraries.matrix.ui.chatbackground.LiveWallpaperVisibleArea
import io.element.android.libraries.matrix.ui.chatbackground.isShowingBackground
import io.element.android.libraries.matrix.ui.chatbackground.liveWallpaperChatArea
import io.element.android.libraries.matrix.ui.chatbackground.outgoingBubbleColorOrNull
import io.element.android.libraries.matrix.ui.chatbackground.rememberChatBackgroundTransition
import io.element.android.libraries.matrix.ui.chatbackground.rememberLiveWallpaperVisibleArea
import io.element.android.libraries.matrix.ui.media.contentvalidation.ContentValidationValue
import io.element.android.libraries.matrix.ui.media.contentvalidation.LocalEventContentValidationState
import io.element.android.libraries.textcomposer.model.TextEditorState
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.libraries.ui.utils.a11y.isTalkbackActive
import io.element.android.wysiwyg.link.Link
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun MessagesView(
    state: MessagesState,
    onBackClick: () -> Unit,
    onRoomDetailsClick: () -> Unit,
    onEventContentClick: (isLive: Boolean, event: TimelineItem.Event) -> Boolean,
    onGalleryEventItemClick: (isLive: Boolean, event: TimelineItem.Event, index: Int) -> Boolean,
    onUserDataClick: (UserId) -> Unit,
    onLinkClick: (String, Boolean) -> Unit,
    onSendLocationClick: () -> Unit,
    onCreatePollClick: () -> Unit,
    onJoinCallClick: (isAudioCall: Boolean) -> Unit,
    onViewAllPinnedMessagesClick: () -> Unit,
    onThreadsListClick: () -> Unit,
    knockRequestsBannerView: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    forceJumpToBottomVisibility: Boolean = false,
    expressionPanelRenderer: ExpressionPanelRenderer = NoOpExpressionPanelRenderer,
    customReactionBottomSheet: @Composable () -> Unit,
) {
    val eventContentValidationState = LocalEventContentValidationState.current

    OnLifecycleEvent { _, event ->
        state.voiceMessageComposerState.eventSink(VoiceMessageComposerEvent.LifecycleEvent(event))
    }

    KeepScreenOn(state.voiceMessageComposerState.keepScreenOn)

    HideKeyboardWhenDisposed()

    val snackbarHostState = rememberSnackbarHostState(snackbarMessage = state.snackbarMessage)

    var maxComposerHeightPx by remember { mutableIntStateOf(120) }
    var layoutHeightPx by remember { mutableIntStateOf(0) }
    var heightAbovePanelPx by remember { mutableIntStateOf(0) }

    // This is needed because the composer is inside an AndroidView that can't be affected by the FocusManager in Compose
    val localView = LocalView.current

    fun hidingKeyboard(block: () -> Unit) {
        localView.hideKeyboard()
        block()
    }

    val isTalkbackActive = isTalkbackActive()
    val messageMenuController = rememberMessageMenuController()
    val focusManager = LocalFocusManager.current

    val expressionPanelState = state.expressionPanelState
    val keyboardHeight = rememberLastKeyboardHeight()
    val expressionCoroutineScope = rememberCoroutineScope()
    val imeInsets = WindowInsets.ime
    val imeDensity = LocalDensity.current
    BackHandler(enabled = expressionPanelState.isOpen) {
        expressionPanelState.eventSink(ExpressionPanelEvent.Close)
    }
    CloseExpressionPanelWhenTyping(expressionPanelState, state.composerState.textEditorState)

    fun toggleExpressionPanel() {
        if (expressionPanelState.isOpen) {
            expressionPanelState.eventSink(ExpressionPanelEvent.Close)
            expressionCoroutineScope.launch { state.composerState.textEditorState.requestFocus() }
            localView.showKeyboard()
        } else {
            localView.hideKeyboard()
            expressionCoroutineScope.launch {
                // Opened over a keyboard still sliding away, the panel would squeeze out the top bar and the chat until it is gone.
                // A keyboard that turns back means the user went back to typing; one that never moves (a toolbar strip) times out.
                var lowest = Int.MAX_VALUE
                var isKeyboardReturning = false
                withTimeoutOrNull(KEYBOARD_HIDE_TIMEOUT) {
                    snapshotFlow { imeInsets.getBottom(imeDensity) }.first { bottom ->
                        isKeyboardReturning = bottom > lowest
                        lowest = minOf(lowest, bottom)
                        bottom == 0 || isKeyboardReturning
                    }
                }
                if (!isKeyboardReturning) expressionPanelState.eventSink(ExpressionPanelEvent.Open)
            }
        }
    }

    // Entering selection mode collapses the composer, so dismiss the keyboard too. hideKeyboard
    // triggers the IME hide animation, keeping it in sync with the composer collapse.
    LaunchedEffect(state.timelineState.isSelectionModeActive) {
        if (state.timelineState.isSelectionModeActive) {
            localView.hideKeyboard()
        }
    }

    BackHandler(enabled = state.timelineState.isSelectionModeActive) {
        state.timelineState.eventSink(TimelineEvent.ExitSelectionMode)
    }

    fun onContentClick(event: TimelineItem.Event) {
        Timber.v("onMessageClick= ${event.id}")
        val eventId = event.eventId
        if (eventId != null && eventContentValidationState[eventId].getCurrentOverallState() != ContentValidationValue.Valid) return

        // With TalkBack on, the row takes the click and not the Show button that covers a hidden sticker.
        if (event.content is TimelineItemStickerContent && state.timelineProtectionState.hideMediaContent(eventId, event.isMine)) {
            state.timelineProtectionState.eventSink(TimelineProtectionEvent.ShowContent(eventId))
            return
        }

        val sticker = (event.content as? TimelineItemStickerContent)?.toStickerImage()
        if (expressionPanelState.isEnabled && sticker != null) {
            localView.hideKeyboard()
            expressionPanelState.eventSink(ExpressionPanelEvent.ShowTimelineSticker(sticker))
            return
        }

        val hideKeyboard = onEventContentClick(state.timelineState.isLive, event)
        if (hideKeyboard) {
            localView.hideKeyboard()
        }
    }

    fun showActionSheet(event: TimelineItem.Event) {
        state.actionListState.eventSink(
            ActionListEvent.ComputeForMessage(
                event = event,
                userEventPermissions = state.userEventPermissions,
                isContentHidden = state.timelineProtectionState.hideMediaContent(event.eventId, event.isMine),
            )
        )
    }

    fun showMessageMenu(event: TimelineItem.Event, gesture: MessageMenuGesture) {
        focusManager.clearFocus(force = true)
        val isContentHidden = state.timelineProtectionState.hideMediaContent(event.eventId, event.isMine)
        state.messageMenuState.eventSink(MessageMenuEvent.Show(event, gesture, state.userEventPermissions, isContentHidden))
    }

    fun onMessageLongClick(event: TimelineItem.Event) {
        Timber.v("OnMessageLongClicked= ${event.id}")
        hidingKeyboard {
            val opensActionSheet = isTalkbackActive ||
                messageMenuController.isKeyboardGesture(event.id) ||
                event.localSendState is LocalEventSendState.Failed.VerifiedUser ||
                !messageMenuController.hasBubble(event.id)
            if (opensActionSheet) {
                showActionSheet(event)
            } else {
                showMessageMenu(event, MessageMenuGesture.LongPress)
            }
        }
    }

    fun onMessageKeyboardMenu(event: TimelineItem.Event) {
        hidingKeyboard { showActionSheet(event) }
    }

    fun onMessageDoubleTap(event: TimelineItem.Event) {
        if (messageMenuController.isKeyboardGesture(event.id)) return
        hidingKeyboard { showMessageMenu(event, MessageMenuGesture.DoubleTap) }
    }

    SideEffect {
        messageMenuController.onDoubleTap = ::onMessageDoubleTap
        messageMenuController.onKeyboardMenu = ::onMessageKeyboardMenu
    }

    fun onActionSelected(action: TimelineItemAction, event: TimelineItem.Event) {
        state.eventSink(MessagesEvent.HandleAction(action, event))
    }

    fun onEmojiReactionClick(emoji: String, event: TimelineItem.Event) {
        state.eventSink(MessagesEvent.ToggleReaction(emoji, event.eventOrTransactionId))
    }

    fun onEmojiReactionLongClick(emoji: String, event: TimelineItem.Event) {
        if (event.eventId == null) return
        state.reactionSummaryState.eventSink(ReactionSummaryEvent.ShowReactionSummary(event.eventId, event.reactionsState.reactions, emoji))
    }

    fun onMoreReactionsClick(event: TimelineItem.Event) {
        state.customReactionState.eventSink(CustomReactionEvent.ShowCustomReactionSheet(event))
    }

    var endPollConfirmingEvent: TimelineItem.Event? by remember { mutableStateOf(null) }

    val expandableState = rememberExpandableBottomSheetLayoutState()
    val chatBackgroundTransition = rememberChatBackgroundTransition(state.chatTheme.background)
    val isShowingChatBackground = chatBackgroundTransition.isShowingBackground
    var topBarHeight by remember { mutableStateOf(0.dp) }
    val chatArea = rememberLiveWallpaperVisibleArea()
    val isChatHidden by rememberIsLowerThan(chatArea, height = 4.dp)
    val isChatTooLowForSnackbar by rememberIsLowerThan(chatArea, height = SNACKBAR_MIN_CHAT_HEIGHT)
    // GUA FORK: an expanded or searching panel leaves the chat no height, and the snackbar at its bottom would not show.
    val showsSnackbarOverPanel = expressionPanelState.isOpen && isChatTooLowForSnackbar
    MessageMenuHost(
        controller = messageMenuController,
        modifier = modifier,
        overlay = {
            MessageMenuOverlay(
                state = state.messageMenuState,
                controller = messageMenuController,
                onReactionClick = ::onEmojiReactionClick,
                onAddReactionClick = ::onMoreReactionsClick,
                onActionClick = { action, event ->
                    if (action == TimelineItemAction.EndPoll) {
                        endPollConfirmingEvent = event
                    } else {
                        onActionSelected(action, event)
                    }
                },
                onSelectClick = { event -> state.messageMenuState.eventSink(MessageMenuEvent.SelectText(event)) },
            )
        },
    ) {
        if (isShowingChatBackground) {
            // Outside the keyboard padding, so opening the keyboard neither resizes nor moves the background.
            ChatBackgroundCanvas(
                transition = chatBackgroundTransition,
                modifier = Modifier
                    .fillMaxSize()
                    .messageMenuBackdrop(messageMenuController, isMenuShown = state.messageMenuState.target is MessageMenuState.Target.Shown)
                    .systemBarsPadding()
                    .padding(top = topBarHeight),
                live = state.liveWallpaperCues(isChatHidden = isChatHidden),
            )
        }
        ExpandableBottomSheetLayout(
            modifier = Modifier
                .fillMaxSize()
                .messageMenuBackdrop(messageMenuController, isMenuShown = state.messageMenuState.target is MessageMenuState.Target.Shown)
                .imePadding()
                .systemBarsPadding()
                .onSizeChanged { size ->
                    // Let the composer takes at max half of the available height.
                    // The value will be different if the soft keyboard is displayed
                    // or not.
                    maxComposerHeightPx = (size.height * 0.5f).toInt()
                    layoutHeightPx = size.height
                },
            content = {
                Scaffold(
                    contentWindowInsets = scaffoldScrollableContentInsets,
                    containerColor = if (isShowingChatBackground) Color.Transparent else ElementTheme.colors.bgCanvasDefault,
                    topBar = {
                        when {
                            state.timelineState.isSelectionModeActive -> {
                                val selection = state.timelineState.selectionState as SelectionState.Active
                                SelectionModeTopBar(
                                    selectedCount = state.timelineState.selectedCount,
                                    action = selection.action,
                                    onCancelClick = {
                                        state.timelineState.eventSink(TimelineEvent.ExitSelectionMode)
                                    },
                                    onConfirmClick = {
                                        state.eventSink(MessagesEvent.ConfirmSelectionAction)
                                    },
                                )
                            }
                            state.timelineState.timelineMode is Timeline.Mode.Thread -> {
                                ThreadTopBar(
                                    roomName = state.roomName,
                                    roomAvatarData = state.roomAvatar,
                                    heroes = state.heroes,
                                    isTombstoned = state.isTombstoned,
                                    onBackClick = onBackClick,
                                )
                            }
                            else -> {
                                MessagesViewTopBar(
                                    roomName = state.roomName,
                                    roomAvatar = state.roomAvatar,
                                    isTombstoned = state.isTombstoned,
                                    heroes = state.heroes,
                                    dmUserIdentityState = state.dmUserVerificationState,
                                    sharedHistoryIcon = state.topBarSharedHistoryIcon,
                                    dmUserStatus = state.dmUserStatus,
                                    onBackClick = { hidingKeyboard { onBackClick() } },
                                    onRoomDetailsClick = { hidingKeyboard { onRoomDetailsClick() } },
                                    menuActions = {
                                        MessagesMenuActions(
                                            displayThreads = state.timelineState.timelineMode !is Timeline.Mode.Thread && state.threads.hasThreads,
                                            roomCallState = state.roomCallState,
                                            onJoinCallClick = onJoinCallClick,
                                            onThreadsListClick = onThreadsListClick
                                        )
                                    }
                                )
                            }
                        }
                    },
                    content = { padding ->
                        val contentTop = padding.calculateTopPadding()
                        SideEffect { topBarHeight = contentTop }
                        Box(
                            modifier = Modifier
                                .padding(padding)
                                .consumeWindowInsets(padding)
                                .liveWallpaperChatArea(chatArea)
                        ) {
                            MessagesViewContent(
                                state = state,
                                onContentClick = ::onContentClick,
                                onGalleryItemClick = { event, index ->
                                    val hideKeyboard = onGalleryEventItemClick(
                                        state.timelineState.isLive,
                                        event,
                                        index,
                                    )
                                    if (hideKeyboard) {
                                        localView.hideKeyboard()
                                    }
                                },
                                onMessageLongClick = ::onMessageLongClick,
                                onUserDataClick = {
                                    hidingKeyboard {
                                        state.eventSink(MessagesEvent.OnUserClicked(it))
                                    }
                                },
                                onLinkClick = { link, customTab ->
                                    if (customTab) {
                                        onLinkClick(link.url, true)
                                        // Do not check those links, they are internal link only
                                    } else {
                                        state.linkState.eventSink(LinkEvent.OnLinkClick(link))
                                    }
                                },
                                onReactionClick = ::onEmojiReactionClick,
                                onReactionLongClick = ::onEmojiReactionLongClick,
                                onMoreReactionsClick = ::onMoreReactionsClick,
                                onReadReceiptClick = { event ->
                                    state.readReceiptBottomSheetState.eventSink(ReadReceiptBottomSheetEvent.EventSelected(event))
                                },
                                onSendLocationClick = onSendLocationClick,
                                onCreatePollClick = onCreatePollClick,
                                onSwipeToReply = { targetEvent ->
                                    state.eventSink(MessagesEvent.HandleAction(TimelineItemAction.Reply, targetEvent))
                                },
                                onJoinCallClick = onJoinCallClick,
                                forceJumpToBottomVisibility = forceJumpToBottomVisibility,
                                onViewAllPinnedMessagesClick = onViewAllPinnedMessagesClick,
                                knockRequestsBannerView = knockRequestsBannerView,
                            )

                            SuggestionsPickerView(
                                modifier = Modifier
                                    .shadow(10.dp)
                                    .background(ElementTheme.colors.bgCanvasDefault)
                                    .align(Alignment.BottomStart)
                                    .heightIn(max = 230.dp),
                                roomId = state.roomId,
                                roomName = state.roomName,
                                roomAvatarData = state.roomAvatar,
                                suggestions = state.composerState.suggestions,
                                onSelectSuggestion = {
                                    state.composerState.eventSink(MessageComposerEvent.InsertSuggestion(it))
                                }
                            )
                        }
                    },
                    snackbarHost = {
                        if (!showsSnackbarOverPanel) {
                            SnackbarHost(
                                snackbarHostState,
                                modifier = Modifier.navigationBarsPadding()
                            )
                        }
                    },
                )
            },
            bottomSheetContent = {
                MessagesViewComposerBottomSheetContents(
                    state = state,
                    expressionPanelRenderer = expressionPanelRenderer,
                    keyboardHeight = keyboardHeight,
                    maxComposerHeightWithPanel = (maxComposerHeightPx / 2).toDp(),
                    onToggleExpressionPanel = ::toggleExpressionPanel,
                    onHeightAbovePanelChange = { heightAbovePanelPx = it },
                    onLinkClick = { url, customTab -> onLinkClick(url, customTab) },
                    onRoomSuccessorClick = { roomId ->
                        state.timelineState.eventSink(TimelineEvent.NavigateToPredecessorOrSuccessorRoom(roomId = roomId))
                    },
                )
            },
            sheetDragHandle = @Composable { toggleAction ->
                // GUA FORK: the open expression panel takes the room an expanded formatting composer would.
                if (state.composerState.showTextFormatting && !expressionPanelState.isOpen) {
                    val expandA11yLabel = stringResource(CommonStrings.a11y_expand_message_text_field)
                    val collapseA11yLabel = stringResource(CommonStrings.a11y_collapse_message_text_field)
                    BottomSheetDragHandle(
                        modifier = Modifier.semantics {
                            role = Role.Button
                            // Accessibility action to toggle the bottom sheet state
                            val label = when (expandableState.position) {
                                ExpandableBottomSheetLayoutState.Position.COLLAPSED, ExpandableBottomSheetLayoutState.Position.DRAGGING -> expandA11yLabel
                                ExpandableBottomSheetLayoutState.Position.EXPANDED -> collapseA11yLabel
                            }
                            onClick(label) {
                                toggleAction()
                                true
                            }
                        }
                    )
                } else {
                    LaunchedEffect(Unit) {
                        // Ensure that the bottom sheet is collapsed
                        if (expandableState.position == ExpandableBottomSheetLayoutState.Position.EXPANDED) {
                            toggleAction()
                        }
                    }
                }
            },
            isSwipeGestureEnabled = state.composerState.showTextFormatting && !expressionPanelState.isOpen,
            state = expandableState,
            sheetShape = if (state.composerState.showTextFormatting || state.composerState.suggestions.isNotEmpty()) {
                MaterialTheme.shapes.large
            } else {
                RectangleShape
            },
            maxBottomSheetContentHeight = (if (expressionPanelState.isOpen) layoutHeightPx else maxComposerHeightPx).toDp(),
            minContentHeight = if (expressionPanelState.isOpen) {
                topBarHeightWithPanel(
                    layoutHeight = layoutHeightPx.toDp(),
                    heightAbovePanel = heightAbovePanelPx.toDp(),
                    keyboardHeight = imeInsets.getBottom(imeDensity).toDp(),
                )
            } else {
                0.dp
            },
            // The composer has no background of its own and would show the chat background through it.
            backgroundColor = if (isShowingChatBackground) ElementTheme.colors.bgCanvasDefault else Color.Transparent,
        )
        if (showsSnackbarOverPanel) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .systemBarsPadding(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                SnackbarHost(snackbarHostState)
            }
        }
    }

    if (endPollConfirmingEvent != null) {
        ConfirmationDialog(
            content = stringResource(id = CommonStrings.common_poll_end_confirmation),
            onSubmitClick = {
                endPollConfirmingEvent?.let { event ->
                    onActionSelected(TimelineItemAction.EndPoll, event)
                }
                endPollConfirmingEvent = null
            },
            onDismiss = { endPollConfirmingEvent = null },
        )
    }

    ActionListView(
        state = state.actionListState,
        onSelectAction = { action: TimelineItemAction, event: TimelineItem.Event ->
            if (action == TimelineItemAction.EndPoll) {
                endPollConfirmingEvent = event
            } else {
                onActionSelected(action, event)
            }
        },
        onCustomReactionClick = { event ->
            state.customReactionState.eventSink(CustomReactionEvent.ShowCustomReactionSheet(event))
        },
        onEmojiReactionClick = ::onEmojiReactionClick,
        onVerifiedUserSendFailureClick = { event ->
            state.timelineState.eventSink(TimelineEvent.ComputeVerifiedUserSendFailure(event))
        },
    )

    customReactionBottomSheet()

    expressionPanelRenderer.Overlays(expressionPanelState)

    MessageTextSelectionSheet(
        text = state.messageMenuState.selectableText,
        onDismiss = { state.messageMenuState.eventSink(MessageMenuEvent.DismissTextSelection) },
    )

    ReactionSummaryView(state = state.reactionSummaryState)
    ReadReceiptBottomSheet(
        state = state.readReceiptBottomSheetState,
        onUserDataClick = onUserDataClick,
    )
    ReinviteDialog(state = state)
    LinkView(
        onLinkValid = { link ->
            onLinkClick(link.url, false)
        },
        state = state.linkState,
    )

    SendFailureDialogView(
        sendFailureDialogState = state.timelineState.sendFailureDialogState,
        onDismiss = {
            state.timelineState.eventSink(TimelineEvent.HideSendFailureDialog)
        },
        onRetry = { event ->
            state.eventSink(
                MessagesEvent.HandleAction(
                    action = TimelineItemAction.RetrySending,
                    event = event,
                )
            )
            state.timelineState.eventSink(TimelineEvent.HideSendFailureDialog)
        },
        onRemoveMessage = { event ->
            state.eventSink(
                MessagesEvent.HandleAction(
                    action = TimelineItemAction.AbortSending,
                    event = event,
                )
            )
            state.timelineState.eventSink(TimelineEvent.HideSendFailureDialog)
        },
    )

    if (state.redactEventAction is MessagesState.ConfirmingRedaction) {
        TextFieldDialog(
            title = stringResource(R.string.screen_room_confirm_removal_title),
            placeholder = stringResource(R.string.screen_room_confirm_removal_reason_placeholder),
            supportingText = stringResource(R.string.screen_room_confirm_removal_reason_supporting_text),
            value = null,
            submitText = stringResource(CommonStrings.action_remove),
            destructiveSubmit = true,
            onSubmit = { reason -> state.eventSink(MessagesEvent.ConfirmRedact(reason)) },
            onDismissRequest = { state.eventSink(MessagesEvent.CancelRedact) },
        )
    }
}

@Composable
internal fun RowScope.MessagesMenuActions(
    displayThreads: Boolean,
    roomCallState: RoomCallState,
    onJoinCallClick: (isAudioCall: Boolean) -> Unit,
    onThreadsListClick: () -> Unit,
) {
    if (displayThreads) {
        Icon(
            modifier = Modifier.clickable(enabled = true, onClick = onThreadsListClick),
            imageVector = CompoundIcons.ThreadsSolid(),
            contentDescription = stringResource(CommonStrings.common_threads),
        )
        Spacer(Modifier.width(8.dp))
    }
    CallMenuItem(
        roomCallState = roomCallState,
        onJoinCallClick = onJoinCallClick,
    )
    Spacer(Modifier.width(8.dp))
}

@Composable
private fun ReinviteDialog(state: MessagesState) {
    if (state.showReinvitePrompt) {
        ConfirmationDialog(
            title = stringResource(id = R.string.screen_room_invite_again_alert_title),
            content = stringResource(id = R.string.screen_room_invite_again_alert_message),
            cancelText = stringResource(id = CommonStrings.action_cancel),
            submitText = stringResource(id = CommonStrings.action_invite),
            onSubmitClick = { state.eventSink(MessagesEvent.InviteDialogDismissed(InviteDialogAction.Invite)) },
            onDismiss = { state.eventSink(MessagesEvent.InviteDialogDismissed(InviteDialogAction.Cancel)) }
        )
    }
}

@Composable
private fun MessagesViewContent(
    state: MessagesState,
    onContentClick: (TimelineItem.Event) -> Unit,
    onUserDataClick: (MatrixUser) -> Unit,
    onLinkClick: (Link, Boolean) -> Unit,
    onReactionClick: (key: String, TimelineItem.Event) -> Unit,
    onReactionLongClick: (key: String, TimelineItem.Event) -> Unit,
    onMoreReactionsClick: (TimelineItem.Event) -> Unit,
    onReadReceiptClick: (TimelineItem.Event) -> Unit,
    onMessageLongClick: (TimelineItem.Event) -> Unit,
    onGalleryItemClick: ((TimelineItem.Event, Int) -> Unit),
    onSendLocationClick: () -> Unit,
    onCreatePollClick: () -> Unit,
    onViewAllPinnedMessagesClick: () -> Unit,
    onJoinCallClick: (isAudioCall: Boolean) -> Unit,
    forceJumpToBottomVisibility: Boolean,
    onSwipeToReply: (TimelineItem.Event) -> Unit,
    modifier: Modifier = Modifier,
    knockRequestsBannerView: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        AttachmentsBottomSheet(
            state = state.composerState,
            onSendLocationClick = onSendLocationClick,
            onCreatePollClick = onCreatePollClick,
            enableTextFormatting = state.enableTextFormatting,
        )

        if (state.voiceMessageComposerState.showPermissionRationaleDialog) {
            VoiceMessagePermissionRationaleDialog(
                onContinue = {
                    state.voiceMessageComposerState.eventSink(VoiceMessageComposerEvent.AcceptPermissionRationale)
                },
                onDismiss = {
                    state.voiceMessageComposerState.eventSink(VoiceMessageComposerEvent.DismissPermissionsRationale)
                },
                appName = state.appName
            )
        }
        if (state.voiceMessageComposerState.showSendFailureDialog) {
            VoiceMessageSendingFailedDialog(
                onDismiss = { state.voiceMessageComposerState.eventSink(VoiceMessageComposerEvent.DismissSendFailureDialog) },
            )
        }

        Box {
            val scrollBehavior = PinnedMessagesBannerViewDefaults.rememberScrollBehavior(
                pinnedMessagesCount = (state.pinnedMessagesBannerState as? PinnedMessagesBannerState.Visible)?.pinnedMessagesCount() ?: 0,
            )
            val density = LocalDensity.current
            // Combined height of the banners overlaid above the timeline. Drives the floating
            // date badge offset so the badge sits below whichever banners are currently showing.
            var topBannersHeightDp by remember { mutableStateOf(0.dp) }

            CompositionLocalProvider(
                LocalChatBackgroundActive provides (state.chatTheme.background != ChatBackground.None),
                LocalOutgoingBubbleColor provides state.chatTheme.outgoingBubbleColorOrNull(),
                LocalServiceCardSheetSink provides state.serviceCardSheetState.eventSink,
            ) {
                TimelineView(
                    state = state.timelineState,
                    timelineProtectionState = state.timelineProtectionState,
                    onUserDataClick = onUserDataClick,
                    onLinkClick = { link -> onLinkClick(link, false) },
                    onContentClick = onContentClick,
                    onGalleryItemClick = onGalleryItemClick,
                    onMessageLongClick = onMessageLongClick,
                    onSwipeToReply = onSwipeToReply,
                    onReactionClick = onReactionClick,
                    onReactionLongClick = onReactionLongClick,
                    onMoreReactionsClick = onMoreReactionsClick,
                    onReadReceiptClick = onReadReceiptClick,
                    onJoinCallClick = onJoinCallClick,
                    forceJumpToBottomVisibility = forceJumpToBottomVisibility,
                    nestedScrollConnection = scrollBehavior.nestedScrollConnection,
                    floatingDateTopOffset = topBannersHeightDp,
                )
            }

            if (state.timelineState.timelineMode !is Timeline.Mode.Thread) {
                Column(
                    modifier = Modifier.onSizeChanged { topBannersHeightDp = with(density) { it.height.toDp() } },
                ) {
                    AnimatedVisibility(
                        visible = state.pinnedMessagesBannerState is PinnedMessagesBannerState.Visible && scrollBehavior.isVisible,
                        enter = expandVertically(),
                        exit = shrinkVertically(),
                    ) {
                        fun focusOnPinnedEvent(eventId: EventId) {
                            state.timelineState.eventSink(
                                TimelineEvent.FocusOnEvent(eventId = eventId, debounce = FOCUS_ON_PINNED_EVENT_DEBOUNCE_DURATION_IN_MILLIS.milliseconds)
                            )
                        }
                        PinnedMessagesBannerView(
                            state = state.pinnedMessagesBannerState,
                            onClick = ::focusOnPinnedEvent,
                            onViewAllClick = onViewAllPinnedMessagesClick,
                        )
                    }
                    if (state.showLiveLocationShareBanner) {
                        LiveLocationSharingBanner(
                            onClick = { state.eventSink(MessagesEvent.ShowLiveLocationShare) },
                            onStopClick = { state.eventSink(MessagesEvent.StopLiveLocationShare) }
                        )
                    }
                }
            }

            knockRequestsBannerView()
        }
    }
}

/** The panel's own search fields and dialogs use the keyboard too, so the panel closes only when the keyboard is open for the message field. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CloseExpressionPanelWhenTyping(expressionPanelState: ExpressionPanelState, textEditorState: TextEditorState) {
    // The message field keeps its focus when the panel opens and while a dialog is in front, so the focus alone does not mean typing.
    val isTyping = WindowInsets.isImeVisible && textEditorState.hasFocus() && LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(isTyping) {
        if (isTyping && expressionPanelState.isOpen) expressionPanelState.eventSink(ExpressionPanelEvent.Close)
    }
}

@Composable
private fun MessagesViewComposerBottomSheetContents(
    state: MessagesState,
    expressionPanelRenderer: ExpressionPanelRenderer,
    keyboardHeight: Dp,
    maxComposerHeightWithPanel: Dp,
    onToggleExpressionPanel: () -> Unit,
    onHeightAbovePanelChange: (Int) -> Unit,
    onRoomSuccessorClick: (RoomId) -> Unit,
    onLinkClick: (String, Boolean) -> Unit,
) {
    val contentPadding = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues()
    when {
        state.successorRoom != null -> {
            SuccessorRoomBanner(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                roomSuccessor = state.successorRoom,
                onRoomSuccessorClick = onRoomSuccessorClick
            )
        }
        state.userEventPermissions.canSendMessage -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding)
            ) {
                // Do not show the identity change if user is composing a Rich message or is seeing suggestion(s).
                if (state.composerState.suggestions.isEmpty() &&
                    state.composerState.textEditorState is TextEditorState.Markdown) {
                    IdentityChangeStateView(
                        state = state.identityChangeState,
                        onLinkClick = onLinkClick,
                    )
                }
                val verificationViolation = state.identityChangeState.roomMemberIdentityStateChanges.firstOrNull {
                    it.identityState == IdentityState.VerificationViolation
                }
                if (verificationViolation != null) {
                    DisabledComposerView(modifier = Modifier.fillMaxWidth())
                } else {
                    val expressionPanelState = state.expressionPanelState
                    MessageComposerView(
                        state = state.composerState,
                        voiceMessageState = state.voiceMessageComposerState,
                        // GUA FORK: the composer fills any height the sheet gives it, which would leave the open panel below it none.
                        // A long draft scrolls inside the cap instead.
                        modifier = if (expressionPanelState.isOpen) {
                            Modifier.fillMaxWidth().heightIn(max = maxComposerHeightWithPanel).height(IntrinsicSize.Min)
                        } else {
                            Modifier.fillMaxWidth()
                        },
                        expressionButton = if (expressionPanelState.isEnabled) {
                            { expressionPanelRenderer.ToggleButton(expressionPanelState, onToggleExpressionPanel) }
                        } else {
                            null
                        },
                        onReceiveContent = if (expressionPanelState.isEnabled) {
                            { content ->
                                expressionPanelState.eventSink(
                                    ExpressionPanelEvent.ReceiveKeyboardContent(
                                        content = KeyboardContent(content.uri, content.mimeType, content.isFromInputMethod),
                                        fallback = { state.composerState.eventSink(MessageComposerEvent.SendUri(content.uri)) },
                                    )
                                )
                            }
                        } else {
                            null
                        },
                        onComposerAction = { if (expressionPanelState.isOpen) expressionPanelState.eventSink(ExpressionPanelEvent.Close) },
                    )
                    expressionPanelRenderer.Panel(
                        state = expressionPanelState,
                        keyboardHeight = keyboardHeight,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPlaced { onHeightAbovePanelChange(it.positionInParent().y.roundToInt()) },
                    )
                }
            }
        }
        else -> {
            CantSendMessageBanner(Modifier.padding(contentPadding))
        }
    }
}

@Composable
private fun CantSendMessageBanner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ElementTheme.colors.bgSubtleSecondary)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(id = R.string.screen_room_timeline_no_permission_to_post),
            color = ElementTheme.colors.textSecondary,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            fontStyle = FontStyle.Italic,
        )
    }
}

@Composable
private fun SuccessorRoomBanner(
    roomSuccessor: SuccessorRoom,
    onRoomSuccessorClick: (RoomId) -> Unit,
    modifier: Modifier = Modifier,
) {
    ComposerAlertMolecule(
        avatar = null,
        content = stringResource(R.string.screen_room_timeline_tombstoned_room_message).toAnnotatedString(),
        onSubmitClick = { onRoomSuccessorClick(roomSuccessor.roomId) },
        modifier = modifier,
        submitText = stringResource(R.string.screen_room_timeline_tombstoned_room_action)
    )
}

@PreviewsDayNight
@Composable
internal fun MessagesViewPreview(@PreviewParameter(MessagesStatePreviewParam::class) state: MessagesState) = ElementPreview {
    MessagesView(
        state = state,
        onBackClick = {},
        onRoomDetailsClick = {},
        onEventContentClick = { _, _ -> false },
        onGalleryEventItemClick = { _, _, _ -> false },
        onUserDataClick = {},
        onLinkClick = { _, _ -> },
        onSendLocationClick = {},
        onCreatePollClick = {},
        onJoinCallClick = {},
        onViewAllPinnedMessagesClick = { },
        forceJumpToBottomVisibility = true,
        knockRequestsBannerView = {},
        customReactionBottomSheet = {},
        onThreadsListClick = {},
    )
}

@PreviewsDayNight
@Composable
internal fun MessagesViewSelectionModePreview() = ElementPreview {
    val timelineItems = aTimelineItemList(aTimelineItemTextContent())
    val selectedEventIds = timelineItems
        .filterIsInstance<TimelineItem.Event>()
        .filter { SelectionAction.Forward.canApplyTo(it) }
        .take(2)
        .mapNotNull { it.eventId }
        .toImmutableSet()
    MessagesView(
        state = aMessagesState(
            timelineState = aTimelineState(
                timelineItems = timelineItems,
                selectionState = SelectionState.Active(SelectionAction.Forward, selectedEventIds),
            ),
        ),
        onBackClick = {},
        onRoomDetailsClick = {},
        onEventContentClick = { _, _ -> false },
        onGalleryEventItemClick = { _, _, _ -> false },
        onUserDataClick = {},
        onLinkClick = { _, _ -> },
        onSendLocationClick = {},
        onCreatePollClick = {},
        onJoinCallClick = {},
        onViewAllPinnedMessagesClick = { },
        forceJumpToBottomVisibility = true,
        knockRequestsBannerView = {},
        customReactionBottomSheet = {},
        onThreadsListClick = {},
    )
}

@Preview
@Composable
internal fun MessagesViewA11yPreview() = ElementPreview {
    val content = aTimelineItemTextContent(
        body = "A message content"
    )
    MessagesView(
        state = aMessagesState(
            roomName = "A DM with a very looong name",
            dmUserVerificationState = IdentityState.VerificationViolation,
            timelineState = aTimelineState(
                timelineItems = persistentListOf(
                    // 1 items with isMine = false
                    aTimelineItemEvent(
                        isMine = false,
                        content = content,
                        groupPosition = TimelineItemGroupPosition.None,
                        sendState = LocalEventSendState.Failed.Unknown("Message failed to send"),
                    ),
                    // A state event on top of it
                    aTimelineItemEvent(
                        isMine = false,
                        content = aTimelineItemStateEventContent(),
                        groupPosition = TimelineItemGroupPosition.None
                    ),
                    // 1 item with isMine = true
                    aTimelineItemEvent(
                        isMine = true,
                        content = content,
                        groupPosition = TimelineItemGroupPosition.None
                    ),
                    // A grouped event on top of it
                    aGroupedEvents(),
                    // A day separator
                    aTimelineItemDaySeparator(),
                ),
                // Render a focused event for an event with sender information displayed
                focusedEventIndex = 2,
            )
        ),
        onBackClick = {},
        onRoomDetailsClick = {},
        onEventContentClick = { _, _ -> false },
        onGalleryEventItemClick = { _, _, _ -> false },
        onUserDataClick = {},
        onLinkClick = { _, _ -> },
        onSendLocationClick = {},
        onCreatePollClick = {},
        onJoinCallClick = {},
        onViewAllPinnedMessagesClick = {},
        onThreadsListClick = {},
        forceJumpToBottomVisibility = true,
        knockRequestsBannerView = {},
        customReactionBottomSheet = {},
    )
}

@Composable
private fun rememberIsLowerThan(area: LiveWallpaperVisibleArea, height: Dp): State<Boolean> {
    val density = LocalDensity.current
    return remember(area, height, density) {
        derivedStateOf {
            val top = area.top
            val bottom = area.bottom
            top != null && bottom != null && bottom - top < with(density) { height.toPx() }
        }
    }
}

// A one line snackbar with its padding.
private val SNACKBAR_MIN_CHAT_HEIGHT = 72.dp

// Long enough for the keyboard's hide animation, short enough that a keyboard which never leaves cannot block the panel.
private val KEYBOARD_HIDE_TIMEOUT = 1000.milliseconds
