/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.chatbackground.impl

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.annotation.StringRes
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import coil3.EventListener
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.theme.Theme
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundCodec
import io.element.android.libraries.chatbackground.api.ChatBackgroundPreset
import io.element.android.libraries.chatbackground.api.ChatBubbleColor
import io.element.android.libraries.chatbackground.api.ChatPhotoCredit
import io.element.android.libraries.chatbackground.api.ChatPhotoLicence
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.matrix.ui.chatbackground.LiveThumbnails
import io.element.android.libraries.matrix.ui.chatbackground.LiveThumbnailsKey
import io.element.android.libraries.matrix.ui.chatbackground.LiveWallpaperSession
import io.element.android.libraries.matrix.ui.chatbackground.LocalUnavailableArtworks
import io.element.android.libraries.matrix.ui.chatbackground.aChatBackgroundPhoto
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EnsureNeverCalledWithParam
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.ensureCalledOnce
import io.element.android.tests.testutils.pressBack
import io.element.android.tests.testutils.pressBackKey
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowViewRootImpl
import java.util.concurrent.CopyOnWriteArrayList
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
    fun `the default's screen and preview are titled Chat themes, a chat's Chat theme`() = runAndroidComposeUiTest<ComponentActivity> {
        var state by mutableStateOf(aChatThemeState())
        setContent { ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam()) }
        mapOf(ChatThemeMode.Chat to "Chat theme", ChatThemeMode.Default to "Chat themes").forEach { (mode, title) ->
            listOf(null, ChatThemePreview(oceanTeal, oceanTeal)).forEach { preview ->
                state = aChatThemeState(mode = mode, preview = preview)
                onNodeWithText(title).assertExists()
            }
        }
    }

    @Test
    fun `Choose a photo sits under the round buttons, with the notes between it and the gallery`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(mode = ChatThemeMode.Default, current = ChatTheme(aChatBackgroundPhoto()), eventSink = eventsRecorder))
        val tops = listOf(
            R.string.gua_chat_theme_wallpaper,
            R.string.gua_chat_theme_choose_photo,
            R.string.gua_chat_theme_default_note,
            R.string.gua_chat_theme_default_photo_uploaded_note,
            R.string.gua_chat_theme_section_featured,
        ).map { onNodeWithText(activity!!.getString(it)).fetchSemanticsNode().boundsInRoot.top }
        assertThat(tops).isInStrictOrder()
        clickOn(R.string.gua_chat_theme_choose_photo)
        eventsRecorder.assertSingle(ChatThemeEvent.ChoosePhoto)
    }

    @Test
    fun `Choose a photo says who gets the photo, on the screen and in the wallpaper picker`() = runAndroidComposeUiTest<ComponentActivity> {
        var state by mutableStateOf(aChatThemeState())
        setContent { ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam()) }
        val choosePhoto = onNodeWithText(activity!!.getString(R.string.gua_chat_theme_choose_photo))
        listOf(ChatThemePage.Gallery, ChatThemePage.WallpaperPicker).forEach { page ->
            state = aChatThemeState(mode = ChatThemeMode.Chat, page = page)
            choosePhoto.assertTextEquals("Choose a photo", "Share a wallpaper with everyone in this chat.")
            state = aChatThemeState(mode = ChatThemeMode.Default, page = page)
            choosePhoto.assertTextEquals("Choose a photo", "This wallpaper is only visible on this device.")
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
        val tile = onNodeWithContentDescription("$glassDrops,", substring = true)
        tile.assertIsSelected()
        current = ChatTheme(ChatBackground.Art(ChatArtwork.GlassDrops), ChatBubbleColor.Purple)
        tile.assertIsNotSelected()
    }

    @Test
    fun `live tiles say they are live, the others do not`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState())
        val context: Context = activity!!
        val live = context.getString(R.string.gua_chat_theme_live_badge)
        onAllNodesWithContentDescription("${context.getString(ChatArtwork.GlassDrops.nameRes)}, $live", substring = true).assertCountEquals(1)
        onAllNodesWithContentDescription("${context.getString(ChatArtwork.PalmCoast.nameRes)}, $live", substring = true).assertCountEquals(0)
    }

    @Test
    fun `the gallery animates its live tiles in view, a live default's included, and not the wallpaper button`() =
        runAndroidComposeUiTest<ComponentActivity> {
            setChatThemeView(aChatThemeState(current = ChatArtwork.Ipe.theme, defaultTheme = ChatArtwork.MoltenPearl.theme))
            // The first four tiles of a row are in view; the first one of Featured is the default.
            val inView = listOf(ChatArtwork.MoltenPearl.theme) + ChatThemeSection.Featured.themes.take(3) + ChatThemeSection.Live.themes.take(4)
            assertThat(liveThumbnails().artworksToAnimate).containsExactlyElementsIn(inView.liveArtworks())
        }

    @Test
    fun `the wallpaper picker animates its live tiles in view`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(page = ChatThemePage.WallpaperPicker))
        assertThat(liveThumbnails().artworksToAnimate).containsExactlyElementsIn(ChatThemeSection.Live.themes.take(4).liveArtworks())
    }

    @Config(qualifiers = "w411dp-h640dp")
    @Test
    fun `on a short screen only the rows that show under the top bar count`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState())
        val titleBottom = onNodeWithText(activity!!.getString(R.string.gua_chat_theme_screen_title)).fetchSemanticsNode().boundsInRoot.bottom
        assertThat(onNode(hasLiveThumbnails).fetchSemanticsNode().boundsInRoot.top).isAtLeast(titleBottom)
        val featured = ChatThemeSection.Featured.themes.take(3).liveArtworks()
        assertThat(liveThumbnails().artworksToAnimate).containsExactlyElementsIn(featured)
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_section_photos)).performScrollTo()
        assertThat(liveThumbnails().artworksToAnimate).containsAtLeastElementsIn(ChatThemeSection.Live.themes.take(4).liveArtworks())
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_section_gradients)).performScrollTo()
        assertThat(liveThumbnails().artworksToAnimate).isEmpty()
    }

    @Test
    fun `no tile starts while the screen or one of its rows scrolls, or under a dialog`() = runAndroidComposeUiTest<ComponentActivity> {
        var state by mutableStateOf(aChatThemeState())
        setContent { ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam()) }
        listOf(ChatThemePage.Gallery, ChatThemePage.WallpaperPicker).forEach { page ->
            state = aChatThemeState(page = page)
            assertThat(liveThumbnails().canStart).isTrue()
            // The last row has no live tile.
            assertStartsNothingWhileDragging(onAllNodes(hasScrollToIndexAction()).onLast().performScrollTo(), Offset(-1f, 0f))
            assertStartsNothingWhileDragging(onNode(hasLiveThumbnails), Offset(0f, 1f))
            state = aChatThemeState(page = page, action = AsyncAction.Loading)
            assertThat(liveThumbnails().canStart).isFalse()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h900dp")
    fun `the gallery draws its live tiles until a dialog, a lost window focus or a scroll past them stops it, and goes on after each`() =
        runAndroidComposeUiTest<ComponentActivity> {
            try {
                // With a clock the test drives, the test harness runs the loop.
                mainClock.autoAdvance = false
                var state by mutableStateOf(aChatThemeState())
                setContent { ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam()) }
                awaitDrawnFrame()
                assertThat(drawnFramesIn(millis = 1_000)).isAtLeast(14)
                val gallery = onNode(hasLiveThumbnails)
                val scrollRange = gallery.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
                // performScrollTo() waits for a scroll that a paused clock never ends.
                val scrollBy = { delta: Float -> gallery.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, delta) } }
                listOf<Triple<String, () -> Unit, () -> Unit>>(
                    Triple("a dialog", { state = aChatThemeState(action = AsyncAction.Loading) }, { state = aChatThemeState() }),
                    Triple("a lost window focus", { setWindowFocused(false) }, { setWindowFocused(true) }),
                    // The live rows are at the top.
                    Triple("a scroll to the end", { scrollBy(scrollRange.maxValue()) }, { scrollBy(-scrollRange.value()) }),
                ).forEach { (name, stop, goOn) ->
                    stop()
                    waitForIdle()
                    // Lets a scroll finish and a frame on its way land.
                    mainClock.advanceTimeBy(1_000)
                    assertWithMessage(name).that(drawnFramesIn(millis = 2_000)).isEqualTo(0)
                    goOn()
                    awaitDrawnFrame()
                    assertWithMessage(name).that(drawnFramesIn(millis = 1_000)).isAtLeast(14)
                }
            } finally {
                LiveWallpaperSession.reset()
            }
        }

    @Test
    fun `the bubble picker, the preview and the photo credits have no thumbnail that animates`() = runAndroidComposeUiTest<ComponentActivity> {
        val glassDrops = ChatArtwork.GlassDrops.theme
        var state by mutableStateOf(aChatThemeState(current = glassDrops, page = ChatThemePage.BubblePicker(selection = null)))
        setContent { ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam()) }
        onNode(hasLiveThumbnails).assertDoesNotExist()
        state = aChatThemeState(preview = ChatThemePreview(glassDrops, glassDrops))
        onNode(hasLiveThumbnails).assertDoesNotExist()
        state = aChatThemeState(showsPhotoCredits = true)
        onNode(hasLiveThumbnails).assertDoesNotExist()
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

    // Featured is the only row that mixes a labelled tile with unlabelled ones; on a wider screen its four tiles keep the first one in view.
    @Config(qualifiers = "w300dp-h1500dp")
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
    fun `the Default tile names the photo of the default, if this build has it`() = runAndroidComposeUiTest<ComponentActivity> {
        var defaultTheme by mutableStateOf(ChatArtwork.PalmCoast.theme)
        setContent {
            ChatThemeView(state = aChatThemeState(defaultTheme = defaultTheme), onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam())
        }
        val context: Context = activity!!
        fun height(tile: String, theme: ChatTheme): Dp {
            defaultTheme = theme
            val bubble = context.getString(theme.bubble!!.nameRes)
            return onNodeWithContentDescription("$tile, ${context.getString(R.string.gua_chat_theme_bubble_a11y, bubble)}").getUnclippedBoundsInRoot().height
        }
        val unnamed = height("Default", ChatArtwork.PalmCoast.theme)
        assertThat(height("Default, Peyto Lake", ChatArtwork.PhotoPeytoLake.theme)).isGreaterThan(unnamed)
        assertThat(height("Default", ChatArtwork.PhotoManedWolfSmiling.theme)).isEqualTo(unnamed)
    }

    @Test
    fun `for the default the first tile is Classic, and the note says where it applies`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(mode = ChatThemeMode.Default, current = ChatArtwork.Silk.theme))
        onNodeWithContentDescription("${activity!!.getString(R.string.gua_chat_theme_classic)},", substring = true).assertIsNotSelected()
        onAllNodesWithContentDescription(activity!!.getString(ChatArtwork.Silk.nameRes), substring = true)[0].assertIsSelected()
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_default_note)).assertExists()
    }

    @Test
    fun `without permission nothing can be chosen and the reason shows`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = oceanTeal, hasPermission = false, eventSink = EventsRecorder(expectEvents = false)))
        clickOn(R.string.gua_chat_theme_chat_bubble)
        clickOn(R.string.gua_chat_theme_wallpaper)
        clickOn(R.string.gua_chat_theme_choose_photo)
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_choose_photo)).assertIsNotEnabled()
        onAllNodesWithContentDescription(activity!!.getString(ChatArtwork.Silk.nameRes), substring = true)[0].performClick()
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_no_permission)).assertExists()
    }

    @Test
    fun `while the permissions load nothing can be chosen and no reason shows`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState(current = oceanTeal, hasPermission = null, eventSink = EventsRecorder(expectEvents = false)))
        clickOn(R.string.gua_chat_theme_chat_bubble)
        clickOn(R.string.gua_chat_theme_wallpaper)
        clickOn(R.string.gua_chat_theme_choose_photo)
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
    fun `the preview of the default says Set as default`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `the photo editor says the default's wallpaper is only visible on this device, and nothing for a chat`() = runAndroidComposeUiTest<ComponentActivity> {
        var mode by mutableStateOf(ChatThemeMode.Default)
        setContent {
            ChatThemeView(
                state = aChatThemeState(mode = mode, photoDraft = aChatBackgroundPhotoDraft()),
                onBackClick = EnsureNeverCalled(),
                onOpenUrl = EnsureNeverCalledWithParam(),
            )
        }
        val defaultCaption = onNodeWithText(activity!!.getString(R.string.gua_chat_theme_photo_caption_default))
        defaultCaption.assertExists()
        mode = ChatThemeMode.Chat
        defaultCaption.assertDoesNotExist()
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_photo_caption_chat)).assertDoesNotExist()
    }

    @Test
    fun `a default photo on the server is pointed out in place of the caption, also missing from the picker, and one kept on this device is not`() =
        runAndroidComposeUiTest<ComponentActivity> {
            val uploaded = ChatTheme(aChatBackgroundPhoto())
            var state by mutableStateOf(aChatThemeState(mode = ChatThemeMode.Default, current = uploaded))
            setContent { ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam()) }
            val note = onNodeWithText(activity!!.getString(R.string.gua_chat_theme_default_photo_uploaded_note))
            val caption = onNodeWithText(activity!!.getString(R.string.gua_chat_theme_photo_caption_default))
            note.assertExists()
            caption.assertDoesNotExist()
            state = aChatThemeState(mode = ChatThemeMode.Default, current = uploaded, page = ChatThemePage.WallpaperPicker)
            caption.assertDoesNotExist()
            val local = ChatTheme(aChatBackgroundPhoto().copy(url = "file:///data/chat-theme-default-photo/photo.jpg"))
            state = aChatThemeState(mode = ChatThemeMode.Default, current = local)
            note.assertDoesNotExist()
            caption.assertExists()
        }

    @Test
    fun `the confirmation shares the photo, or cancels from its button and from back`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(photoDraft = aChatBackgroundPhotoDraft(), action = AsyncAction.ConfirmingNoParams, eventSink = eventsRecorder))
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_photo_share_title)).assertIsDisplayed()
        onNodeWithText(activity!!.getString(R.string.gua_chat_theme_photo_share_message)).assertIsDisplayed()
        clickOn(R.string.gua_chat_theme_photo_share_confirm, inDialog = true)
        clickOn(CommonStrings.action_cancel, inDialog = true)
        runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        eventsRecorder.assertList(listOf(ChatThemeEvent.SharePhoto, ChatThemeEvent.Cancel, ChatThemeEvent.Cancel))
    }

    @Test
    fun `About photo privacy opens and closes, tells which, and is closed whenever the confirmation opens`() =
        runAndroidComposeUiTest<ComponentActivity> {
            var action: AsyncAction<Unit> by mutableStateOf(AsyncAction.ConfirmingNoParams)
            setContent {
                ChatThemeView(
                    state = aChatThemeState(photoDraft = aChatBackgroundPhotoDraft(), action = action),
                    onBackClick = EnsureNeverCalled(),
                    onOpenUrl = EnsureNeverCalledWithParam(),
                )
            }
            val about = onNodeWithText(activity!!.getString(R.string.gua_chat_theme_photo_share_about))
            val points = listOf(
                R.string.gua_chat_theme_photo_share_link,
                R.string.gua_chat_theme_photo_share_admins,
                R.string.gua_chat_theme_photo_share_members,
                R.string.gua_chat_theme_photo_share_retention,
            ).map { onNodeWithText(activity!!.getString(it)) }
            val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
            about.assert(isButton).assert(hasStateDescription("Collapsed"))
            points.forEach { it.assertDoesNotExist() }
            about.performClick().assert(hasStateDescription("Expanded"))
            points.forEach { it.assertExists() }
            about.performClick().assert(hasStateDescription("Collapsed"))
            points.forEach { it.assertDoesNotExist() }
            about.performClick()
            action = AsyncAction.Uninitialized
            about.assertDoesNotExist()
            action = AsyncAction.ConfirmingNoParams
            about.assert(hasStateDescription("Collapsed"))
        }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "fr-w360dp-h640dp", fontScale = 2f)
    fun `with the largest text the confirmation scrolls to its last point between its title and its buttons`() =
        runAndroidComposeUiTest<ComponentActivity> {
            setChatThemeView(aChatThemeState(photoDraft = aChatBackgroundPhotoDraft(), action = AsyncAction.ConfirmingNoParams))
            val context: Context = activity!!
            // Scrolling to a node never ends in a list without height.
            val list = onNode(hasScrollToIndexAction()).assertHeightIsAtLeast(100.dp)
            list.performScrollToNode(hasText(context.getString(R.string.gua_chat_theme_photo_share_about)))
            clickOn(R.string.gua_chat_theme_photo_share_about, inDialog = true)
            val lastPoint = hasText(context.getString(R.string.gua_chat_theme_photo_share_retention))
            list.performScrollToNode(lastPoint)
            onNode(lastPoint).assertIsDisplayed()
            onNodeWithText(context.getString(R.string.gua_chat_theme_photo_share_title)).assertIsDisplayed()
            onNodeWithText(context.getString(CommonStrings.action_cancel)).assertIsDisplayed()
            onNodeWithText(context.getString(R.string.gua_chat_theme_photo_share_confirm)).assertIsDisplayed()
        }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "fr-w360dp-h1500dp", fontScale = 2f)
    fun `with the largest text the round buttons wrap instead of squeezing each other`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState())
        val bubbles = onNodeWithText(activity!!.getString(R.string.gua_chat_theme_chat_bubble)).fetchSemanticsNode().boundsInRoot
        val wallpaper = onNodeWithText(activity!!.getString(R.string.gua_chat_theme_wallpaper)).fetchSemanticsNode().boundsInRoot
        assertThat(wallpaper.top).isAtLeast(bubbles.bottom)
        assertThat(wallpaper.center.x).isWithin(1f).of(bubbles.center.x)
    }

    @Test
    fun `at the default text size the Photography title and its button share a line`() = runAndroidComposeUiTest<ComponentActivity> {
        setChatThemeView(aChatThemeState())
        val (title, button) = photographyHeader()
        assertThat(button.center.y).isIn(Range.closed(title.top, title.bottom))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "es-w360dp-h1500dp", fontScale = 2f)
    fun `with the largest text the Photography title stays whole and its button wraps below it`() = runAndroidComposeUiTest<ComponentActivity> {
        var page: ChatThemePage by mutableStateOf(ChatThemePage.Gallery)
        setContent { ChatThemeView(state = aChatThemeState(page = page), onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam()) }
        listOf(ChatThemePage.Gallery, ChatThemePage.WallpaperPicker).forEach {
            page = it
            val (title, button) = photographyHeader()
            assertThat(button.top).isAtLeast(title.bottom)
            val layouts = mutableListOf<TextLayoutResult>()
            onNodeWithText("Fotografía").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayout -> getLayout(layouts) }
            assertThat(layouts.single().lineCount).isEqualTo(1)
        }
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
    fun `a photo tile shows its name, which the other tiles only read, and no credit`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(current = ChatArtwork.PhotoQuebecLeaves.theme, eventSink = eventsRecorder))
        fun tileOf(artwork: ChatArtwork): SemanticsNodeInteraction {
            val context: Context = activity!!
            val bubble = context.getString(R.string.gua_chat_theme_bubble_a11y, context.getString(artwork.bubble.nameRes))
            return onNodeWithContentDescription("${context.getString(artwork.nameRes)}, $bubble")
        }
        val photo = tileOf(ChatArtwork.PhotoQuebecLeaves)
        photo.performScrollTo().performClick()
        assertThat(photo.getUnclippedBoundsInRoot().height).isGreaterThan(tileOf(ChatArtwork.DuneLagoons).getUnclippedBoundsInRoot().height)
        onNode(hasText("Wilfredo", substring = true) or hasContentDescription("Wilfredo", substring = true)).assertDoesNotExist()
        eventsRecorder.assertSingle(ChatThemeEvent.SelectTheme(ChatArtwork.PhotoQuebecLeaves.theme))
    }

    @Test
    fun `a photo in the wallpaper picker is read by its name alone`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(current = ChatArtwork.PhotoQuebecLeaves.theme, page = ChatThemePage.WallpaperPicker, eventSink = eventsRecorder))
        onNodeWithContentDescription(activity!!.getString(ChatArtwork.PhotoQuebecLeaves.nameRes)).assertIsSelected()
        scrollToAndClickTile(ChatArtwork.PhotoQuebecIce.nameRes)
        eventsRecorder.assertSingle(ChatThemeEvent.SelectWallpaper(ChatBackground.Art(ChatArtwork.PhotoQuebecIce)))
        onNode(hasText("Wilfredo", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `a chat that stores a retired photo shows the photo that replaced it`() = runAndroidComposeUiTest<ComponentActivity> {
        fun retired(bubble: String) = ChatBackgroundCodec.decode(
            """{"art":"photo-lencois-dunes","bubble":"$bubble","bubble_dark":"purple","fallback_preset":"graphite","kind":"art","v":1}"""
        )
        var state by mutableStateOf(aChatThemeState(current = retired(bubble = "blue")))
        setContent {
            ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam())
        }
        val context: Context = activity!!
        val name = context.getString(ChatArtwork.PhotoLencoisLagoon.nameRes)
        val isTile = hasContentDescription(name, substring = true)
        val tile = onNode(isTile)
        onNodeWithText(context.getString(R.string.gua_chat_theme_wallpaper)).assert(hasStateDescription(name))
        photosRow().performScrollTo().performScrollToNode(isTile)
        tile.assertIsNotSelected()
        state = aChatThemeState(current = retired(bubble = "teal"))
        tile.assertIsSelected()
        state = aChatThemeState(current = retired(bubble = "blue"), page = ChatThemePage.WallpaperPicker)
        photosRow().performScrollTo().performScrollToNode(isTile)
        tile.assertIsSelected()
    }

    @Test
    fun `the Photography header opens the photo credits from the gallery and the wallpaper picker`() = runAndroidComposeUiTest<ComponentActivity> {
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
    fun `the credit follows the photo shown, by the toggle in the preview and by the app's appearance in the bubble picker`() =
        runAndroidComposeUiTest<ComponentActivity> {
            val lencois = ChatArtwork.PhotoLencoisLagoon
            mockkObject(lencois)
            try {
                // The credits of its two files read the same, so the dark one stands in for another author's.
                every { lencois.credit(isLight = false) } returns ChatPhotoCredit("Dark Author", ChatPhotoLicence.CcBy4, sourceUrl = null)
                var isDark by mutableStateOf(false)
                var state by mutableStateOf(aChatThemeState(preview = ChatThemePreview(lencois.theme, lencois.theme)))
                setContent {
                    ElementTheme(theme = if (isDark) Theme.Dark else Theme.Light, applySystemBarsUpdate = false) {
                        ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam())
                    }
                }
                val light = onNodeWithText("Photo: Gerda Arendt · CC0 1.0")
                val dark = onNodeWithText("Photo: Dark Author · CC BY 4.0")
                light.assertExists()
                state = aChatThemeState(preview = ChatThemePreview(lencois.theme, lencois.theme, isDarkPreview = true))
                dark.assertExists()
                isDark = true
                state = aChatThemeState(preview = ChatThemePreview(lencois.theme, lencois.theme, isDarkPreview = false))
                light.assertExists()
                state = aChatThemeState(current = lencois.theme, page = ChatThemePage.BubblePicker(selection = ChatBubbleColor.Blue))
                dark.assertExists()
                isDark = false
                light.assertExists()
            } finally {
                unmockkObject(lencois)
            }
        }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the preview of a photo with two files loads both, so its toggle finds the other one in memory`() = runAndroidComposeUiTest<ComponentActivity> {
        val lencois = ChatArtwork.PhotoLencoisLagoon
        recordingLoadedFiles { loaded ->
            var preview by mutableStateOf(ChatThemePreview(lencois.theme, lencois.theme, isDarkPreview = false))
            setContent {
                ChatThemeView(state = aChatThemeState(preview = preview), onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam())
            }
            waitUntil(timeoutMillis = 10_000) { loaded.size == 2 }
            assertThat(loaded.map { it.first }).containsExactly(lencois.lightFile, lencois.darkFile)
            loaded.clear()
            preview = preview.copy(isDarkPreview = true)
            waitForIdle()
            assertThat(loaded).containsExactly(lencois.lightFile to DataSource.MEMORY_CACHE, lencois.darkFile to DataSource.MEMORY_CACHE)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `in light appearance the photo credits show both files of a photo with two`() = assertCreditsShowBothFiles(isDark = false)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `in dark appearance the photo credits show both files of a photo with two`() = assertCreditsShowBothFiles(isDark = true)

    private fun assertCreditsShowBothFiles(isDark: Boolean) = runAndroidComposeUiTest<ComponentActivity> {
        val lencois = ChatArtwork.PhotoLencoisLagoon
        recordingLoadedFiles { loaded ->
            setChatThemeView(aChatThemeState(showsPhotoCredits = true), isDark = isDark)
            waitUntil(timeoutMillis = 10_000) { loaded.map { it.first }.containsAll(listOf(lencois.lightFile, lencois.darkFile)) }
        }
    }

    @Test
    fun `a member who cannot change a photo theme still reaches the photo credits`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setChatThemeView(aChatThemeState(current = ChatArtwork.PhotoYukonTrail.theme, hasPermission = false, eventSink = eventsRecorder))
        onNode(hasText(activity!!.getString(R.string.gua_chat_theme_photo_credits)) and hasClickAction()).assertIsEnabled().performScrollTo().performClick()
        eventsRecorder.assertSingle(ChatThemeEvent.OpenPhotoCredits)
    }

    @Test
    fun `no credit shows on the screen of a photo theme, nor in the preview of another wallpaper`() = runAndroidComposeUiTest<ComponentActivity> {
        var preview: ChatThemePreview? by mutableStateOf(null)
        setContent {
            ChatThemeView(
                state = aChatThemeState(current = ChatArtwork.PhotoIpe.theme, preview = preview),
                onBackClick = EnsureNeverCalled(),
                onOpenUrl = EnsureNeverCalledWithParam(),
            )
        }
        val credit = hasText("Photo:", substring = true) or hasContentDescription("Photo:", substring = true)
        onNode(credit).assertDoesNotExist()
        preview = ChatThemePreview(oceanTeal, oceanTeal)
        onNode(credit).assertDoesNotExist()
    }

    @Test
    fun `the photo credits say once that the photos were changed, then list each photo with its author, licence and source`() =
        runAndroidComposeUiTest<ComponentActivity> {
            setChatThemeView(aChatThemeState(showsPhotoCredits = true))
            val context: Context = activity!!
            val list = onNode(hasScrollToIndexAction())
            val source = context.getString(R.string.gua_chat_theme_photo_source)
            onNodeWithText("Cropped and resized for phones.").assertIsDisplayed()
            ChatArtwork.photos.filterNot { it.isRestricted }.forEachIndexed { index, photo ->
                val name = context.getString(photo.nameRes)
                list.performScrollToIndex(index + 1)
                val marks = if (photo.isPhotoPair) mapOf(true to "Light", false to "Dark") else mapOf(true to null)
                marks.forEach { (isLight, mark) ->
                    val credit = requireNotNull(photo.credit(isLight))
                    val author = "Photo: ${credit.author}"
                    val texts = listOfNotNull(name.takeIf { isLight }, mark, author)
                    onNode(hasText(texts.first()) and hasText(author)).assertTextEquals(*texts.toTypedArray())
                    val file = listOfNotNull(name, mark).joinToString(", ")
                    onNode(hasContentDescription("$file, ${credit.licence.manifestName}") and hasClickAction()).assertExists()
                    onAllNodes(hasContentDescription("$file, $source") and hasClickAction()).assertCountEquals(if (credit.sourceUrl == null) 0 else 1)
                }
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
        val offered = ChatArtwork.photos.count { !it.isRestricted }
        val offersUnrestricted = SemanticsMatcher("$offered tiles") { it.config[SemanticsProperties.CollectionInfo].columnCount == offered }
        // The tile before the wolf's place, so the wolf would be composed beside it if it were offered. Another photo's name ends with this one.
        val standingName = context.getString(ChatArtwork.PhotoManedWolfStanding.nameRes)
        val previousPhoto = SemanticsMatcher("read as $standingName") { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith(standingName) }
        }
        listOf(ChatThemePage.Gallery, ChatThemePage.WallpaperPicker).forEach {
            page = it
            photosRow().assert(offersUnrestricted)
            photosRow().performScrollTo().performScrollToNode(previousPhoto)
            onNode(hasContentDescription(wolfName, substring = true)).assertDoesNotExist()
        }
        showsPhotoCredits = true
        onNode(hasScrollToIndexAction()).performScrollToNode(hasText(standingName))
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
            onNode(hasText("Gabriel Bonfa", substring = true)).assertDoesNotExist()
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
        val wolfTile = hasContentDescription(wolfName, substring = true)
        onNodeWithText(context.getString(R.string.gua_chat_theme_wallpaper)).assert(hasStateDescription(wolfName))
        photosRow().performScrollTo().performScrollToNode(wolfTile)
        onNode(wolfTile).assertIsSelected()
        state = aChatThemeState(current = wolf.theme, page = ChatThemePage.WallpaperPicker)
        photosRow().performScrollTo().performScrollToNode(wolfTile)
        onNodeWithContentDescription(wolfName).assertIsSelected()
        state = aChatThemeState(current = wolf.theme, page = ChatThemePage.BubblePicker(selection = ChatBubbleColor.Green))
        onNode(creditLine).assertExists()
        state = aChatThemeState(current = oceanTeal, preview = ChatThemePreview(wolf.theme, wolf.theme))
        onNode(creditLine).assertExists()
        state = aChatThemeState(showsPhotoCredits = true)
        onNode(hasScrollToIndexAction()).performScrollToNode(hasText(wolfName))
        onNodeWithText(wolfName).assertTextEquals(wolfName, "Foto: Gabriel Bonfa")
        onNodeWithContentDescription("$wolfName, All rights reserved").assertExists()
        onNode(hasText("Gabriel Bonfa", substring = true) and hasText("Photo", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `the photo credits open the licence and the source of each file, and back cancels`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        val openedUrls = mutableListOf<String>()
        setChatThemeView(aChatThemeState(showsPhotoCredits = true, eventSink = eventsRecorder), onOpenUrl = { openedUrls += it })
        onNodeWithContentDescription("Lençóis Maranhenses, Light, CC0 1.0").performClick()
        onNodeWithContentDescription("Lençóis Maranhenses, Light, Source").performClick()
        onNodeWithContentDescription("Lençóis Maranhenses, Dark, Source").performClick()
        pressBack()
        assertThat(openedUrls).containsExactly(
            "https://creativecommons.org/publicdomain/zero/1.0/",
            "https://commons.wikimedia.org/wiki/File:Lagoon_in_curved_sanddunes%2C_Len%C3%A7%C3%B3is_Maranhenses.jpg",
            "https://commons.wikimedia.org/wiki/File:Sand_dunes_before_sunset%2C_Len%C3%A7%C3%B3is_Maranhenses.jpg",
        ).inOrder()
        eventsRecorder.assertSingle(ChatThemeEvent.Cancel)
    }

    @Test
    fun `the licence of a photo with a bundled notice opens the notice in the app, not a link`() = runAndroidComposeUiTest<ComponentActivity> {
        val wolf = ChatArtwork.PhotoManedWolfSmiling
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        setContent {
            CompositionLocalProvider(LocalUnavailableArtworks provides emptySet()) {
                ChatThemeView(
                    state = aChatThemeState(showsPhotoCredits = true, eventSink = eventsRecorder),
                    onBackClick = EnsureNeverCalled(),
                    onOpenUrl = EnsureNeverCalledWithParam(),
                )
            }
        }
        val wolfName = activity!!.getString(wolf.nameRes)
        onNode(hasScrollToIndexAction()).performScrollToNode(hasText(wolfName))
        onNodeWithContentDescription("$wolfName, All rights reserved")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        eventsRecorder.assertSingle(ChatThemeEvent.OpenLicenceNotice(requireNotNull(wolf.credit(isLight = true))))
    }

    @Test
    fun `the credit line of a photo with a bundled notice opens the notice, in the preview and the bubble picker`() =
        runAndroidComposeUiTest<ComponentActivity> {
            val wolf = ChatArtwork.PhotoManedWolfSmiling
            val eventsRecorder = EventsRecorder<ChatThemeEvent>()
            var state by mutableStateOf(aChatThemeState(current = oceanTeal, preview = ChatThemePreview(wolf.theme, wolf.theme), eventSink = eventsRecorder))
            setContent {
                CompositionLocalProvider(LocalUnavailableArtworks provides emptySet()) {
                    ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam())
                }
            }
            val creditLine = hasText("Foto: Gabriel Bonfa · All rights reserved") and hasClickAction()
            onNode(creditLine).performClick()
            state = aChatThemeState(current = wolf.theme, page = ChatThemePage.BubblePicker(selection = ChatBubbleColor.Green), eventSink = eventsRecorder)
            onNode(creditLine).performClick()
            val opened = ChatThemeEvent.OpenLicenceNotice(requireNotNull(wolf.credit(isLight = true)))
            eventsRecorder.assertList(listOf(opened, opened))
        }

    @Test
    fun `the licence notice shows its heading, the credit, the copyright, the licence and its text, over the photo credits`() =
        runAndroidComposeUiTest<ComponentActivity> {
            val credit = requireNotNull(ChatArtwork.PhotoManedWolfSmiling.credit(isLight = true))
            setChatThemeView(aChatThemeState(showsPhotoCredits = true, licenceNoticeCredit = credit, eventSink = EventsRecorder(expectEvents = false)))
            val context: Context = activity!!
            val heading = onNode(hasText("Photo licence") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertIsDisplayed()
            val body = listOf(
                "Foto: Gabriel Bonfa",
                "Copyright 2025 Gabriel Bonfa",
                "All rights reserved",
                context.getString(R.string.gua_chat_theme_photo_licence_notice_bonfa),
            ).map { onNodeWithText(it).assertIsDisplayed() }
            val tops = (listOf(heading) + body).map { it.getUnclippedBoundsInRoot().top }
            assertThat(tops).isInStrictOrder()
            onNodeWithText(context.getString(R.string.gua_chat_theme_photo_credits)).assertDoesNotExist()
        }

    @Test
    fun `the licence notice closes with its close button and with back`() = runAndroidComposeUiTest<ComponentActivity> {
        val eventsRecorder = EventsRecorder<ChatThemeEvent>()
        val credit = requireNotNull(ChatArtwork.PhotoManedWolfSmiling.credit(isLight = true))
        setChatThemeView(aChatThemeState(licenceNoticeCredit = credit, eventSink = eventsRecorder))
        onNodeWithContentDescription(activity!!.getString(CommonStrings.action_close)).performClick()
        pressBackKey()
        eventsRecorder.assertList(listOf(ChatThemeEvent.Cancel, ChatThemeEvent.Cancel))
    }

    @Test
    @Config(qualifiers = "w411dp-h480dp")
    fun `the photo credits and the bubble picker come back from the licence notice scrolled where they were`() = runAndroidComposeUiTest<ComponentActivity> {
        val wolf = ChatArtwork.PhotoManedWolfSmiling
        val credit = requireNotNull(wolf.credit(isLight = true))
        val credits = aChatThemeState(showsPhotoCredits = true, eventSink = EventsRecorder(expectEvents = false))
        val picker = aChatThemeState(
            current = wolf.theme,
            page = ChatThemePage.BubblePicker(selection = ChatBubbleColor.Green),
            eventSink = EventsRecorder(expectEvents = false),
        )
        var state by mutableStateOf(credits)
        setContent {
            CompositionLocalProvider(LocalUnavailableArtworks provides emptySet()) {
                ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam())
            }
        }
        val scroller = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        fun scrolled() = onNode(scroller).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        val wolfLicence = hasContentDescription("${activity!!.getString(wolf.nameRes)}, All rights reserved")
        val noticeHeading = hasText("Photo licence") and isHeading()
        onNode(scroller).performScrollToNode(wolfLicence)
        val creditsScrolled = scrolled()
        assertThat(creditsScrolled).isGreaterThan(0f)
        state = credits.copy(licenceNoticeCredit = credit)
        onNode(noticeHeading).assertIsDisplayed()
        state = credits
        onNode(wolfLicence).assertIsDisplayed()
        assertThat(scrolled()).isEqualTo(creditsScrolled)

        state = picker
        onNode(scroller).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        val pickerScrolled = scrolled()
        assertThat(pickerScrolled).isGreaterThan(0f)
        state = picker.copy(licenceNoticeCredit = credit)
        onNode(noticeHeading).assertIsDisplayed()
        state = picker
        assertThat(scrolled()).isEqualTo(pickerScrolled)
    }

    @Test
    @Config(qualifiers = "w411dp-h480dp")
    fun `the gallery and the wallpaper picker come back from a preview scrolled where they were, and a reopened picker starts at the top`() =
        runAndroidComposeUiTest<ComponentActivity> {
            val gallery = aChatThemeState(eventSink = EventsRecorder(expectEvents = false))
            val picker = gallery.copy(page = ChatThemePage.WallpaperPicker)
            val mint = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Mint))
            var state by mutableStateOf(gallery)
            setContent { ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam()) }
            val screen = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
            val rows = hasScrollToIndexAction()
            fun positions() = listOf(
                onNode(screen).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value(),
                onAllNodes(rows).onLast().fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value(),
            )
            val start = listOf(0f, 0f)
            val scrolled = listOf(gallery, picker).map { opened ->
                state = opened
                assertThat(positions()).isEqualTo(start)
                onNode(screen).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 600f) }
                onAllNodes(rows).onLast().performScrollToIndex(3)
                val before = positions()
                before.forEach { assertThat(it).isGreaterThan(0f) }
                state = opened.copy(preview = ChatThemePreview(shown = mint, saved = mint))
                onAllNodes(rows).assertCountEquals(0)
                state = opened
                assertThat(positions()).isEqualTo(before)
                before
            }
            state = gallery
            assertThat(positions()).isEqualTo(scrolled.first())
            state = picker
            assertThat(positions()).isEqualTo(start)
        }

    @Test
    fun `the note under the light and dark toggle shows in the preview and the photo editor, and is read once with the toggle`() =
        runAndroidComposeUiTest<ComponentActivity> {
            var state by mutableStateOf(aChatThemeState(preview = ChatThemePreview(oceanTeal, oceanTeal)))
            setContent { ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam()) }
            val context: Context = activity!!
            val note = context.getString(R.string.gua_chat_background_preview_appearance_note)
            listOf(aChatThemeState(preview = ChatThemePreview(oceanTeal, oceanTeal)), aChatThemeState(photoDraft = aChatBackgroundPhotoDraft())).forEach {
                state = it
                val shownNote = onNodeWithText(note).assertIsDisplayed().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
                val toggle = onNode(hasContentDescription(note))
                    .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
                    .assert(hasAnyDescendant(hasText(context.getString(R.string.gua_chat_background_preview_light))))
                    .assert(hasAnyDescendant(hasText(context.getString(R.string.gua_chat_background_preview_dark))))
                assertThat(toggle.fetchSemanticsNode().config.isMergingSemanticsOfDescendants).isTrue()
                assertThat(shownNote.getUnclippedBoundsInRoot().top).isAtLeast(toggle.getUnclippedBoundsInRoot().bottom)
            }
            val dim = onNodeWithText(context.getString(R.string.gua_chat_background_dim)).getUnclippedBoundsInRoot()
            assertThat(onNodeWithText(note).getUnclippedBoundsInRoot().bottom).isAtMost(dim.top)
        }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "pt-rBR-w320dp-h568dp", fontScale = 2f)
    fun `with the largest text on a small phone the preview keeps Set and Cancel whole and part of the preview in view, and its note scrolls into view`() =
        runAndroidComposeUiTest<ComponentActivity> {
            // The longest credit line of all the photos.
            val wolf = ChatArtwork.PhotoManedWolfStanding.theme
            setChatThemeView(aChatThemeState(preview = ChatThemePreview(wolf, wolf), eventSink = EventsRecorder(expectEvents = false)))
            assertControlsFit(hasText("Gil Myers", substring = true), R.string.gua_chat_theme_action_set_theme, CommonStrings.action_cancel)
        }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "pt-rBR-w320dp-h568dp", fontScale = 2f)
    fun `with the largest text on a small phone the photo editor keeps Set whole and part of the photo in view, and its note scrolls into view`() =
        runAndroidComposeUiTest<ComponentActivity> {
            val draft = aChatBackgroundPhotoDraft()
            setChatThemeView(aChatThemeState(mode = ChatThemeMode.Default, photoDraft = draft, eventSink = EventsRecorder(expectEvents = false)))
            val note = activity!!.getString(R.string.gua_chat_background_preview_appearance_note)
            assertControlsFit(hasContentDescription(note), R.string.gua_chat_theme_action_set)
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
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "fr-w320dp-h1500dp")
    fun `on a narrow screen the light and dark toggle of a live artwork's preview takes the full width`() = runAndroidComposeUiTest<ComponentActivity> {
        val toggle = setLiveArtworkPreviewToggle()
        runOnIdle {
            assertThat(toggle.width).isWithin(1f).of(with(density) { (320 - 2 * 16).dp.toPx() })
        }
    }
}

