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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
import io.element.android.libraries.matrix.ui.chatbackground.aChatBackgroundPhoto
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.EnsureNeverCalled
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
    fun `the option buttons open the bubble and wallpaper pickers`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(eventSink = eventsRecorder))
        clickOn(R.string.gua_chat_theme_chat_bubble)
        clickOn(R.string.gua_chat_theme_wallpaper)
        eventsRecorder.assertList(listOf(ChatThemeEvent.OpenBubblePicker, ChatThemeEvent.OpenWallpaperPicker))
    }

    @Test
    fun `the option buttons announce the current bubble and wallpaper`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = oceanTeal))
        val context: Context = activity!!
        onNodeWithText(context.getString(R.string.gua_chat_theme_chat_bubble)).assert(hasStateDescription(context.getString(ChatBubbleColor.Teal.nameRes)))
        onNodeWithText(context.getString(R.string.gua_chat_theme_wallpaper)).assert(hasStateDescription(context.getString(ChatBackgroundPreset.Ocean.nameRes)))
    }

    @Test
    fun `the option buttons announce the standard bubble and No wallpaper when there is no theme`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState())
        val context: Context = activity!!
        onNodeWithText(context.getString(R.string.gua_chat_theme_chat_bubble))
            .assert(hasStateDescription(context.getString(R.string.gua_chat_theme_bubble_standard)))
        onNodeWithText(context.getString(R.string.gua_chat_theme_wallpaper))
            .assert(hasStateDescription(context.getString(R.string.gua_chat_theme_no_wallpaper)))
    }

    @Test
    fun `the wallpaper button announces a photo that is hidden by the media preview setting`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `a tile is selected only if both its wallpaper and its bubble pair match the theme`() = runAndroidComposeUiTest<ComponentActivity> {
        var current by mutableStateOf(ChatArtwork.GlassDrops.theme)
        setContent { ChatThemeView(state = aChatThemeState(current = current), onBackClick = EnsureNeverCalled()) }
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
    fun `only live tiles are announced as live`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState())
        val context: Context = activity!!
        val live = context.getString(R.string.gua_chat_theme_live_badge)
        onAllNodesWithContentDescription("${context.getString(ChatArtwork.GlassDrops.nameRes)}, $live", substring = true).assertCountEquals(2)
        onAllNodesWithContentDescription("${context.getString(ChatArtwork.PalmCoast.nameRes)}, $live", substring = true).assertCountEquals(0)
    }

    @Test
    fun `scrolling a row reveals tiles that are not initially composed`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(eventSink = eventsRecorder))
        val context: Context = activity!!
        val citrus = hasContentDescription("${context.getString(ChatBackgroundPreset.Citrus.nameRes)},", substring = true)
        onNode(citrus).assertDoesNotExist()
        onAllNodes(hasScrollToIndexAction()).onLast().performScrollToNode(citrus)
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
    fun `the tiles and the bubble button announce the dark bubble colour in dark mode`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = ChatArtwork.GlassDrops.theme), isDark = true)
        val context: Context = activity!!
        onNodeWithText(context.getString(R.string.gua_chat_theme_chat_bubble)).assert(hasStateDescription(context.getString(ChatBubbleColor.Pink.nameRes)))
        val pinkBubble = context.getString(R.string.gua_chat_theme_bubble_a11y, context.getString(ChatBubbleColor.Pink.nameRes))
        onAllNodesWithContentDescription("${context.getString(ChatArtwork.GlassDrops.nameRes)}, ", substring = true)[0]
            .assert(hasContentDescription(pinkBubble, substring = true))
    }

    @Test
    fun `the first tile in chat mode is Default and is selected when the room has no theme`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(eventSink = eventsRecorder))
        val defaultTile = onNodeWithContentDescription("${activity!!.getString(ChatBackgroundR.string.gua_chat_background_value_default)},", substring = true)
        defaultTile.assertIsSelected()
        defaultTile.performClick()
        eventsRecorder.assertSingle(ChatThemeEvent.SelectDefault)
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_chat_note)).assertExists()
    }

    @Test
    fun `default mode shows the Classic tile and the default theme note`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(mode = ChatThemeMode.Default, current = ChatArtwork.Silk.theme))
        onNodeWithContentDescription("${activity!!.getString(R.string.gua_chat_theme_classic)},", substring = true).assertIsNotSelected()
        onAllNodesWithContentDescription(activity!!.getString(ChatArtwork.Silk.nameRes), substring = true)[0].assertIsSelected()
        onNode(hasText(activity!!.getString(R.string.gua_chat_theme_default_note))).performScrollTo()
    }

    @Test
    fun `all options are disabled with an explanation when the user lacks permission`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = oceanTeal, hasPermission = false, eventSink = EventsRecorder(expectEvents = false)))
        clickOn(R.string.gua_chat_theme_chat_bubble)
        clickOn(R.string.gua_chat_theme_wallpaper)
        onAllNodesWithContentDescription(activity!!.getString(ChatArtwork.Silk.nameRes), substring = true)[0].performClick()
        onNode(hasText(activity!!.getString(R.string.gua_chat_theme_no_permission))).performScrollTo()
    }

    @Test
    fun `all options are disabled without an explanation while the permissions load`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = oceanTeal, hasPermission = null, eventSink = EventsRecorder(expectEvents = false)))
        clickOn(R.string.gua_chat_theme_chat_bubble)
        clickOn(R.string.gua_chat_theme_wallpaper)
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_no_permission)).assertDoesNotExist()
    }

    @Test
    fun `the action button saves the previewed theme, and cancel or back dismisses the preview`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `the preview cannot save the current room theme`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(
            aChatThemeState(current = oceanTeal, preview = ChatThemePreview(oceanTeal, oceanTeal), eventSink = EventsRecorder(expectEvents = false))
        )
        clickOn(R.string.gua_chat_theme_action_set_theme)
    }

    @Test
    fun `the preview in default mode uses the Set default label`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(mode = ChatThemeMode.Default, preview = ChatThemePreview(oceanTeal, oceanTeal), eventSink = eventsRecorder))
        clickOn(R.string.gua_chat_theme_action_set_default)
        eventsRecorder.assertSingle(ChatThemeEvent.Save)
    }

    @Test
    fun `the preview of a wallpaper from the picker uses the Set label`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(
            aChatThemeState(page = ChatThemePage.WallpaperPicker, preview = ChatThemePreview(oceanTeal, oceanTeal), eventSink = eventsRecorder)
        )
        clickOn(R.string.gua_chat_theme_action_set)
        eventsRecorder.assertSingle(ChatThemeEvent.Save)
    }

    @Test
    fun `the bubble picker selects and saves a colour`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `the bubble picker selects the colour for the current appearance and preserves the pair`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `the bubble picker cannot save the current bubble colour`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `the bubble picker cannot save the inherited default bubble colour`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `the bubble picker cannot save the standard bubble when the room has no theme`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `the wallpaper picker offers a photo, No wallpaper and the built-in wallpapers`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `the wallpaper picker labels artworks by name and marks the current one as selected`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(current = ChatArtwork.Azulejo.theme, page = ChatThemePage.WallpaperPicker, eventSink = eventsRecorder))
        onNodeWithContentDescription(activity!!.getString(ChatArtwork.Azulejo.nameRes)).assertIsSelected()
        onNodeWithContentDescription(activity!!.getString(ChatArtwork.Silk.nameRes), substring = true).assertIsNotSelected()
        scrollToAndClickTile(ChatArtwork.PaperCut.nameRes)
        eventsRecorder.assertSingle(ChatThemeEvent.SelectWallpaper(ChatBackground.Art(ChatArtwork.PaperCut)))
    }

    @Test
    fun `a live wallpaper in the picker is announced by its name followed by the live label`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = ChatArtwork.GlassDrops.theme, page = ChatThemePage.WallpaperPicker))
        val context: Context = activity!!
        val glassDrops = context.getString(ChatArtwork.GlassDrops.nameRes)
        onNodeWithContentDescription("$glassDrops, ${context.getString(R.string.gua_chat_theme_live_badge)}").assertIsSelected()
        onNodeWithText(glassDrops).assertDoesNotExist()
    }

    @Test
    fun `the No wallpaper option is selected when the theme has no wallpaper`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = ChatTheme(bubble = ChatBubbleColor.Blue), page = ChatThemePage.WallpaperPicker))
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_no_wallpaper)).assertIsSelected()
    }

    @Test
    fun `the action button saves the photo and back dismisses the photo preview`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `accessibility actions move the photo in the labelled direction`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `the photo preview cannot save the photo without permission`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(
            aChatThemeState(photoDraft = aChatBackgroundPhotoDraft(), hasPermission = false, eventSink = EventsRecorder(expectEvents = false))
        )
        clickOn(R.string.gua_chat_theme_action_set)
    }

    @Test
    fun `dismissing the error of a failed save clears it`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(action = AsyncAction.Failure(IllegalStateException("403")), eventSink = eventsRecorder))
        onNodeWithText(activity!!.getString(R.string.gua_chat_background_error_generic)).assertExists()
        clickOn(CommonStrings.action_ok)
        eventsRecorder.assertSingle(ChatThemeEvent.ClearError)
    }

    @Test
    fun `the send button in a live preview triggers the send effect without saving the theme`() =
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
    fun `touching a live preview does not trigger the send effect`() = runAndroidComposeUiTest<ComponentActivity> {
        val glassDrops = ChatArtwork.GlassDrops.theme
        setChatThemeView(aChatThemeState(preview = ChatThemePreview(glassDrops, glassDrops), eventSink = EventsRecorder(expectEvents = false)))
        val wallpaper = onNode(SemanticsMatcher.keyIsDefined(LiveWallpaperCuesKey))
        onNodeWithText(activity!!.getString(R.string.gua_chat_background_sample_outgoing)).assert(hasClickAction().not()).performClick()
        onNodeWithText(activity!!.getString(R.string.gua_chat_background_sample_incoming)).performClick()
        wallpaper.performClick()
        wallpaper.assert(SemanticsMatcher.expectValue(LiveWallpaperCuesKey, LiveWallpaperCues(sendCount = 0)))
    }

    @Test
    fun `the send effect in a live preview starts above the controls`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `the send button is placed beside the light and dark toggle on a narrow screen`() = runAndroidComposeUiTest<ComponentActivity> {
        val (toggle, send) = setLiveArtworkPreviewControls()
        runOnIdle {
            assertThat(send.left).isAtLeast(toggle.right)
            assertThat(send.center.y).isIn(Range.closed(toggle.top, toggle.bottom))
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "fr-w320dp-h1500dp", fontScale = 2f)
    fun `the send button wraps below a full-width toggle on a narrow screen at the largest font scale`() =
        runAndroidComposeUiTest<ComponentActivity> {
            val (toggle, send) = setLiveArtworkPreviewControls()
            runOnIdle {
                assertThat(send.top).isAtLeast(toggle.bottom)
                assertThat(toggle.width).isWithin(1f).of(with(density) { (320 - 2 * 16).dp.toPx() })
            }
        }

    @Test
    fun `the preview of a static artwork has no send button`() = runAndroidComposeUiTest<ComponentActivity> {
        val palmCoast = ChatArtwork.PalmCoast.theme
        setChatThemeView(aChatThemeState(preview = ChatThemePreview(palmCoast, palmCoast), eventSink = EventsRecorder(expectEvents = false)))
        onNodeWithContentDescription(activity!!.getString(R.string.gua_chat_theme_preview_send_a11y)).assertDoesNotExist()
        onNodeWithText(activity!!.getString(R.string.gua_chat_background_sample_outgoing)).performClick()
        onNode(SemanticsMatcher.keyIsDefined(LiveWallpaperCuesKey))
            .assert(SemanticsMatcher.expectValue(LiveWallpaperCuesKey, LiveWallpaperCues(sendCount = 0)))
    }

    @Test
    fun `a live preview has no send button while Battery Saver is on`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `a live preview removes the send button after a shader failure`() = runAndroidComposeUiTest<ComponentActivity> {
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
    isDark: Boolean = false,
) {
    setContent {
        ElementTheme(theme = if (isDark) Theme.Dark else Theme.Light, applySystemBarsUpdate = false) {
            ChatThemeView(
                state = state,
                onBackClick = onBackClick,
            )
        }
    }
}
