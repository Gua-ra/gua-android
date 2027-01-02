/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)

package io.element.android.features.expressions.impl.panel

import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.sticker.OwnSticker
import io.element.android.features.expressions.api.sticker.StickerImage
import io.element.android.features.expressions.api.sticker.StickerLibrary
import io.element.android.features.expressions.impl.R
import io.element.android.libraries.emoji.api.picker.NoOpEmojiPickerRenderer
import io.element.android.libraries.matrixmedia.test.RecordingImageLoader
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import io.element.android.features.expressions.api.R as ApiR

/** Native graphics are required for realistic text metrics. Legacy mode measures lines at about twice their device height. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StickersTabViewTest : RobolectricTest() {
    private val imageLoader by lazy { RecordingImageLoader(RuntimeEnvironment.getApplication()).imageLoader }
    private val search = TextFieldState()

    private val dog = aStickerImage("dog")
    private val cat = aStickerImage("cat")
    private val libraryWithCat = StickerLibrary(favourites = emptyList(), stickers = listOf(OwnSticker("scat", cat, 1)))

    private val tabs = hasText(string(R.string.gua_expressions_tab_emoji))
    private val createSticker = hasContentDescription(string(R.string.gua_stickers_create))
    private val recentHeader = hasText(string(R.string.gua_stickers_section_recent))
    private val favouritesHeader = hasText(string(R.string.gua_stickers_section_favourites))
    private val mineHeader = hasText(string(R.string.gua_stickers_section_mine))
    private val mineShortcut = hasContentDescription(string(R.string.gua_stickers_section_mine))

    @Before
    fun setImageLoader() {
        SingletonImageLoader.setUnsafe(imageLoader)
    }

    @After
    fun resetImageLoader() {
        SingletonImageLoader.reset()
    }

    @Test
    fun `hides the tabs and shortcuts on small screens to keep results visible above the search keyboard`() = runAndroidComposeUiTest<ComponentActivity> {
        // Height available to the panel above the keyboard on a 360 x 640 dp screen.
        setPanel(height = 166.dp, recents = listOf(dog), library = libraryWithCat)
        openSearchKeyboard()
        searchFor("cat")

        onNode(mineHeader).assertIsDisplayed()
        assertThat(visibleHeight(cat)).isAtLeast(40f)
        onNode(tabs).assertDoesNotExist()
        onNode(mineShortcut).assertDoesNotExist()

        showKeyboard(false)
        onNode(tabs).assertExists()
        onNode(mineShortcut).assertExists()
    }

    @Test
    fun `hides only the shortcuts while the search keyboard is open when a full sticker fits below the tabs`() = runAndroidComposeUiTest<ComponentActivity> {
        setPanel(height = 260.dp, recents = listOf(dog), library = libraryWithCat)
        openSearchKeyboard()
        searchFor("cat")

        assertThat(visibleHeight(cat)).isEqualTo(72f)
        onNode(tabs).assertIsDisplayed()
        onNode(mineShortcut).assertDoesNotExist()
    }

    @Test
    fun `hides the Create sticker tile and sections without matches while searching`() = runAndroidComposeUiTest<ComponentActivity> {
        setPanel(recents = listOf(dog), library = libraryWithCat)
        onNode(createSticker).assertIsDisplayed()

        searchFor("cat")
        onNode(mineHeader).assertIsDisplayed()
        onNode(recentHeader).assertDoesNotExist()
        onNode(createSticker).assertDoesNotExist()

        searchFor("horse")
        onNode(hasText(string(R.string.gua_stickers_none_found))).assertIsDisplayed()
        onNode(mineHeader).assertDoesNotExist()
        onNode(recentHeader).assertDoesNotExist()
        onNode(createSticker).assertDoesNotExist()
    }

    @Test
    fun `scrolls back to the first section when the search is cleared`() = runAndroidComposeUiTest<ComponentActivity> {
        val cats = List(size = 12) { OwnSticker("s$it", aStickerImage("cat$it"), it.toLong()) }
        setPanel(height = 300.dp, recents = listOf(dog), library = StickerLibrary(favourites = emptyList(), stickers = cats))
        searchFor("cat")
        onNode(mineHeader).assertIsDisplayed()

        runOnIdle { search.clearText() }
        waitForIdle()
        onNode(recentHeader).assertIsDisplayed()
        onNode(createSticker).assertIsDisplayed()
    }

    @Test
    fun `scrolls to a section in the search results when its shortcut is tapped`() = runAndroidComposeUiTest<ComponentActivity> {
        val cats = List(size = 12) { aStickerImage("cat$it") }
        setPanel(height = 300.dp, recents = cats, library = StickerLibrary(favourites = cats, stickers = emptyList()))
        searchFor("cat")
        onNode(favouritesHeader).assertDoesNotExist()

        onNode(hasContentDescription(string(R.string.gua_stickers_section_favourites)) and hasClickAction()).performClick()
        waitForIdle()
        onNode(favouritesHeader).assertIsDisplayed()
    }

    private fun string(id: Int, vararg args: Any): String = RuntimeEnvironment.getApplication().getString(id, *args)

    private fun AndroidComposeUiTest<ComponentActivity>.visibleHeight(sticker: StickerImage): Float =
        onNode(hasContentDescription(string(ApiR.string.gua_a11y_sticker, sticker.body!!))).fetchSemanticsNode().boundsInRoot.height / density.density

    private fun AndroidComposeUiTest<ComponentActivity>.searchFor(query: String) {
        runOnIdle { search.setTextAndPlaceCursorAtEnd(query) }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.openSearchKeyboard() {
        onNode(hasSetTextAction()).performClick()
        showKeyboard(true)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.showKeyboard(isVisible: Boolean) {
        runOnIdle {
            ViewCompat.dispatchApplyWindowInsets(
                activity!!.window.decorView,
                WindowInsetsCompat.Builder()
                    .setVisible(WindowInsetsCompat.Type.ime(), isVisible)
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, if (isVisible) 260 else 0))
                    .build()
            )
        }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setPanel(height: Dp = 400.dp, recents: List<StickerImage>, library: StickerLibrary) {
        setContent {
            ExpressionPanelView(
                state = aDefaultExpressionPanelState(
                    stickerSections = StickerSections.build(recents, library, packs = emptyList(), query = search.text.toString()),
                ).copy(stickerSearch = search),
                heights = PanelHeights(opening = height, expanded = height),
                emojiPickerRenderer = NoOpEmojiPickerRenderer,
                gifImageLoader = imageLoader,
            )
        }
    }
}