/** Hands [block] every wallpaper file as Coil loads it, with where it came from. */
@OptIn(DelicateCoilApi::class)
private fun AndroidComposeUiTest<ComponentActivity>.recordingLoadedFiles(block: (MutableList<Pair<String, DataSource>>) -> Unit) {
    val loaded = CopyOnWriteArrayList<Pair<String, DataSource>>()
    SingletonImageLoader.setUnsafe(
        ImageLoader.Builder(activity!!)
            .eventListener(object : EventListener() {
                override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                    loaded += request.data.toString().substringAfterLast('/') to result.dataSource
                }
            })
            .build()
    )
    try {
        block(loaded)
    } finally {
        SingletonImageLoader.reset()
    }
}

private val hasLiveThumbnails = SemanticsMatcher.keyIsDefined(LiveThumbnailsKey)

private fun AndroidComposeUiTest<ComponentActivity>.liveThumbnails(): LiveThumbnails =
    onNode(hasLiveThumbnails).fetchSemanticsNode().config[LiveThumbnailsKey]

private fun List<ChatTheme>.liveArtworks() = map { (it.background as ChatBackground.Art).artwork }.filter { it.isLive }

/** Shaders compile on another thread, in real time. */
private fun AndroidComposeUiTest<ComponentActivity>.awaitDrawnFrame() {
    val before = liveThumbnails().drawnFrames
    waitUntil(timeoutMillis = 10_000) {
        mainClock.advanceTimeByFrame()
        liveThumbnails().drawnFrames > before
    }
}

