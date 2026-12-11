/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.chatbackground.impl

import android.content.Context
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.theme.Theme
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundPreset
import io.element.android.libraries.chatbackground.api.ChatBubbleColor
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.matrix.ui.chatbackground.LiveWallpaperCues
import io.element.android.libraries.matrix.ui.chatbackground.LiveWallpaperCuesKey
import io.element.android.libraries.matrix.ui.chatbackground.LiveWallpaperSession
import io.element.android.libraries.matrix.ui.chatbackground.LiveWallpaperVisibleAreaKey
import io.element.android.libraries.matrix.ui.chatbackground.LocalUnavailableArtworks
import io.element.android.libraries.matrix.ui.chatbackground.aChatBackgroundPhoto
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EnsureNeverCalledWithParam
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.ensureCalledOnce
import io.element.android.tests.testutils.pressBack
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.element.android.libraries.chatbackground.api.R as ChatBackgroundR

@Config(qualifiers = "w411dp-h1500dp")
class ChatThemeViewTest : RobolectricTest() {
    private val oceanTeal = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Ocean), ChatBubbleColor.Teal)

    @Test
    fun `clicking on back invokes the callback`() = runAndroidComposeUiTest<ComponentActivity> {
        ensureCalledOnce {
            setChatThemeView(aChatThemeState(eventSink = EventsRecorder(expectEvents = false)), onBackClick = it)
            pressBack()
        }
    }

    @Test
    fun `the round buttons open the bubble and wallpaper pickers`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(eventSink = eventsRecorder))
        clickOn(R.string.gua_chat_theme_chat_bubble)
        clickOn(R.string.gua_chat_theme_wallpaper)
        eventsRecorder.assertList(listOf(ChatThemeEvent.OpenBubblePicker, ChatThemeEvent.OpenWallpaperPicker))
    }

    @Test
    fun `the round buttons tell the current bubble and wallpaper`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = oceanTeal))
        val context: Context = activity!!
        onNodeWithText(context.getString(R.string.gua_chat_theme_chat_bubble)).assert(hasStateDescription(context.getString(ChatBubbleColor.Teal.nameRes)))
        onNodeWithText(context.getString(R.string.gua_chat_theme_wallpaper)).assert(hasStateDescription(context.getString(ChatBackgroundPreset.Ocean.nameRes)))
    }

    @Test
    fun `without a theme the round buttons tell the standard bubble and no wallpaper`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState())
        val context: Context = activity!!
        onNodeWithText(context.getString(R.string.gua_chat_theme_chat_bubble))
            .assert(hasStateDescription(context.getString(R.string.gua_chat_theme_bubble_standard)))
        onNodeWithText(context.getString(R.string.gua_chat_theme_wallpaper))
            .assert(hasStateDescription(context.getString(R.string.gua_chat_theme_no_wallpaper)))
    }

    @Test
    fun `a chat photo hidden by the media setting is still named on the wallpaper button`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = ChatTheme(aChatBackgroundPhoto(), ChatBubbleColor.Blue), isPhotoHidden = true))
        val context: Context = activity!!
        onNodeWithText(context.getString(R.string.gua_chat_theme_wallpaper))
            .assert(hasStateDescription(context.getString(ChatBackgroundR.string.gua_chat_background_value_photo)))
    }

    @Test
    fun `clicking on a tile selects its theme`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(eventSink = eventsRecorder))
        val silk = activity!!.getString(ChatArtwork.Silk.nameRes)
        onNodeWithText(silk).assertDoesNotExist()
        onAllNodesWithContentDescription(silk, substring = true)[0].performClick()
        eventsRecorder.assertSingle(ChatThemeEvent.SelectTheme(ChatArtwork.Silk.theme))
    }

    @Test
    fun `a tile is selected only while the theme has its wallpaper and its bubble pair`() = runAndroidComposeUiTest<ComponentActivity> {
        var current by mutableStateOf(ChatArtwork.GlassDrops.theme)
        setContent { ChatThemeView(state = aChatThemeState(current = current), onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam()) }
        val glassDrops = activity!!.getString(ChatArtwork.GlassDrops.nameRes)
        val tiles = onAllNodesWithContentDescription("$glassDrops,", substring = true)
        tiles.assertCountEquals(2)
        tiles[0].assertIsSelected()
        tiles[1].assertIsSelected()
        current = ChatTheme(ChatBackground.Art(ChatArtwork.GlassDrops), ChatBubbleColor.Purple)
        tiles[0].assertIsNotSelected()
        tiles[1].assertIsNotSelected()
    }

    @Test
    fun `live tiles say they are live, the others do not`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState())
        val context: Context = activity!!
        val live = context.getString(R.string.gua_chat_theme_live_badge)
        onAllNodesWithContentDescription("${context.getString(ChatArtwork.GlassDrops.nameRes)}, $live", substring = true).assertCountEquals(2)
        onAllNodesWithContentDescription("${context.getString(ChatArtwork.PalmCoast.nameRes)}, $live", substring = true).assertCountEquals(0)
    }

    @Test
    fun `a row shows the tiles on screen and scrolls to the others`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(eventSink = eventsRecorder))
        val context: Context = activity!!
        val citrus = hasContentDescription("${context.getString(ChatBackgroundPreset.Citrus.nameRes)},", substring = true)
        onNode(citrus).assertDoesNotExist()
        // The gradients, the last row, end with Citrus.
        val gradients = onAllNodes(hasScrollToIndexAction()).onLast()
        gradients.performScrollTo()
        gradients.performScrollToNode(citrus)
        onNode(citrus).performClick()
        eventsRecorder.assertSingle(ChatThemeEvent.SelectTheme(ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Citrus), ChatBubbleColor.Green)))
    }

    @Test
    fun `a row keeps its height when its labelled tile scrolls out of view`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState())
        val featured = onAllNodes(hasScrollToIndexAction()).onFirst()
        val height = featured.getUnclippedBoundsInRoot().height
        featured.performScrollToIndex(ChatThemeSection.Featured.themes.size)
        onNodeWithContentDescription("${activity!!.getString(ChatBackgroundR.string.gua_chat_background_value_default)},", substring = true)
            .assertDoesNotExist()
        featured.assertHeightIsEqualTo(height)
    }

    @Test
    fun `in dark appearance the tiles and the bubble button tell the dark bubble of a pair`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = ChatArtwork.GlassDrops.theme), isDark = true)
        val context: Context = activity!!
        onNodeWithText(context.getString(R.string.gua_chat_theme_chat_bubble)).assert(hasStateDescription(context.getString(ChatBubbleColor.Pink.nameRes)))
        val pinkBubble = context.getString(R.string.gua_chat_theme_bubble_a11y, context.getString(ChatBubbleColor.Pink.nameRes))
        onAllNodesWithContentDescription("${context.getString(ChatArtwork.GlassDrops.nameRes)}, ", substring = true)[0]
            .assert(hasContentDescription(pinkBubble, substring = true))
    }

    @Test
    fun `in a chat the first tile is Default, selected while the chat has no theme`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(eventSink = eventsRecorder))
        val defaultTile = onNodeWithContentDescription("${activity!!.getString(ChatBackgroundR.string.gua_chat_background_value_default)},", substring = true)
        defaultTile.assertIsSelected()
        defaultTile.performClick()
        eventsRecorder.assertSingle(ChatThemeEvent.SelectDefault)
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_chat_note)).assertExists()
    }

    @Test
    fun `for the default the first tile is Classic, and the note says where it applies`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(mode = ChatThemeMode.Default, current = ChatArtwork.Silk.theme))
        onNodeWithContentDescription("${activity!!.getString(R.string.gua_chat_theme_classic)},", substring = true).assertIsNotSelected()
        onAllNodesWithContentDescription(activity!!.getString(ChatArtwork.Silk.nameRes), substring = true)[0].assertIsSelected()
        onNode(hasText(activity!!.getString(R.string.gua_chat_theme_default_note))).performScrollTo()
    }

    @Test
    fun `without permission nothing can be chosen and the reason shows`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = oceanTeal, hasPermission = false, eventSink = EventsRecorder(expectEvents = false)))
        clickOn(R.string.gua_chat_theme_chat_bubble)
        clickOn(R.string.gua_chat_theme_wallpaper)
        onAllNodesWithContentDescription(activity!!.getString(ChatArtwork.Silk.nameRes), substring = true)[0].performClick()
        onNode(hasText(activity!!.getString(R.string.gua_chat_theme_no_permission))).performScrollTo()
    }

    @Test
    fun `while the permissions load nothing can be chosen and no reason shows`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = oceanTeal, hasPermission = null, eventSink = EventsRecorder(expectEvents = false)))
        clickOn(R.string.gua_chat_theme_chat_bubble)
        clickOn(R.string.gua_chat_theme_wallpaper)
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_no_permission)).assertDoesNotExist()
    }

    @Test
    fun `the preview sets the theme, cancels, and back cancels too`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(preview = ChatThemePreview(oceanTeal, oceanTeal), eventSink = eventsRecorder))
        clickOn(R.string.gua_chat_background_preview_dark)
        clickOn(R.string.gua_chat_theme_action_set_theme)
        clickOn(CommonStrings.action_cancel)
        pressBack()
        eventsRecorder.assertList(
            listOf(ChatThemeEvent.SetDarkPreview(true), ChatThemeEvent.Save, ChatThemeEvent.Cancel, ChatThemeEvent.Cancel)
        )
    }

    @Test
    fun `the preview cannot set the theme the chat already has`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(
            aChatThemeState(current = oceanTeal, preview = ChatThemePreview(oceanTeal, oceanTeal), eventSink = EventsRecorder(expectEvents = false))
        )
        clickOn(R.string.gua_chat_theme_action_set_theme)
    }

    @Test
    fun `the preview of the default says Set default`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(mode = ChatThemeMode.Default, preview = ChatThemePreview(oceanTeal, oceanTeal), eventSink = eventsRecorder))
        clickOn(R.string.gua_chat_theme_action_set_default)
        eventsRecorder.assertSingle(ChatThemeEvent.Save)
    }

    @Test
    fun `a wallpaper chosen from the picker is previewed with Set`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(
            aChatThemeState(page = ChatThemePage.WallpaperPicker, preview = ChatThemePreview(oceanTeal, oceanTeal), eventSink = eventsRecorder)
        )
        clickOn(R.string.gua_chat_theme_action_set)
        eventsRecorder.assertSingle(ChatThemeEvent.Save)
    }

    @Test
    fun `the bubble picker selects a colour and sets it`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(
            aChatThemeState(
                current = oceanTeal,
                page = ChatThemePage.BubblePicker(selection = ChatBubbleColor.Blue),
                eventSink = eventsRecorder,
            )
        )
        val context: Context = activity!!
        onNodeWithContentDescription(context.getString(ChatBubbleColor.Blue.nameRes)).assertIsSelected()
        onNodeWithContentDescription(context.getString(R.string.gua_chat_theme_bubble_standard)).performClick()
        onNodeWithContentDescription(context.getString(ChatBubbleColor.Pink.nameRes)).performClick()
        clickOn(R.string.gua_chat_theme_action_set)
        pressBack()
        eventsRecorder.assertList(
            listOf(
                ChatThemeEvent.SelectBubble(null),
                ChatThemeEvent.SelectBubble(ChatBubbleColor.Pink),
                ChatThemeEvent.Save,
                ChatThemeEvent.Cancel,
            )
        )
    }

    @Test
    fun `the bubble picker shows the pair's bubble per appearance and keeps the pair`() = runAndroidComposeUiTest<ComponentActivity> {
        var isDark by mutableStateOf(false)
        setContent {
            ElementTheme(theme = if (isDark) Theme.Dark else Theme.Light, applySystemBarsUpdate = false) {
                ChatThemeView(
                    state = aChatThemeState(
                        current = ChatArtwork.GlassDrops.theme,
                        page = ChatThemePage.BubblePicker(selection = ChatBubbleColor.Purple, selectionDark = ChatBubbleColor.Pink),
                        eventSink = EventsRecorder(expectEvents = false),
                    ),
                    onBackClick = EnsureNeverCalled(),
                    onOpenUrl = EnsureNeverCalledWithParam(),
                )
            }
        }
        val context: Context = activity!!
        onNodeWithContentDescription(context.getString(ChatBubbleColor.Purple.nameRes)).assertIsSelected()
        onNodeWithContentDescription(context.getString(ChatBubbleColor.Pink.nameRes)).assertIsNotSelected()
        isDark = true
        onNodeWithContentDescription(context.getString(ChatBubbleColor.Pink.nameRes)).assertIsSelected()
        onNodeWithContentDescription(context.getString(ChatBubbleColor.Purple.nameRes)).assertIsNotSelected()
        onNodeWithContentDescription(context.getString(ChatBubbleColor.Pink.nameRes)).performClick()
        clickOn(R.string.gua_chat_theme_action_set)
    }

    @Test
    fun `the bubble picker cannot set the bubble the theme already has`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(
            aChatThemeState(
                current = oceanTeal,
                page = ChatThemePage.BubblePicker(selection = ChatBubbleColor.Teal),
                eventSink = EventsRecorder(expectEvents = false),
            )
        )
        clickOn(R.string.gua_chat_theme_action_set)
    }

    @Test
    fun `the bubble picker cannot set what it started from in a chat that follows the default`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(
            aChatThemeState(
                defaultTheme = oceanTeal,
                page = ChatThemePage.BubblePicker(selection = ChatBubbleColor.Teal),
                eventSink = EventsRecorder(expectEvents = false),
            )
        )
        clickOn(R.string.gua_chat_theme_action_set)
    }

    @Test
    fun `the bubble picker cannot remove a theme the chat does not have`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(
            aChatThemeState(
                defaultTheme = ChatTheme(aChatBackgroundPhoto(), ChatBubbleColor.Blue),
                page = ChatThemePage.BubblePicker(selection = null),
                eventSink = EventsRecorder(expectEvents = false),
            )
        )
        clickOn(R.string.gua_chat_theme_action_set)
    }

    @Test
    fun `the wallpaper picker offers a photo, no wallpaper and the wallpapers`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(current = oceanTeal, page = ChatThemePage.WallpaperPicker, eventSink = eventsRecorder))
        clickOn(R.string.gua_chat_theme_choose_photo)
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_no_wallpaper)).assertIsNotSelected()
        clickOn(R.string.gua_chat_theme_no_wallpaper)
        onNodeWithContentDescription(activity!!.getString(ChatBackgroundPreset.Ocean.nameRes)).assertIsSelected()
        scrollToAndClickTile(ChatBackgroundPreset.Mint.nameRes)
        pressBack()
        eventsRecorder.assertList(
            listOf(
                ChatThemeEvent.ChoosePhoto,
                ChatThemeEvent.SelectWallpaper(ChatBackground.None),
                ChatThemeEvent.SelectWallpaper(ChatBackground.Preset(ChatBackgroundPreset.Mint)),
                ChatThemeEvent.Cancel,
            )
        )
    }

    @Test
    fun `the wallpaper picker offers the artworks by name and marks the current one`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(current = ChatArtwork.Azulejo.theme, page = ChatThemePage.WallpaperPicker, eventSink = eventsRecorder))
        onNodeWithContentDescription(activity!!.getString(ChatArtwork.Azulejo.nameRes)).assertIsSelected()
        onNodeWithContentDescription(activity!!.getString(ChatArtwork.Silk.nameRes), substring = true).assertIsNotSelected()
        scrollToAndClickTile(ChatArtwork.PaperCut.nameRes)
        eventsRecorder.assertSingle(ChatThemeEvent.SelectWallpaper(ChatBackground.Art(ChatArtwork.PaperCut)))
    }

    @Test
    fun `a live wallpaper in the picker is read by its name, then as live`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = ChatArtwork.GlassDrops.theme, page = ChatThemePage.WallpaperPicker))
        val context: Context = activity!!
        val glassDrops = context.getString(ChatArtwork.GlassDrops.nameRes)
        onNodeWithContentDescription("$glassDrops, ${context.getString(R.string.gua_chat_theme_live_badge)}").assertIsSelected()
        onNodeWithText(glassDrops).assertDoesNotExist()
    }

    @Test
    fun `no wallpaper reads as selected while the theme has no wallpaper`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = ChatTheme(bubble = ChatBubbleColor.Blue), page = ChatThemePage.WallpaperPicker))
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_no_wallpaper)).assertIsSelected()
    }

    @Test
    fun `the photo privacy note shows under Choose a photo for a chat only`() = runAndroidComposeUiTest<ComponentActivity> {
        var mode by mutableStateOf(ChatThemeMode.Chat)
        setContent {
            ChatThemeView(
                state = aChatThemeState(mode = mode, page = ChatThemePage.WallpaperPicker),
                onBackClick = EnsureNeverCalled(),
                onOpenUrl = EnsureNeverCalledWithParam(),
            )
        }
        val note = activity!!.getString(R.string.gua_chat_background_photo_privacy_note)
        onNodeWithText(note).assertExists()
        mode = ChatThemeMode.Default
        onNodeWithText(note).assertDoesNotExist()
    }

    @Test
    fun `the photo preview of a chat says the photo is not encrypted, and of the default that it stays on this device`() =
        runAndroidComposeUiTest<ComponentActivity> {
            var mode by mutableStateOf(ChatThemeMode.Chat)
            setContent {
                ChatThemeView(
                    state = aChatThemeState(mode = mode, photoDraft = aChatBackgroundPhotoDraft()),
                    onBackClick = EnsureNeverCalled(),
                    onOpenUrl = EnsureNeverCalledWithParam(),
                )
            }
            val chatNote = activity!!.getString(R.string.gua_chat_background_photo_note)
            val localNote = activity!!.getString(R.string.gua_chat_theme_default_photo_local_note)
            onNodeWithText(chatNote).assertExists()
            onNodeWithText(localNote).assertDoesNotExist()
            mode = ChatThemeMode.Default
            onNodeWithText(chatNote).assertDoesNotExist()
            onNodeWithText(localNote).assertExists()
        }

    @Test
    fun `a default photo on the server is pointed out, and one kept on this device is not`() = runAndroidComposeUiTest<ComponentActivity> {
        var current by mutableStateOf(ChatTheme(aChatBackgroundPhoto()))
        setContent {
            ChatThemeView(
                state = aChatThemeState(mode = ChatThemeMode.Default, current = current),
                onBackClick = EnsureNeverCalled(),
                onOpenUrl = EnsureNeverCalledWithParam(),
            )
        }
        val note = activity!!.getString(R.string.gua_chat_theme_default_photo_uploaded_note)
        onNode(hasText(note)).performScrollTo()
        current = ChatTheme(aChatBackgroundPhoto().copy(url = "file:///data/chat-theme-default-photo/photo.jpg"))
        onNodeWithText(note).assertDoesNotExist()
    }

    @Test
    fun `the photo preview saves the photo, and back cancels it`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(photoDraft = aChatBackgroundPhotoDraft(), eventSink = eventsRecorder))
        clickOn(R.string.gua_chat_background_preview_dark)
        clickOn(R.string.gua_chat_theme_action_set)
        pressBack()
        eventsRecorder.assertList(
            listOf(ChatThemeEvent.SetDarkPreview(true), ChatThemeEvent.Save, ChatThemeEvent.Cancel)
        )
    }

    @Test
    fun `the four move actions move the photo the way they say, and the drag hint is read`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(photoDraft = aChatBackgroundPhotoDraft(), eventSink = eventsRecorder))
        val context: Context = activity!!
        val frame = onNodeWithContentDescription(
            "${context.getString(R.string.gua_chat_background_preview_a11y)}, ${context.getString(R.string.gua_chat_background_position_hint)}"
        )
        listOf(
            R.string.gua_chat_background_a11y_move_left,
            R.string.gua_chat_background_a11y_move_right,
            R.string.gua_chat_background_a11y_move_up,
            R.string.gua_chat_background_a11y_move_down,
        ).forEach { label ->
            frame.performCustomAccessibilityActionWithLabel(context.getString(label))
        }
        val center = ChatBackground.Photo.DEFAULT_ALIGN
        eventsRecorder.assertList(
            listOf(
                ChatThemeEvent.SetPhotoAlign(center + 100, center),
                ChatThemeEvent.SetPhotoAlign(center - 100, center),
                ChatThemeEvent.SetPhotoAlign(center, center + 100),
                ChatThemeEvent.SetPhotoAlign(center, center - 100),
            )
        )
    }

    @Test
    fun `without permission the photo preview cannot save the photo`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(
            aChatThemeState(photoDraft = aChatBackgroundPhotoDraft(), hasPermission = false, eventSink = EventsRecorder(expectEvents = false))
        )
        clickOn(R.string.gua_chat_theme_action_set)
    }

    @Test
    fun `a photo tile shows its name and credit, and reads them before its bubble`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(eventSink = eventsRecorder))
        val context: Context = activity!!
        val name = context.getString(ChatArtwork.PhotoLencoisLagoon.nameRes)
        val bubble = context.getString(R.string.gua_chat_theme_bubble_a11y, context.getString(ChatBubbleColor.Teal.nameRes))
        onNodeWithContentDescription("$name, Photo: Gerda Arendt, $bubble").performScrollTo().performClick()
        eventsRecorder.assertSingle(ChatThemeEvent.SelectTheme(ChatArtwork.PhotoLencoisLagoon.theme))
    }

    @Test
    fun `a photo in the wallpaper picker is read by its name, then its credit`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(current = ChatArtwork.PhotoLencoisLagoon.theme, page = ChatThemePage.WallpaperPicker, eventSink = eventsRecorder))
        val name = activity!!.getString(ChatArtwork.PhotoLencoisLagoon.nameRes)
        onNodeWithContentDescription("$name, Photo: Gerda Arendt").assertIsSelected()
        val dunes = activity!!.getString(ChatArtwork.PhotoLencoisDunes.nameRes)
        onNodeWithContentDescription("$dunes, Photo: Gerda Arendt").performScrollTo().performClick()
        eventsRecorder.assertSingle(ChatThemeEvent.SelectWallpaper(ChatBackground.Art(ChatArtwork.PhotoLencoisDunes)))
    }

    @Test
    fun `the Photos header opens the photo credits from the gallery and the wallpaper picker`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        var page: ChatThemePage by mutableStateOf(ChatThemePage.Gallery)
        setContent {
            ChatThemeView(
                state = aChatThemeState(page = page, eventSink = eventsRecorder),
                onBackClick = EnsureNeverCalled(),
                onOpenUrl = EnsureNeverCalledWithParam(),
            )
        }
        val photoCredits = hasText(activity!!.getString(R.string.gua_chat_theme_photo_credits)) and hasClickAction()
        onNode(photoCredits).performScrollTo().performClick()
        page = ChatThemePage.WallpaperPicker
        onNode(photoCredits).performScrollTo().performClick()
        eventsRecorder.assertList(listOf(ChatThemeEvent.OpenPhotoCredits, ChatThemeEvent.OpenPhotoCredits))
    }

    @Test
    fun `the preview of a photo shows its credit and licence, which open the photo credits`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        val peytoLake = ChatArtwork.PhotoPeytoLake.theme
        setChatThemeView(aChatThemeState(preview = ChatThemePreview(peytoLake, peytoLake), eventSink = eventsRecorder))
        onNode(hasText("Photo: Ezra Jeffrey-Comeau · CC0 1.0") and hasClickAction()).performClick()
        eventsRecorder.assertSingle(ChatThemeEvent.OpenPhotoCredits)
    }

    @Test
    fun `the bubble picker shows the credit of a photo wallpaper, which opens the photo credits`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        val lagoon = ChatArtwork.PhotoLencoisLagoon
        setChatThemeView(
            aChatThemeState(
                current = lagoon.theme,
                page = ChatThemePage.BubblePicker(selection = ChatBubbleColor.Blue),
                eventSink = eventsRecorder,
            )
        )
        onNode(hasText("Photo: Gerda Arendt · CC0 1.0") and hasClickAction()).performClick()
        eventsRecorder.assertSingle(ChatThemeEvent.OpenPhotoCredits)
    }

    @Test
    fun `a member who cannot change a photo theme still reaches its credit`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(current = ChatArtwork.PhotoYukonSled.theme, hasPermission = false, eventSink = eventsRecorder))
        val credit = requireNotNull(ChatArtwork.PhotoYukonSled.credit)
        onNode(hasText("Photo: ${credit.author} · ${credit.licence.manifestName}") and hasClickAction()).assertIsEnabled().performClick()
        onNode(hasText(activity!!.getString(R.string.gua_chat_theme_photo_credits)) and hasClickAction()).performScrollTo().performClick()
        eventsRecorder.assertList(listOf(ChatThemeEvent.OpenPhotoCredits, ChatThemeEvent.OpenPhotoCredits))
    }

    @Test
    fun `no credit line shows while the theme is not a photo`() = runAndroidComposeUiTest<ComponentActivity> {
        var preview: ChatThemePreview? by mutableStateOf(null)
        setContent {
            ChatThemeView(
                state = aChatThemeState(current = ChatArtwork.Silk.theme, preview = preview),
                onBackClick = EnsureNeverCalled(),
                onOpenUrl = EnsureNeverCalledWithParam(),
            )
        }
        onNode(hasText("Photo:", substring = true)).assertDoesNotExist()
        preview = ChatThemePreview(oceanTeal, oceanTeal)
        onNode(hasText("Photo:", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `the photo credits list every photo with its author, licence, source and changes`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(showsPhotoCredits = true))
        val context: Context = activity!!
        val list = onNode(hasScrollToIndexAction())
        ChatArtwork.photos.filterNot { it.isRestricted }.forEachIndexed { index, photo ->
            val credit = requireNotNull(photo.credit)
            list.performScrollToIndex(index)
            val inRow = hasParent(hasAnyChild(hasText(context.getString(photo.nameRes))))
            onNode(hasText("Photo: ${credit.author}") and inRow).assertExists()
            onNode(hasText(credit.licence.nameRes?.let { context.getString(it) } ?: credit.licence.manifestName) and inRow).assertExists()
            onNode(hasText(context.getString(R.string.gua_chat_theme_photo_changes)) and inRow).assertExists()
            val source = onNode(hasText(context.getString(R.string.gua_chat_theme_photo_source)) and inRow)
            if (credit.sourceUrl == null) source.assertDoesNotExist() else source.assertExists()
        }
    }

    @Test
    fun `a restricted photo this build lacks has no tile, no picker entry and no credit`() = runAndroidComposeUiTest<ComponentActivity> {
        val wolf = ChatArtwork.PhotoManedWolfSmiling
        var page: ChatThemePage by mutableStateOf(ChatThemePage.Gallery)
        var showsPhotoCredits by mutableStateOf(false)
        setContent {
            ChatThemeView(
                state = aChatThemeState(page = page, showsPhotoCredits = showsPhotoCredits),
                onBackClick = EnsureNeverCalled(),
                onOpenUrl = EnsureNeverCalledWithParam(),
            )
        }
        val context: Context = activity!!
        val wolfName = context.getString(wolf.nameRes)
        val photosRow = hasScrollToIndexAction() and hasAnyDescendant(hasContentDescription("Photo: ", substring = true))
        val offered = ChatArtwork.photos.count { !it.isRestricted }
        val offersUnrestricted = SemanticsMatcher("$offered tiles") { it.config[SemanticsProperties.CollectionInfo].columnCount == offered }
        // The tile after the wolf's place, so the wolf would be composed beside it if it were offered.
        val nextPhoto = hasContentDescription(context.getString(ChatArtwork.PhotoYukonTrail.nameRes), substring = true)
        listOf(ChatThemePage.Gallery, ChatThemePage.WallpaperPicker).forEach {
            page = it
            onNode(photosRow).assert(offersUnrestricted)
            onNode(photosRow).performScrollTo().performScrollToNode(nextPhoto)
            onNode(hasContentDescription(wolfName, substring = true)).assertDoesNotExist()
        }
        showsPhotoCredits = true
        onNode(hasScrollToIndexAction()).performScrollToIndex(ChatArtwork.photos.indexOf(wolf))
        onNodeWithText(context.getString(ChatArtwork.PhotoYukonTrail.nameRes)).assertExists()
        onNodeWithText(wolfName).assertDoesNotExist()
        onNode(hasText("Gabriel Bonfa", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `a chat themed with a restricted photo this build lacks shows no credit for it`() = runAndroidComposeUiTest<ComponentActivity> {
        val wolf = ChatArtwork.PhotoManedWolfSmiling.theme
        var state by mutableStateOf(aChatThemeState(current = wolf))
        setContent {
            ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam())
        }
        listOf(
            aChatThemeState(current = wolf),
            aChatThemeState(current = wolf, page = ChatThemePage.BubblePicker(selection = ChatBubbleColor.Green)),
            aChatThemeState(current = oceanTeal, preview = ChatThemePreview(wolf, wolf)),
        ).forEach {
            state = it
            onNode(hasText("Photo:", substring = true)).assertDoesNotExist()
        }
    }

    @Test
    fun `a chat themed with a restricted photo this build lacks is named after its fallback`() = runAndroidComposeUiTest<ComponentActivity> {
        val wolf = ChatArtwork.PhotoManedWolfSmiling
        var state by mutableStateOf(aChatThemeState(current = wolf.theme))
        setContent {
            ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam())
        }
        val context: Context = activity!!
        val mint = context.getString(ChatBackgroundPreset.Mint.nameRes)
        val wolfName = context.getString(wolf.nameRes)
        val namesTheWolf = listOf(hasText(wolfName, substring = true), hasContentDescription(wolfName, substring = true), hasStateDescription(wolfName))
        onNodeWithText(context.getString(R.string.gua_chat_theme_wallpaper)).assert(hasStateDescription(mint))
        namesTheWolf.forEach { onNode(it).assertDoesNotExist() }
        state = aChatThemeState(current = wolf.theme, page = ChatThemePage.BubblePicker(selection = ChatBubbleColor.Green))
        onNodeWithContentDescription("${context.getString(R.string.gua_chat_background_preview_a11y)}, $mint").assertExists()
        namesTheWolf.forEach { onNode(it).assertDoesNotExist() }
    }

    @Test
    fun `an official build offers the restricted photo with its exact credit wherever a credit shows`() = runAndroidComposeUiTest<ComponentActivity> {
        val wolf = ChatArtwork.PhotoManedWolfSmiling
        var state by mutableStateOf(aChatThemeState(current = wolf.theme))
        setContent {
            CompositionLocalProvider(LocalUnavailableArtworks provides emptySet()) {
                ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam())
            }
        }
        val context: Context = activity!!
        val wolfName = context.getString(wolf.nameRes)
        val creditLine = hasText("Foto: Gabriel Bonfa · All rights reserved") and hasClickAction()
        val wolfTile = hasContentDescription("$wolfName, Foto: Gabriel Bonfa", substring = true)
        val photosRow = hasScrollToIndexAction() and hasAnyDescendant(hasContentDescription("Photo: ", substring = true))
        onNodeWithText(context.getString(R.string.gua_chat_theme_wallpaper)).assert(hasStateDescription(wolfName))
        onNode(creditLine).assertExists()
        onNode(photosRow).performScrollTo().performScrollToNode(wolfTile)
        onNode(wolfTile).assertIsSelected()
        state = aChatThemeState(current = wolf.theme, page = ChatThemePage.WallpaperPicker)
        onNode(photosRow).performScrollTo().performScrollToNode(wolfTile)
        onNode(hasContentDescription("$wolfName, Foto: Gabriel Bonfa")).assertIsSelected()
        state = aChatThemeState(current = wolf.theme, page = ChatThemePage.BubblePicker(selection = ChatBubbleColor.Green))
        onNode(creditLine).assertExists()
        state = aChatThemeState(current = oceanTeal, preview = ChatThemePreview(wolf.theme, wolf.theme))
        onNode(creditLine).assertExists()
        state = aChatThemeState(showsPhotoCredits = true)
        onNode(hasScrollToIndexAction()).performScrollToIndex(ChatArtwork.photos.indexOf(wolf))
        onNode(hasText("Foto: Gabriel Bonfa") and hasParent(hasAnyChild(hasText(wolfName)))).assertExists()
        onNode(hasText("Gabriel Bonfa", substring = true) and hasText("Photo", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `the photo credits open the licence and the source, and back cancels`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        val openedUrls = mutableListOf<String>()
        setChatThemeView(aChatThemeState(showsPhotoCredits = true, eventSink = eventsRecorder), onOpenUrl = { openedUrls += it })
        onAllNodesWithText("CC0 1.0").onFirst().performClick()
        onAllNodesWithText(activity!!.getString(R.string.gua_chat_theme_photo_source)).onFirst().performClick()
        pressBack()
        assertThat(openedUrls).containsExactly(
            "https://creativecommons.org/publicdomain/zero/1.0/",
            "https://commons.wikimedia.org/wiki/File:Lagoon_in_curved_sanddunes%2C_Len%C3%A7%C3%B3is_Maranhenses.jpg",
        ).inOrder()
        eventsRecorder.assertSingle(ChatThemeEvent.Cancel)
    }

    @Test
    fun `a failed save shows the existing error and dismissing it clears it`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(action = AsyncAction.Failure(IllegalStateException("403")), eventSink = eventsRecorder))
        onNodeWithText(activity!!.getString(R.string.gua_chat_background_error_generic)).assertExists()
        clickOn(CommonStrings.action_ok)
        eventsRecorder.assertSingle(ChatThemeEvent.ClearError)
    }

    @Test
    fun `the preview of a live artwork previews a send from its send button without saving, and Set still saves`() =
        runAndroidComposeUiTest<ComponentActivity> {
            val eventsRecorder = EventsRecorder<ChatThemeEvent>()
            val glassDrops = ChatArtwork.GlassDrops.theme
            setChatThemeView(aChatThemeState(preview = ChatThemePreview(glassDrops, glassDrops), eventSink = eventsRecorder))
            val wallpaper = onNode(SemanticsMatcher.keyIsDefined(LiveWallpaperCuesKey))
            wallpaper.assert(SemanticsMatcher.expectValue(LiveWallpaperCuesKey, LiveWallpaperCues(sendCount = 0)))
            val sendButton = onNodeWithContentDescription(activity!!.getString(R.string.gua_chat_theme_preview_send_a11y))
            sendButton.assert(hasClickAction()).performClick()
            wallpaper.assert(SemanticsMatcher.expectValue(LiveWallpaperCuesKey, LiveWallpaperCues(sendCount = 1)))
            sendButton.performClick()
            wallpaper.assert(SemanticsMatcher.expectValue(LiveWallpaperCuesKey, LiveWallpaperCues(sendCount = 2)))
            clickOn(R.string.gua_chat_theme_action_set_theme)
            eventsRecorder.assertSingle(ChatThemeEvent.Save)
        }

    @Test
    fun `touching the preview of a live artwork plays no send`() = runAndroidComposeUiTest<ComponentActivity> {
        val glassDrops = ChatArtwork.GlassDrops.theme
        setChatThemeView(aChatThemeState(preview = ChatThemePreview(glassDrops, glassDrops), eventSink = EventsRecorder(expectEvents = false)))
        val wallpaper = onNode(SemanticsMatcher.keyIsDefined(LiveWallpaperCuesKey))
        onNodeWithText(activity!!.getString(R.string.gua_chat_background_sample_outgoing)).assert(hasClickAction().not()).performClick()
        onNodeWithText(activity!!.getString(R.string.gua_chat_background_sample_incoming)).performClick()
        wallpaper.performClick()
        wallpaper.assert(SemanticsMatcher.expectValue(LiveWallpaperCuesKey, LiveWallpaperCues(sendCount = 0)))
    }

    @Test
    fun `the preview of a live artwork starts its send pulse above its controls`() = runAndroidComposeUiTest<ComponentActivity> {
        val glassDrops = ChatArtwork.GlassDrops.theme
        setChatThemeView(aChatThemeState(preview = ChatThemePreview(glassDrops, glassDrops), eventSink = EventsRecorder(expectEvents = false)))
        val wallpaper = onNode(SemanticsMatcher.keyIsDefined(LiveWallpaperVisibleAreaKey)).fetchSemanticsNode()
        val area = wallpaper.config[LiveWallpaperVisibleAreaKey]
        val lightToggle = onNodeWithText(activity!!.getString(R.string.gua_chat_background_preview_light)).fetchSemanticsNode().boundsInRoot
        val cancel = onNodeWithText(activity!!.getString(CommonStrings.action_cancel)).fetchSemanticsNode().boundsInRoot
        runOnIdle {
            assertThat(area.top).isNull()
            assertThat(area.bottom).isLessThan(wallpaper.boundsInRoot.bottom)
            assertThat(area.bottom).isAtMost(lightToggle.top)
            assertThat(lightToggle.top - area.bottom!!).isLessThan(with(density) { 16.dp.toPx() })
            assertThat(cancel.bottom).isAtMost(wallpaper.boundsInRoot.bottom)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "fr-w320dp-h1500dp")
    fun `on a narrow screen the preview's send button sits beside the light and dark toggle`() = runAndroidComposeUiTest<ComponentActivity> {
        val (toggle, send) = setLiveArtworkPreviewControls()
        runOnIdle {
            assertThat(send.left).isAtLeast(toggle.right)
            assertThat(send.center.y).isIn(Range.closed(toggle.top, toggle.bottom))
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "fr-w320dp-h1500dp", fontScale = 2f)
    fun `with the largest text on a narrow screen the preview's send button wraps below the toggle, which keeps the full width`() =
        runAndroidComposeUiTest<ComponentActivity> {
            val (toggle, send) = setLiveArtworkPreviewControls()
            runOnIdle {
                assertThat(send.top).isAtLeast(toggle.bottom)
                assertThat(toggle.width).isWithin(1f).of(with(density) { (320 - 2 * 16).dp.toPx() })
            }
        }

    @Test
    fun `the preview of a still artwork offers no send preview`() = runAndroidComposeUiTest<ComponentActivity> {
        val palmCoast = ChatArtwork.PalmCoast.theme
        setChatThemeView(aChatThemeState(preview = ChatThemePreview(palmCoast, palmCoast), eventSink = EventsRecorder(expectEvents = false)))
        onNodeWithContentDescription(activity!!.getString(R.string.gua_chat_theme_preview_send_a11y)).assertDoesNotExist()
        onNodeWithText(activity!!.getString(R.string.gua_chat_background_sample_outgoing)).performClick()
        onNode(SemanticsMatcher.keyIsDefined(LiveWallpaperCuesKey))
            .assert(SemanticsMatcher.expectValue(LiveWallpaperCuesKey, LiveWallpaperCues(sendCount = 0)))
    }

    @Test
    fun `the preview of a live artwork offers no send preview while Battery Saver shows its still`() = runAndroidComposeUiTest<ComponentActivity> {
        val powerManager = activity!!.getSystemService(PowerManager::class.java)
        shadowOf(powerManager).setIsPowerSaveMode(true)
        try {
            val silk = ChatArtwork.Silk.theme
            setChatThemeView(aChatThemeState(preview = ChatThemePreview(silk, silk), eventSink = EventsRecorder(expectEvents = false)))
            onNodeWithContentDescription(activity!!.getString(R.string.gua_chat_theme_preview_send_a11y)).assertDoesNotExist()
        } finally {
            shadowOf(powerManager).setIsPowerSaveMode(false)
        }
    }

    @Test
    fun `the preview of a live artwork stops offering a send preview once its shader fails`() = runAndroidComposeUiTest<ComponentActivity> {
        try {
            val glassDrops = ChatArtwork.GlassDrops.theme
            setChatThemeView(aChatThemeState(preview = ChatThemePreview(glassDrops, glassDrops), eventSink = EventsRecorder(expectEvents = false)))
            val sendButton = onNodeWithContentDescription(activity!!.getString(R.string.gua_chat_theme_preview_send_a11y))
            sendButton.assertExists()
            LiveWallpaperSession.reportUnavailable(ChatArtwork.GlassDrops)
            sendButton.assertDoesNotExist()
        } finally {
            LiveWallpaperSession.reset()
        }
    }
}

private fun AndroidComposeUiTest<ComponentActivity>.scrollToAndClickTile(@StringRes res: Int) {
    onNode(hasContentDescription(activity!!.getString(res)) and hasClickAction()).performScrollTo().performClick()
}

/** Shows a live artwork's dark preview, whose selected label is the longer one; returns the toggle's and the send button's bounds. */
private fun AndroidComposeUiTest<ComponentActivity>.setLiveArtworkPreviewControls(): Pair<Rect, Rect> {
    val glassDrops = ChatArtwork.GlassDrops.theme
    val preview = ChatThemePreview(glassDrops, glassDrops, isDarkPreview = true)
    setChatThemeView(aChatThemeState(preview = preview, eventSink = EventsRecorder(expectEvents = false)))
    val light = onNodeWithText(activity!!.getString(R.string.gua_chat_background_preview_light)).fetchSemanticsNode().boundsInRoot
    val dark = onNodeWithText(activity!!.getString(R.string.gua_chat_background_preview_dark)).fetchSemanticsNode().boundsInRoot
    val send = onNodeWithContentDescription(activity!!.getString(R.string.gua_chat_theme_preview_send_a11y)).fetchSemanticsNode().boundsInRoot
    return Rect(light.left, minOf(light.top, dark.top), dark.right, maxOf(light.bottom, dark.bottom)) to send
}

private fun AndroidComposeUiTest<ComponentActivity>.setChatThemeView(
    state: ChatThemeState,
    onBackClick: () -> Unit = EnsureNeverCalled(),
    onOpenUrl: (String) -> Unit = EnsureNeverCalledWithParam(),
    isDark: Boolean = false,
) {
    setContent {
        ElementTheme(theme = if (isDark) Theme.Dark else Theme.Light, applySystemBarsUpdate = false) {
            ChatThemeView(
                state = state,
                onBackClick = onBackClick,
                onOpenUrl = onOpenUrl,
            )
        }
    }
}