private fun AndroidComposeUiTest<ComponentActivity>.drawnFramesIn(millis: Long): Int {
    val before = liveThumbnails().drawnFrames
    mainClock.advanceTimeBy(millis)
    return liveThumbnails().drawnFrames - before
}

/** As the system does when the notification shade or another window takes the focus. */
private fun AndroidComposeUiTest<ComponentActivity>.setWindowFocused(isFocused: Boolean) {
    Shadow.extract<ShadowViewRootImpl>(activity!!.window.decorView.parent).callWindowFocusChanged(isFocused)
}

private fun AndroidComposeUiTest<ComponentActivity>.assertStartsNothingWhileDragging(node: SemanticsNodeInteraction, direction: Offset) {
    node.performTouchInput {
        down(center)
        moveBy(direction * (viewConfiguration.touchSlop + 10f))
    }
    assertThat(liveThumbnails().canStart).isFalse()
    node.performTouchInput { up() }
    waitForIdle()
    assertThat(liveThumbnails().canStart).isTrue()
}

/** The row of the photos, whichever of them it shows. */
private fun AndroidComposeUiTest<ComponentActivity>.photosRow(): SemanticsNodeInteraction {
    val names = ChatArtwork.photos.map { hasContentDescription(activity!!.getString(it.nameRes), substring = true) }
    return onNode(hasScrollToIndexAction() and hasAnyDescendant(names.reduce { any, name -> any or name }))
}

/**
 * Asserts that [topControl], the first of the controls, leaves the top bar's title and back button and at least
 * [MIN_FRAME_ABOVE_CONTROLS] of the preview above it, that the note scrolls into view, and that each button labelled in
 * [buttonRes] stays whole on screen.
 */
private fun AndroidComposeUiTest<ComponentActivity>.assertControlsFit(topControl: SemanticsMatcher, @StringRes vararg buttonRes: Int) {
    val context: Context = activity!!
    val title = onNode(isHeading()).assertIsDisplayed().getUnclippedBoundsInRoot()
    val back = onNodeWithContentDescription(context.getString(CommonStrings.action_back)).assertIsDisplayed().getUnclippedBoundsInRoot()
    val topBarBottom = maxOf(title.bottom, back.bottom)
    assertWithMessage("preview shown between the top bar and the controls")
        .that(onNode(topControl).getUnclippedBoundsInRoot().top - topBarBottom)
        .isAtLeast(MIN_FRAME_ABOVE_CONTROLS)
    onNodeWithText(context.getString(R.string.gua_chat_background_preview_appearance_note)).performScrollTo().assertIsDisplayed()
    buttonRes.forEach { res ->
        val label = context.getString(res)
        val button = onNode(hasText(label) and hasClickAction()).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertWithMessage(label).that(button.bottom).isAtMost(onRoot().getUnclippedBoundsInRoot().bottom)
        assertWithMessage(label).that(button.height).isAtLeast(48.dp)
    }
}

// The layout keeps 160 dp from the top bar's bottom edge to the controls' background; this is measured from the title or the
// back button to the first control, which is a little further apart.
private val MIN_FRAME_ABOVE_CONTROLS = 140.dp

/** The bounds of the title and of its button. */
private fun AndroidComposeUiTest<ComponentActivity>.photographyHeader(): Pair<Rect, Rect> {
    fun bounds(@StringRes res: Int) = onNodeWithText(activity!!.getString(res)).fetchSemanticsNode().boundsInRoot
    return bounds(R.string.gua_chat_theme_section_photos) to bounds(R.string.gua_chat_theme_photo_credits)
}

private fun AndroidComposeUiTest<ComponentActivity>.scrollToAndClickTile(@StringRes res: Int) {
    onNode(hasContentDescription(activity!!.getString(res)) and hasClickAction()).performScrollTo().performClick()
}

/** Shows a live artwork's dark preview, whose selected label is the longer one; returns the toggle's bounds. */
private fun AndroidComposeUiTest<ComponentActivity>.setLiveArtworkPreviewToggle(): Rect {
    val glassDrops = ChatArtwork.GlassDrops.theme
    val preview = ChatThemePreview(glassDrops, glassDrops, isDarkPreview = true)
    setChatThemeView(aChatThemeState(preview = preview, eventSink = EventsRecorder(expectEvents = false)))
    val light = onNodeWithText(activity!!.getString(R.string.gua_chat_background_preview_light)).fetchSemanticsNode().boundsInRoot
    val dark = onNodeWithText(activity!!.getString(R.string.gua_chat_background_preview_dark)).fetchSemanticsNode().boundsInRoot
    return Rect(light.left, minOf(light.top, dark.top), dark.right, maxOf(light.bottom, dark.bottom))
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
