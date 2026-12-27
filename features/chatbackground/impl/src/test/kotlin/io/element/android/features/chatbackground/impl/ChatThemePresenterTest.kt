/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.chatbackground.impl

import android.net.Uri
import app.cash.molecule.RecompositionMode
import app.cash.molecule.moleculeFlow
import app.cash.turbine.TurbineTestContext
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundPreset
import io.element.android.libraries.chatbackground.api.ChatBubbleColor
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.chatbackground.api.ChatThemeEdit
import io.element.android.libraries.chatbackground.test.FakeChatBackgroundPhotoProcessor
import io.element.android.libraries.chatbackground.test.FakeChatBackgroundService
import io.element.android.libraries.chatbackground.test.FakeChatThemeSetting
import io.element.android.libraries.chatbackground.test.aChatBackgroundPhotoUpload
import io.element.android.libraries.chatbackground.test.aLocalPhoto
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarDispatcher
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.media.MediaPreviewConfig
import io.element.android.libraries.matrix.api.media.MediaPreviewValue
import io.element.android.libraries.matrix.api.room.CHAT_BACKGROUND_EVENT_TYPE
import io.element.android.libraries.matrix.api.room.StateEventType
import io.element.android.libraries.matrix.api.room.join.JoinRule
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.media.FakeMediaPreviewService
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import io.element.android.libraries.matrix.test.room.FakeJoinedRoom
import io.element.android.libraries.matrix.test.room.aRoomInfo
import io.element.android.libraries.matrix.test.room.powerlevels.FakeRoomPermissions
import io.element.android.libraries.matrix.ui.chatbackground.aChatBackgroundPhoto
import io.element.android.libraries.mediapickers.test.FakePickerProvider
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatThemePresenterTest : RobolectricTest() {
    @get:Rule
    val warmUpRule = WarmUpRule()

    private val aPhotoUri: Uri = Uri.parse("content://photos/1")
    private val auroraGreen = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Aurora), ChatBubbleColor.Green)
    private val sunsetPink = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Sunset), ChatBubbleColor.Pink)
    private val unknownArtContent = """{"art":"future-artwork","bubble":"teal","fallback_preset":"ocean","kind":"art","v":1}"""
    private val hologramContent = """{"kind":"hologram","v":1}"""

    @Test
    fun `chat mode starts on the chat's own theme and knows the default`() = runTest {
        val presenter = createChatPresenter(service = FakeChatBackgroundService(auroraGreen), setting = FakeChatThemeSetting(sunsetPink))

        presenter.test {
            val state = consumeItemsUntilPredicate { it.canChange }.last()
            assertThat(state.mode).isEqualTo(ChatThemeMode.Chat)
            assertThat(state.current).isEqualTo(auroraGreen)
            assertThat(state.defaultTheme).isEqualTo(sunsetPink)
            assertThat(state.defaultTile).isEqualTo(sunsetPink)
            assertThat(state.page).isEqualTo(ChatThemePage.Gallery)
            assertThat(state.preview).isNull()
        }
    }

    @Test
    fun `default mode edits the personal default and its first tile is the stock look`() = runTest {
        val presenter = createDefaultPresenter(setting = FakeChatThemeSetting(sunsetPink))

        presenter.test {
            val state = awaitItem()
            assertThat(state.mode).isEqualTo(ChatThemeMode.Default)
            assertThat(state.current).isEqualTo(sunsetPink)
            assertThat(state.canChange).isTrue()
            assertThat(state.defaultTile).isEqualTo(ChatTheme.STOCK)
        }
    }

    @Test
    fun `choosing a tile previews it first, and saving it sets the chat theme and goes back to the gallery`() = runTest {
        val service = FakeChatBackgroundService()
        val presenter = createChatPresenter(service = service)

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.SelectTheme(auroraGreen))
            val previewing = awaitItem()
            assertThat(previewing.preview).isEqualTo(ChatThemePreview(shown = auroraGreen, saved = auroraGreen))
            assertThat(service.sentThemes).isEmpty()
            previewing.eventSink(ChatThemeEvent.SetDarkPreview(true))
            assertThat(awaitItem().preview?.isDarkPreview).isTrue()
            previewing.eventSink(ChatThemeEvent.Save)
            val saved = consumeItemsUntilPredicate { it.preview == null && it.current == auroraGreen }.last()
            assertThat(saved.action).isEqualTo(AsyncAction.Uninitialized)
            assertThat(saved.page).isEqualTo(ChatThemePage.Gallery)
        }
        assertThat(service.sentThemes).containsExactly(auroraGreen)
    }

    @Test
    fun `cancelling the preview saves nothing`() = runTest {
        val service = FakeChatBackgroundService()
        val presenter = createChatPresenter(service = service)

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.SelectTheme(auroraGreen))
            awaitItem().eventSink(ChatThemeEvent.Cancel)
            assertThat(awaitItem().preview).isNull()
        }
        assertThat(service.sentThemes).isEmpty()
    }

    @Test
    fun `the Default tile of a chat previews the personal default and removes the chat's theme`() = runTest {
        val service = FakeChatBackgroundService(auroraGreen)
        val presenter = createChatPresenter(service = service, setting = FakeChatThemeSetting(sunsetPink))

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.SelectDefault)
            val previewing = awaitItem()
            assertThat(previewing.preview).isEqualTo(ChatThemePreview(shown = sunsetPink, saved = ChatTheme.STOCK))
            previewing.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.current == ChatTheme.STOCK && it.preview == null }
        }
        assertThat(service.sentThemes).containsExactly(ChatTheme.STOCK)
    }

    @Test
    fun `previewing the theme the chat already has saves nothing`() = runTest {
        val service = FakeChatBackgroundService(auroraGreen)
        val presenter = createChatPresenter(service = service)

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.SelectTheme(auroraGreen))
            awaitItem().eventSink(ChatThemeEvent.Save)
            expectNoEvents()
        }
        assertThat(service.sentThemes).isEmpty()
    }

    @Test
    fun `the Default tile of a chat without a theme saves nothing`() = runTest {
        val service = FakeChatBackgroundService()
        val presenter = createChatPresenter(service = service, setting = FakeChatThemeSetting(sunsetPink))

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.SelectDefault)
            awaitItem().eventSink(ChatThemeEvent.Save)
            expectNoEvents()
        }
        assertThat(service.sentThemes).isEmpty()
    }

    @Test
    fun `no wallpaper for a chat without a wallpaper saves nothing`() = runTest {
        val service = FakeChatBackgroundService(ChatTheme(bubble = ChatBubbleColor.Green))
        val presenter = createChatPresenter(service = service)

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            awaitItem().eventSink(ChatThemeEvent.SelectWallpaper(ChatBackground.None))
            awaitItem().eventSink(ChatThemeEvent.Save)
            expectNoEvents()
        }
        assertThat(service.sentThemes).isEmpty()
    }

    @Test
    fun `the Classic tile of the default previews the stock look and clears the default`() = runTest {
        val setting = FakeChatThemeSetting(sunsetPink)
        val presenter = createDefaultPresenter(setting = setting)

        presenter.test {
            awaitItem().eventSink(ChatThemeEvent.SelectDefault)
            val previewing = awaitItem()
            assertThat(previewing.preview).isEqualTo(ChatThemePreview(shown = ChatTheme.STOCK, saved = ChatTheme.STOCK))
            previewing.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.current == ChatTheme.STOCK && it.preview == null }
        }
        assertThat(setting.sentThemes).containsExactly(ChatTheme.STOCK)
    }

    @Test
    fun `a tile saved in default mode sets the personal default`() = runTest {
        val setting = FakeChatThemeSetting()
        val presenter = createDefaultPresenter(setting = setting)

        presenter.test {
            awaitItem().eventSink(ChatThemeEvent.SelectTheme(sunsetPink))
            awaitItem().eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.current == sunsetPink && it.preview == null }
        }
        assertThat(setting.sentThemes).containsExactly(sunsetPink)
    }

    @Test
    fun `the bubble picker starts on the current bubble and saves the chosen one with the wallpaper unchanged`() = runTest {
        val service = FakeChatBackgroundService(auroraGreen)
        val presenter = createChatPresenter(service = service)

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.OpenBubblePicker)
            val picking = awaitItem()
            assertThat(picking.page).isEqualTo(ChatThemePage.BubblePicker(selection = ChatBubbleColor.Green))
            picking.eventSink(ChatThemeEvent.SelectBubble(null))
            val standard = awaitItem()
            assertThat(standard.page).isEqualTo(ChatThemePage.BubblePicker(selection = null))
            standard.eventSink(ChatThemeEvent.SelectBubble(ChatBubbleColor.Purple))
            awaitItem().eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.page == ChatThemePage.Gallery && it.current == auroraGreen.copy(bubble = ChatBubbleColor.Purple) }
        }
        assertThat(service.sentThemes).containsExactly(auroraGreen.copy(bubble = ChatBubbleColor.Purple))
    }

    @Test
    fun `an artwork tile saves its bubble pair`() = runTest {
        val service = FakeChatBackgroundService()
        val presenter = createChatPresenter(service = service)
        val glassDrops = ChatArtwork.GlassDrops.theme

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.SelectTheme(glassDrops))
            awaitItem().eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.preview == null && it.current == glassDrops }
        }
        assertThat(glassDrops.bubbleDark).isEqualTo(ChatBubbleColor.Pink)
        assertThat(service.sentThemes).containsExactly(glassDrops)
    }

    @Test
    fun `the bubble picker starts on the bubble pair, and a chosen bubble clears the dark one`() = runTest {
        val service = FakeChatBackgroundService(ChatArtwork.GlassDrops.theme)
        val presenter = createChatPresenter(service = service)

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.OpenBubblePicker)
            val picking = awaitItem()
            assertThat(picking.page).isEqualTo(ChatThemePage.BubblePicker(selection = ChatBubbleColor.Purple, selectionDark = ChatBubbleColor.Pink))
            picking.eventSink(ChatThemeEvent.SelectBubble(ChatBubbleColor.Purple))
            val chosen = awaitItem()
            assertThat(chosen.page).isEqualTo(ChatThemePage.BubblePicker(selection = ChatBubbleColor.Purple))
            chosen.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.page == ChatThemePage.Gallery && it.current.bubbleDark == null }
        }
        assertThat(service.sentThemes).containsExactly(ChatTheme(ChatBackground.Art(ChatArtwork.GlassDrops), ChatBubbleColor.Purple))
    }

    @Test
    fun `keeping the bubble pair in the bubble picker sends nothing`() = runTest {
        val service = FakeChatBackgroundService(ChatArtwork.GlassDrops.theme)
        val presenter = createChatPresenter(service = service)

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.OpenBubblePicker)
            val picking = awaitItem()
            assertThat(picking.canSave(ChatArtwork.GlassDrops.theme, isPickerChoice = true)).isFalse()
            picking.eventSink(ChatThemeEvent.Save)
            expectNoEvents()
        }
        assertThat(service.sentThemes).isEmpty()
    }

    @Test
    fun `a wallpaper chosen in the picker keeps the bubble pair`() = runTest {
        val service = FakeChatBackgroundService(ChatArtwork.PalmCoast.theme)
        val presenter = createChatPresenter(service = service)
        val azulejo = ChatBackground.Art(ChatArtwork.Azulejo)
        val expected = ChatTheme(azulejo, ChatBubbleColor.Orange, ChatBubbleColor.Blue)

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            awaitItem().eventSink(ChatThemeEvent.SelectWallpaper(azulejo))
            val previewing = awaitItem()
            assertThat(previewing.preview).isEqualTo(ChatThemePreview(shown = expected, saved = expected))
            previewing.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.preview == null && it.current == expected }
        }
        assertThat(service.sentThemes).containsExactly(expected)
    }

    @Test
    fun `a wallpaper is previewed with the current bubble and saved with the bubble unchanged`() = runTest {
        val service = FakeChatBackgroundService(auroraGreen)
        val presenter = createChatPresenter(service = service)
        val dawn = ChatBackground.Preset(ChatBackgroundPreset.Dawn)

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            val picking = awaitItem()
            assertThat(picking.page).isEqualTo(ChatThemePage.WallpaperPicker)
            picking.eventSink(ChatThemeEvent.SelectWallpaper(dawn))
            val previewing = awaitItem()
            assertThat(previewing.preview?.shown).isEqualTo(ChatTheme(dawn, ChatBubbleColor.Green))
            previewing.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.page == ChatThemePage.Gallery && it.preview == null && it.current == ChatTheme(dawn, ChatBubbleColor.Green) }
        }
        assertThat(service.sentThemes).containsExactly(ChatTheme(dawn, ChatBubbleColor.Green))
    }

    @Test
    fun `no wallpaper keeps a coloured bubble, and without one it removes the theme`() = runTest {
        val service = FakeChatBackgroundService(auroraGreen)
        val presenter = createChatPresenter(service = service)

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            awaitItem().eventSink(ChatThemeEvent.SelectWallpaper(ChatBackground.None))
            awaitItem().eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.current == ChatTheme(bubble = ChatBubbleColor.Green) }
        }
        assertThat(service.sentThemes).containsExactly(ChatTheme(bubble = ChatBubbleColor.Green))
    }

    @Test
    fun `a chat following the default starts the pickers from it`() = runTest {
        val service = FakeChatBackgroundService()
        val presenter = createChatPresenter(service = service, setting = FakeChatThemeSetting(sunsetPink))
        val dawn = ChatBackground.Preset(ChatBackgroundPreset.Dawn)

        presenter.test {
            val loaded = consumeItemsUntilPredicate { it.canChange && it.defaultTheme == sunsetPink }.last()
            assertThat(loaded.baseTheme).isEqualTo(sunsetPink)
            loaded.eventSink(ChatThemeEvent.OpenBubblePicker)
            val picking = awaitItem()
            assertThat(picking.page).isEqualTo(ChatThemePage.BubblePicker(selection = ChatBubbleColor.Pink))
            picking.eventSink(ChatThemeEvent.Cancel)
            awaitItem().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            awaitItem().eventSink(ChatThemeEvent.SelectWallpaper(dawn))
            val previewing = awaitItem()
            val dawnPink = ChatTheme(dawn, ChatBubbleColor.Pink)
            assertThat(previewing.preview).isEqualTo(ChatThemePreview(shown = dawnPink, saved = dawnPink))
            previewing.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.preview == null && it.current == ChatTheme(dawn, ChatBubbleColor.Pink) }
        }
        assertThat(service.sentThemes).containsExactly(ChatTheme(dawn, ChatBubbleColor.Pink))
    }

    @Test
    fun `keeping what a picker starts from sends nothing, while a tile can still pin the default`() = runTest {
        val service = FakeChatBackgroundService()
        val presenter = createChatPresenter(service = service, setting = FakeChatThemeSetting(sunsetPink))

        presenter.test {
            consumeItemsUntilPredicate { it.canChange && it.defaultTheme == sunsetPink }.last().eventSink(ChatThemeEvent.OpenBubblePicker)
            val picking = awaitItem()
            assertThat(picking.canSave(sunsetPink, isPickerChoice = true)).isFalse()
            picking.eventSink(ChatThemeEvent.Save)
            picking.eventSink(ChatThemeEvent.Cancel)
            awaitItem().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            awaitItem().eventSink(ChatThemeEvent.SelectWallpaper(sunsetPink.background))
            val previewing = awaitItem()
            assertThat(previewing.preview?.saved).isEqualTo(sunsetPink)
            previewing.eventSink(ChatThemeEvent.Save)
            previewing.eventSink(ChatThemeEvent.Cancel)
            awaitItem().eventSink(ChatThemeEvent.Cancel)
            val gallery = awaitItem()
            assertThat(gallery.page).isEqualTo(ChatThemePage.Gallery)
            assertThat(service.sentThemes).isEmpty()
            gallery.eventSink(ChatThemeEvent.SelectTheme(sunsetPink))
            awaitItem().eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.preview == null && it.current == sunsetPink }
        }
        assertThat(service.sentThemes).containsExactly(sunsetPink)
    }

    @Test
    fun `Standard on a chat without a theme of its own sends nothing`() = runTest {
        val service = FakeChatBackgroundService()
        val presenter = createChatPresenter(service = service, setting = FakeChatThemeSetting(ChatTheme(aChatBackgroundPhoto(), ChatBubbleColor.Blue)))

        presenter.test {
            consumeItemsUntilPredicate { it.canChange && it.defaultTheme.bubble == ChatBubbleColor.Blue }.last().eventSink(ChatThemeEvent.OpenBubblePicker)
            awaitItem().eventSink(ChatThemeEvent.SelectBubble(null))
            val standard = awaitItem()
            assertThat(standard.canSave(ChatTheme.STOCK, isPickerChoice = true)).isFalse()
            standard.eventSink(ChatThemeEvent.Save)
            expectNoEvents()
            assertThat(standard.page).isEqualTo(ChatThemePage.BubblePicker(selection = null))
        }
        assertThat(service.sentThemes).isEmpty()
    }

    @Test
    fun `the default photo never goes into a chat`() = runTest {
        val service = FakeChatBackgroundService()
        val defaultPhoto = ChatTheme(aChatBackgroundPhoto(), ChatBubbleColor.Green)
        val presenter = createChatPresenter(service = service, setting = FakeChatThemeSetting(defaultPhoto))

        presenter.test {
            val loaded = consumeItemsUntilPredicate { it.canChange && it.defaultTheme == defaultPhoto }.last()
            assertThat(loaded.baseTheme).isEqualTo(ChatTheme(bubble = ChatBubbleColor.Green))
            loaded.eventSink(ChatThemeEvent.OpenBubblePicker)
            awaitItem().eventSink(ChatThemeEvent.SelectBubble(ChatBubbleColor.Blue))
            awaitItem().eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.page == ChatThemePage.Gallery && it.current == ChatTheme(bubble = ChatBubbleColor.Blue) }
        }
        assertThat(service.sentThemes).containsExactly(ChatTheme(bubble = ChatBubbleColor.Blue))
    }

    @Test
    fun `a wallpaper choice that removes the chat theme previews the default`() = runTest {
        val service = FakeChatBackgroundService(ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Aurora)))
        val presenter = createChatPresenter(service = service, setting = FakeChatThemeSetting(sunsetPink))

        presenter.test {
            consumeItemsUntilPredicate { it.canChange && it.defaultTheme == sunsetPink }.last().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            awaitItem().eventSink(ChatThemeEvent.SelectWallpaper(ChatBackground.None))
            val previewing = awaitItem()
            assertThat(previewing.preview).isEqualTo(ChatThemePreview(shown = sunsetPink, saved = ChatTheme.STOCK))
            assertThat(previewing.shownTheme(saving = ChatTheme.STOCK)).isEqualTo(sunsetPink)
        }
    }

    @Test
    fun `cancel closes the preview, then the picker`() = runTest {
        val presenter = createChatPresenter()

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            awaitItem().eventSink(ChatThemeEvent.SelectWallpaper(ChatBackground.Preset(ChatBackgroundPreset.Mint)))
            awaitItem().eventSink(ChatThemeEvent.Cancel)
            val back = awaitItem()
            assertThat(back.preview).isNull()
            assertThat(back.page).isEqualTo(ChatThemePage.WallpaperPicker)
            back.eventSink(ChatThemeEvent.Cancel)
            assertThat(awaitItem().page).isEqualTo(ChatThemePage.Gallery)
        }
    }

    @Test
    fun `the photo credits open without permission, and cancel closes them first`() = runTest {
        createChatPresenter(service = FakeChatBackgroundService(ChatArtwork.PhotoIpe.theme), canChange = { false }).test {
            val state = consumeItemsUntilPredicate { it.hasPermission == false }.last()
            assertThat(state.showsPhotoCredits).isFalse()
            state.eventSink(ChatThemeEvent.OpenPhotoCredits)
            val credits = awaitItem()
            assertThat(credits.showsPhotoCredits).isTrue()
            credits.eventSink(ChatThemeEvent.Cancel)
            assertThat(awaitItem().showsPhotoCredits).isFalse()
        }
    }

    @Test
    fun `the photo credits open over the preview of a photo, which stays open behind them`() = runTest {
        val ipe = ChatArtwork.PhotoIpe.theme
        createChatPresenter().test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.SelectTheme(ipe))
            awaitItem().eventSink(ChatThemeEvent.OpenPhotoCredits)
            val credits = awaitItem()
            assertThat(credits.showsPhotoCredits).isTrue()
            assertThat(credits.preview).isEqualTo(ChatThemePreview(shown = ipe, saved = ipe))
            credits.eventSink(ChatThemeEvent.Cancel)
            val back = awaitItem()
            assertThat(back.showsPhotoCredits).isFalse()
            assertThat(back.preview).isEqualTo(ChatThemePreview(shown = ipe, saved = ipe))
        }
    }

    @Test
    fun `a licence notice opens over the preview it was opened from, and cancel goes back to the preview`() = runTest {
        val wolf = ChatArtwork.PhotoManedWolfSmiling.theme
        val credit = requireNotNull(ChatArtwork.PhotoManedWolfSmiling.credit(isLight = true))
        createChatPresenter().test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.SelectTheme(wolf))
            awaitItem().eventSink(ChatThemeEvent.OpenLicenceNotice(credit))
            val notice = awaitItem()
            assertThat(notice.licenceNoticeCredit).isEqualTo(credit)
            assertThat(notice.preview).isEqualTo(ChatThemePreview(shown = wolf, saved = wolf))
            notice.eventSink(ChatThemeEvent.Cancel)
            val back = awaitItem()
            assertThat(back.licenceNoticeCredit).isNull()
            assertThat(back.preview).isEqualTo(ChatThemePreview(shown = wolf, saved = wolf))
        }
    }

    @Test
    fun `a licence notice opened from the photo credits closes before them, and a credit without a notice opens none`() = runTest {
        val credit = requireNotNull(ChatArtwork.PhotoManedWolfSmiling.credit(isLight = true))
        createChatPresenter(canChange = { false }).test {
            consumeItemsUntilPredicate { it.hasPermission == false }.last().eventSink(ChatThemeEvent.OpenPhotoCredits)
            val credits = awaitItem()
            credits.eventSink(ChatThemeEvent.OpenLicenceNotice(requireNotNull(ChatArtwork.PhotoIpe.credit(isLight = true))))
            expectNoEvents()
            credits.eventSink(ChatThemeEvent.OpenLicenceNotice(credit))
            val notice = awaitItem()
            assertThat(notice.licenceNoticeCredit).isEqualTo(credit)
            assertThat(notice.showsPhotoCredits).isTrue()
            notice.eventSink(ChatThemeEvent.Cancel)
            val back = awaitItem()
            assertThat(back.licenceNoticeCredit).isNull()
            assertThat(back.showsPhotoCredits).isTrue()
            back.eventSink(ChatThemeEvent.Cancel)
            assertThat(awaitItem().showsPhotoCredits).isFalse()
        }
    }

    @Test
    fun `what is saved is the same whether the preview showed the light or the dark appearance`() = runTest {
        val theme = ChatArtwork.GlassDrops.theme
        val upload = aChatBackgroundPhotoUpload()
        val photoProcessor = FakeChatBackgroundPhotoProcessor { Result.success(upload) }
        val saved = listOf(false, true).map { isDark ->
            val service = FakeChatBackgroundService()
            val setting = FakeChatThemeSetting()
            createChatPresenter(
                service = service,
                setting = setting,
                matrixClient = PhotoUploadClient(),
                pickerProvider = FakePickerProvider().apply { givenResult(aPhotoUri) },
                photoProcessor = photoProcessor,
            ).test {
                consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.SelectTheme(theme))
                awaitItem().eventSink(ChatThemeEvent.SetDarkPreview(isDark))
                awaitItem().eventSink(ChatThemeEvent.Save)
                val gallery = consumeItemsUntilPredicate { it.preview == null && it.action == AsyncAction.Uninitialized }.last()
                val editing = choosePhoto(from = gallery)
                editing.eventSink(ChatThemeEvent.SetDarkPreview(isDark))
                consumeItemsUntilPredicate { it.photoDraft?.isDarkPreview == isDark }.last().eventSink(ChatThemeEvent.Save)
                consumeItemsUntilPredicate { it.action.isConfirming() }.last().eventSink(ChatThemeEvent.SharePhoto)
                consumeItemsUntilPredicate { it.photoDraft == null && it.action == AsyncAction.Uninitialized }
            }
            createDefaultPresenter(
                setting = setting,
                pickerProvider = FakePickerProvider().apply { givenResult(aPhotoUri) },
                photoProcessor = photoProcessor,
            ).test {
                awaitItem().eventSink(ChatThemeEvent.SelectTheme(theme))
                awaitItem().eventSink(ChatThemeEvent.SetDarkPreview(isDark))
                awaitItem().eventSink(ChatThemeEvent.Save)
                val gallery = consumeItemsUntilPredicate { it.preview == null && it.action == AsyncAction.Uninitialized }.last()
                val editing = choosePhoto(from = gallery)
                editing.eventSink(ChatThemeEvent.SetDarkPreview(isDark))
                consumeItemsUntilPredicate { it.photoDraft?.isDarkPreview == isDark }.last().eventSink(ChatThemeEvent.Save)
                consumeItemsUntilPredicate { it.photoDraft == null && it.action == AsyncAction.Uninitialized }
            }
            Triple(service.sentContents.toList(), setting.sentContents.toList(), setting.localPhotos.toList())
        }
        val (chatContents, defaultContents, defaultPhotos) = saved.first()
        assertThat(chatContents).hasSize(2)
        assertThat(defaultContents).hasSize(1)
        assertThat(defaultPhotos).hasSize(1)
        assertThat(saved.last()).isEqualTo(saved.first())
    }

    @Test
    fun `a chosen photo is previewed, adjusted, and once shared uploaded and saved with the bubble unchanged`() = runTest {
        val service = FakeChatBackgroundService(auroraGreen)
        val upload = aChatBackgroundPhotoUpload(size = 1_000)
        val matrixClient = PhotoUploadClient()
        val presenter = createChatPresenter(
            service = service,
            matrixClient = matrixClient,
            pickerProvider = FakePickerProvider().apply { givenResult(aPhotoUri) },
            photoProcessor = FakeChatBackgroundPhotoProcessor { uri ->
                assertThat(uri).isEqualTo(aPhotoUri)
                Result.success(upload)
            },
        )

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            awaitItem().eventSink(ChatThemeEvent.ChoosePhoto)
            val previewing = consumeItemsUntilPredicate { it.photoDraft != null && it.action == AsyncAction.Uninitialized }.last()
            assertThat(previewing.photoDraft?.dim).isEqualTo(ChatBackground.Photo.DEFAULT_DIM)
            previewing.eventSink(ChatThemeEvent.SetDarkPreview(false))
            consumeItemsUntilPredicate { it.photoDraft?.isDarkPreview == false }
            previewing.eventSink(ChatThemeEvent.SetPhotoDim(60))
            val dimmed = consumeItemsUntilPredicate { it.photoDraft?.dim == 60 }.last()
            assertWithMessage("The dim only shows in the dark preview").that(dimmed.photoDraft?.isDarkPreview).isTrue()
            previewing.eventSink(ChatThemeEvent.SetPhotoAlign(-1000, 250))
            val adjusted = consumeItemsUntilPredicate { it.photoDraft?.alignY == 250 }.last()
            assertThat(adjusted.photoDraft?.alignX).isEqualTo(0)
            adjusted.eventSink(ChatThemeEvent.Save)
            val confirming = consumeItemsUntilPredicate { it.action.isConfirming() }.last()
            assertThat(confirming.photoDraft).isEqualTo(adjusted.photoDraft)
            assertThat(matrixClient.uploads).isEqualTo(0)
            assertThat(service.sentThemes).isEmpty()
            confirming.eventSink(ChatThemeEvent.SharePhoto)
            val saved = consumeItemsUntilPredicate { it.photoDraft == null && it.page == ChatThemePage.Gallery }.last()
            assertThat(saved.action).isEqualTo(AsyncAction.Uninitialized)
        }
        assertThat(service.sentThemes).containsExactly(
            ChatTheme(
                ChatBackground.Photo(
                    url = "mxc://gua.global/upload-1",
                    mimetype = "image/jpeg",
                    width = upload.width,
                    height = upload.height,
                    size = 1_000,
                    blurhash = upload.blurhash,
                    dim = 60,
                    alignX = 0,
                    alignY = 250,
                ),
                ChatBubbleColor.Green,
            )
        )
    }

    @Test
    fun `a photo for the default is kept on this device, without the upload limit`() = runTest {
        val setting = FakeChatThemeSetting(sunsetPink)
        val upload = aChatBackgroundPhotoUpload(size = 1_000)
        val matrixClient = FakeMatrixClient(getMaxUploadSizeResult = { Result.success(500) }).apply {
            givenUploadMediaResult(Result.failure(IllegalStateException("nothing is uploaded")))
        }
        val presenter = createDefaultPresenter(
            setting = setting,
            matrixClient = matrixClient,
            pickerProvider = FakePickerProvider().apply { givenResult(aPhotoUri) },
            photoProcessor = FakeChatBackgroundPhotoProcessor { Result.success(upload) },
        )

        presenter.test {
            awaitItem().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            awaitItem().eventSink(ChatThemeEvent.ChoosePhoto)
            val previewing = consumeItemsUntilPredicate { it.photoDraft != null && it.action == AsyncAction.Uninitialized }.last()
            previewing.eventSink(ChatThemeEvent.SetPhotoDim(60))
            consumeItemsUntilPredicate { it.photoDraft?.dim == 60 }.last().eventSink(ChatThemeEvent.Save)
            val saved = consumeItemsUntilPredicate { it.photoDraft == null && it.current.background is ChatBackground.Photo }.last()
            assertThat(saved.page).isEqualTo(ChatThemePage.Gallery)
            assertThat(saved.current.background).isEqualTo(aLocalPhoto(upload, dim = 60, alignX = 500, alignY = 500))
            assertThat(saved.showsUploadedDefaultPhoto).isFalse()
        }
        assertThat(setting.localPhotos).containsExactly(FakeChatThemeSetting.LocalPhoto(upload, dim = 60, alignX = 500, alignY = 500))
        assertThat(setting.sentEdits).isEmpty()
    }

    @Test
    fun `a default photo uploaded by an earlier version is pointed out`() = runTest {
        val uploaded = ChatTheme(ChatBackground.Photo("mxc://gua.global/photo", "image/jpeg", 800, 600, 1_000, null), ChatBubbleColor.Blue)

        createDefaultPresenter(setting = FakeChatThemeSetting(uploaded)).test {
            assertThat(awaitItem().showsUploadedDefaultPhoto).isTrue()
        }
        createChatPresenter(service = FakeChatBackgroundService(uploaded)).test {
            assertThat(consumeItemsUntilPredicate { it.canChange }.last().showsUploadedDefaultPhoto).isFalse()
        }
    }

    @Test
    fun `a bubble change on a chat with an artwork this build does not know keeps the artwork`() = runTest {
        val service = FakeChatBackgroundService(initialContent = unknownArtContent)
        val presenter = createChatPresenter(service = service)

        presenter.test {
            val loaded = consumeItemsUntilPredicate { it.canChange && !it.isCurrentUnderstood }.last()
            assertThat(loaded.current).isEqualTo(ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Ocean), ChatBubbleColor.Teal))
            loaded.eventSink(ChatThemeEvent.OpenBubblePicker)
            consumeItemsUntilPredicate { it.page is ChatThemePage.BubblePicker }.last().eventSink(ChatThemeEvent.SelectBubble(ChatBubbleColor.Pink))
            consumeItemsUntilPredicate { it.page == ChatThemePage.BubblePicker(selection = ChatBubbleColor.Pink) }.last().eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.page == ChatThemePage.Gallery && it.current.bubble == ChatBubbleColor.Pink }
        }
        assertThat(service.sentEdits).containsExactly(ChatThemeEdit.Bubbles(ChatBubbleColor.Pink, null))
        assertThat(service.sentContents).containsExactly("""{"art":"future-artwork","bubble":"pink","fallback_preset":"ocean","kind":"art","v":1}""")
    }

    @Test
    fun `a retired id opens as what replaced it, in a chat and in the default, and a bubble change keeps the id`() = runTest {
        val shown = ChatArtwork.aliases.mapValues { ChatBackground.Art(it.value) } + ("river-bends" to ChatBackground.Preset(ChatBackgroundPreset.Mint))
        shown.forEach { (id, background) ->
            fun content(bubble: String) = """{"art":"$id","bubble":"$bubble","fallback_preset":"mint","kind":"art","v":1}"""
            val service = FakeChatBackgroundService(initialContent = content("teal"))
            val setting = FakeChatThemeSetting(initialContent = content("teal"))
            listOf(createChatPresenter(service = service), createDefaultPresenter(setting = setting)).forEach { presenter ->
                presenter.test {
                    val loaded = consumeItemsUntilPredicate { it.canChange && it.current.background != ChatBackground.None }.last()
                    assertWithMessage(id).that(loaded.current).isEqualTo(ChatTheme(background, ChatBubbleColor.Teal))
                    loaded.eventSink(ChatThemeEvent.OpenBubblePicker)
                    consumeItemsUntilPredicate { it.page is ChatThemePage.BubblePicker }.last().eventSink(ChatThemeEvent.SelectBubble(ChatBubbleColor.Pink))
                    consumeItemsUntilPredicate { it.page == ChatThemePage.BubblePicker(selection = ChatBubbleColor.Pink) }.last()
                        .eventSink(ChatThemeEvent.Save)
                    consumeItemsUntilPredicate { it.page == ChatThemePage.Gallery && it.current == ChatTheme(background, ChatBubbleColor.Pink) }
                }
            }
            assertWithMessage(id).that(service.sentContents + setting.sentContents).containsExactly(content("pink"), content("pink"))
        }
    }

    @Test
    fun `on a chat with a retired photo, choosing the photo that replaced it with the same bubbles sends nothing`() = runTest {
        val content = """{"art":"photo-lencois-dunes","bubble":"teal","bubble_dark":"purple","fallback_preset":"graphite","kind":"art","v":1}"""
        val service = FakeChatBackgroundService(initialContent = content)
        val lencois = ChatArtwork.PhotoLencoisLagoon.theme

        createChatPresenter(service = service).test {
            val loaded = consumeItemsUntilPredicate { it.canChange }.last()
            assertThat(loaded.current).isEqualTo(lencois)
            assertThat(loaded.isCurrentUnderstood).isTrue()
            loaded.eventSink(ChatThemeEvent.SelectTheme(lencois))
            val tilePreview = consumeItemsUntilPredicate { it.preview != null }.last()
            assertThat(tilePreview.canSaveChoice(lencois, isPickerChoice = false)).isFalse()
            tilePreview.eventSink(ChatThemeEvent.Save)
            tilePreview.eventSink(ChatThemeEvent.Cancel)
            consumeItemsUntilPredicate { it.preview == null }.last().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            consumeItemsUntilPredicate { it.page == ChatThemePage.WallpaperPicker }.last().eventSink(ChatThemeEvent.SelectWallpaper(lencois.background))
            consumeItemsUntilPredicate { it.preview != null }.last().eventSink(ChatThemeEvent.Save)
            ensureAllEventsConsumed()
        }
        assertThat(service.sentEdits).isEmpty()
    }

    @Test
    fun `on a chat this build cannot show as stored, choosing the wallpaper it shows can be saved`() = runTest {
        val service = FakeChatBackgroundService(initialContent = unknownArtContent)
        val presenter = createChatPresenter(service = service)
        val ocean = ChatBackground.Preset(ChatBackgroundPreset.Ocean)

        presenter.test {
            consumeItemsUntilPredicate { it.canChange && !it.isCurrentUnderstood }.last().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            consumeItemsUntilPredicate { it.page == ChatThemePage.WallpaperPicker }.last().eventSink(ChatThemeEvent.SelectWallpaper(ocean))
            val previewing = consumeItemsUntilPredicate { it.preview != null }.last()
            assertThat(previewing.preview?.saved).isEqualTo(previewing.current)
            assertThat(previewing.canSaveChoice(previewing.current, isPickerChoice = true)).isTrue()
            assertThat(previewing.canSave(previewing.current, isPickerChoice = true)).isFalse()
            previewing.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.preview == null && it.isCurrentUnderstood }
        }
        assertThat(service.sentContents).containsExactly("""{"bubble":"teal","kind":"preset","preset":"ocean","v":1}""")
    }

    @Test
    fun `on a default this build cannot show as stored, choosing the wallpaper it shows can be saved`() = runTest {
        val setting = FakeChatThemeSetting(initialContent = unknownArtContent)
        val ocean = ChatBackground.Preset(ChatBackgroundPreset.Ocean)

        createDefaultPresenter(setting = setting).test {
            val loaded = awaitItem()
            assertThat(loaded.isCurrentUnderstood).isFalse()
            loaded.eventSink(ChatThemeEvent.OpenWallpaperPicker)
            consumeItemsUntilPredicate { it.page == ChatThemePage.WallpaperPicker }.last().eventSink(ChatThemeEvent.SelectWallpaper(ocean))
            val previewing = consumeItemsUntilPredicate { it.preview != null }.last()
            assertThat(previewing.preview?.saved).isEqualTo(previewing.current)
            assertThat(previewing.canSaveChoice(previewing.current, isPickerChoice = true)).isTrue()
            previewing.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.preview == null && it.isCurrentUnderstood }
        }
        assertThat(setting.sentContents).containsExactly("""{"bubble":"teal","kind":"preset","preset":"ocean","v":1}""")
    }

    @Test
    fun `a chat never copies a default photo kept on this device`() = runTest {
        val service = FakeChatBackgroundService()
        val setting = FakeChatThemeSetting(sunsetPink)
        setting.setLocalPhoto(aChatBackgroundPhotoUpload(), dim = 35, alignX = 500, alignY = 500)
        val presenter = createChatPresenter(service = service, setting = setting)

        presenter.test {
            val loaded = consumeItemsUntilPredicate { it.canChange }.last()
            assertThat(loaded.baseTheme).isEqualTo(ChatTheme(bubble = ChatBubbleColor.Pink))
            loaded.eventSink(ChatThemeEvent.OpenBubblePicker)
            consumeItemsUntilPredicate { it.page is ChatThemePage.BubblePicker }.last().eventSink(ChatThemeEvent.SelectBubble(ChatBubbleColor.Blue))
            consumeItemsUntilPredicate { it.page == ChatThemePage.BubblePicker(selection = ChatBubbleColor.Blue) }.last().eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.page == ChatThemePage.Gallery && it.current == ChatTheme(bubble = ChatBubbleColor.Blue) }
        }
        assertThat(service.sentContents).containsExactly("""{"bubble":"blue","kind":"none","v":1}""")
    }

    @Test
    fun `a chat whose own content shows the default starts the bubble picker from that content, as the write does`() = runTest {
        val service = FakeChatBackgroundService(initialContent = hologramContent)
        val skyPurple = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Sky), ChatBubbleColor.Purple)
        val presenter = createChatPresenter(service = service, setting = FakeChatThemeSetting(skyPurple))

        presenter.test {
            val loaded = consumeItemsUntilPredicate { it.canChange && it.hasOwnContent }.last()
            assertThat(loaded.current).isEqualTo(ChatTheme.STOCK)
            assertThat(loaded.defaultTheme).isEqualTo(skyPurple)
            assertThat(loaded.baseTheme).isEqualTo(ChatTheme.STOCK)
            loaded.eventSink(ChatThemeEvent.OpenBubblePicker)
            val picking = consumeItemsUntilPredicate { it.page is ChatThemePage.BubblePicker }.last()
            assertThat(picking.page).isEqualTo(ChatThemePage.BubblePicker(selection = null))
            picking.eventSink(ChatThemeEvent.SelectBubble(ChatBubbleColor.Purple))
            val purple = consumeItemsUntilPredicate { it.page == ChatThemePage.BubblePicker(selection = ChatBubbleColor.Purple) }.last()
            val previewed = (purple.page as ChatThemePage.BubblePicker).appliedTo(purple.baseTheme)
            assertThat(purple.canSave(previewed, isPickerChoice = true)).isTrue()
            purple.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.page == ChatThemePage.Gallery && it.current == previewed }
            assertThat(service.sentThemes).containsExactly(previewed)
        }
        assertThat(service.sentContents).containsExactly("""{"bubble":"purple","kind":"hologram","v":1}""")
    }

    @Test
    fun `a wallpaper on a chat whose own content shows the default is previewed as written`() = runTest {
        val service = FakeChatBackgroundService(initialContent = hologramContent)
        val skyPurple = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Sky), ChatBubbleColor.Purple)
        val mint = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Mint))
        val presenter = createChatPresenter(service = service, setting = FakeChatThemeSetting(skyPurple))

        presenter.test {
            consumeItemsUntilPredicate { it.canChange && it.hasOwnContent }.last().eventSink(ChatThemeEvent.OpenWallpaperPicker)
            consumeItemsUntilPredicate { it.page == ChatThemePage.WallpaperPicker }.last().eventSink(ChatThemeEvent.SelectWallpaper(mint.background))
            val previewing = consumeItemsUntilPredicate { it.preview != null }.last()
            assertThat(previewing.preview).isEqualTo(ChatThemePreview(shown = mint, saved = mint))
            previewing.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.preview == null && it.current == mint }
        }
        assertThat(service.sentThemes).containsExactly(mint)
    }

    @Test
    fun `a chat following a default with a photo this build cannot show starts from no wallpaper, as the write does`() = runTest {
        val service = FakeChatBackgroundService()
        val setting = FakeChatThemeSetting(initialContent = """{"fallback_preset":"sky","kind":"photo","photo":{"url":"mxc://gua.global/photo"},"v":2}""")
        val presenter = createChatPresenter(service = service, setting = setting)

        presenter.test {
            val loaded = consumeItemsUntilPredicate { it.canChange }.last()
            assertThat(loaded.defaultTheme).isEqualTo(ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Sky)))
            assertThat(loaded.isDefaultPhoto).isTrue()
            assertThat(loaded.baseTheme).isEqualTo(ChatTheme.STOCK)
            loaded.eventSink(ChatThemeEvent.OpenBubblePicker)
            consumeItemsUntilPredicate { it.page is ChatThemePage.BubblePicker }.last().eventSink(ChatThemeEvent.SelectBubble(ChatBubbleColor.Green))
            val green = consumeItemsUntilPredicate { it.page == ChatThemePage.BubblePicker(selection = ChatBubbleColor.Green) }.last()
            val previewed = (green.page as ChatThemePage.BubblePicker).appliedTo(green.baseTheme)
            green.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.page == ChatThemePage.Gallery && it.current.bubble == ChatBubbleColor.Green }
            assertThat(service.sentThemes).containsExactly(previewed)
        }
        assertThat(service.sentContents).containsExactly("""{"bubble":"green","kind":"none","v":1}""")
    }

    @Test
    fun `cancelling the system picker or the photo goes back to the screen it was opened from`() = runTest {
        listOf(ChatThemePage.Gallery, ChatThemePage.WallpaperPicker).forEach { page ->
            val pickerProvider = FakePickerProvider()
            createChatPresenter(matrixClient = PhotoUploadClient(), pickerProvider = pickerProvider).test {
                val loaded = consumeItemsUntilPredicate { it.canChange }.last()
                val opened = if (page == ChatThemePage.Gallery) {
                    loaded
                } else {
                    loaded.eventSink(ChatThemeEvent.OpenWallpaperPicker)
                    awaitItem()
                }
                assertThat(opened.page).isEqualTo(page)
                opened.eventSink(ChatThemeEvent.ChoosePhoto)
                expectNoEvents()
                pickerProvider.givenResult(aPhotoUri)
                opened.eventSink(ChatThemeEvent.ChoosePhoto)
                consumeItemsUntilPredicate { it.photoDraft != null }.last().eventSink(ChatThemeEvent.Cancel)
                assertThat(consumeItemsUntilPredicate { it.photoDraft == null }.last().page).isEqualTo(page)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun `a photo over the upload limit is refused before the preview`() = runTest {
        val presenter = createChatPresenter(
            matrixClient = FakeMatrixClient(getMaxUploadSizeResult = { Result.success(500) }),
            pickerProvider = FakePickerProvider().apply { givenResult(aPhotoUri) },
            photoProcessor = FakeChatBackgroundPhotoProcessor { Result.success(aChatBackgroundPhotoUpload(size = 1_000)) },
        )

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.ChoosePhoto)
            val failed = consumeItemsUntilPredicate { it.action is AsyncAction.Failure }.last()
            assertThat((failed.action as AsyncAction.Failure).error).isInstanceOf(PhotoTooLargeException::class.java)
            assertThat(failed.operation).isEqualTo(ChatThemeOperation.PreparePhoto)
            assertThat(failed.photoDraft).isNull()
            failed.eventSink(ChatThemeEvent.ClearError)
            assertThat(awaitItem().action).isEqualTo(AsyncAction.Uninitialized)
        }
    }

    @Test
    fun `a failed upload shows an error and saves nothing`() = runTest {
        val service = FakeChatBackgroundService()
        val matrixClient = PhotoUploadClient(isFailing = true)
        val presenter = createChatPresenter(
            service = service,
            matrixClient = matrixClient,
            pickerProvider = FakePickerProvider().apply { givenResult(aPhotoUri) },
        )

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.ChoosePhoto)
            consumeItemsUntilPredicate { it.photoDraft != null && it.action == AsyncAction.Uninitialized }.last().eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.action.isConfirming() }.last().eventSink(ChatThemeEvent.SharePhoto)
            val failed = consumeItemsUntilPredicate { it.action is AsyncAction.Failure }.last()
            assertThat(failed.photoDraft).isNotNull()
        }
        assertThat(service.sentThemes).isEmpty()
    }

    @Test
    fun `cancelling the confirmation uploads nothing and keeps the photo as it was adjusted`() = runTest {
        val service = FakeChatBackgroundService()
        val matrixClient = PhotoUploadClient()

        createPhotoPresenter(service, matrixClient).test {
            val editing = choosePhoto()
            editing.eventSink(ChatThemeEvent.SetPhotoDim(60))
            editing.eventSink(ChatThemeEvent.SetPhotoAlign(100, 900))
            editing.eventSink(ChatThemeEvent.SetDarkPreview(false))
            val adjusted = consumeItemsUntilPredicate { it.photoDraft?.isDarkPreview == false }.last()
            adjusted.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.action.isConfirming() }.last().eventSink(ChatThemeEvent.Cancel)
            val back = consumeItemsUntilPredicate { it.action == AsyncAction.Uninitialized }.last()
            assertThat(back.photoDraft).isEqualTo(adjusted.photoDraft)
            assertThat(back.photoDraft).isEqualTo(
                ChatBackgroundPhotoDraft(adjusted.photoDraft!!.upload, dim = 60, alignX = 100, alignY = 900, isDarkPreview = false)
            )
            back.eventSink(ChatThemeEvent.SharePhoto)
            expectNoEvents()
            back.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.action.isConfirming() }
        }
        assertThat(matrixClient.uploads).isEqualTo(0)
        assertThat(service.sentEdits).isEmpty()
    }

    @Test
    fun `sharing twice uploads and sets the photo once`() = runTest {
        val service = FakeChatBackgroundService()
        val matrixClient = PhotoUploadClient()
        val presenter = createPhotoPresenter(service, matrixClient, sessionCoroutineScope = backgroundScope)

        // This dispatcher queues the upload, as the app's does, so the second tap comes before it starts.
        moleculeFlow(RecompositionMode.Immediate) { presenter.present() }.flowOn(StandardTestDispatcher(testScheduler)).test {
            choosePhoto().eventSink(ChatThemeEvent.Save)
            val confirming = consumeItemsUntilPredicate { it.action.isConfirming() }.last()
            confirming.eventSink(ChatThemeEvent.SharePhoto)
            confirming.eventSink(ChatThemeEvent.SharePhoto)
            consumeItemsUntilPredicate { it.photoDraft == null && it.action == AsyncAction.Uninitialized }
        }
        assertThat(matrixClient.uploads).isEqualTo(1)
        assertThat(service.sentEdits).hasSize(1)
    }

    @Test
    fun `a photo still uploading when the screen is left is set once it is uploaded`() = runTest {
        val service = FakeChatBackgroundService()
        val upload = CompletableDeferred<Unit>()
        val snackbarDispatcher = SnackbarDispatcher()

        createPhotoPresenter(service, PhotoUploadClient(upload = upload), snackbarDispatcher = snackbarDispatcher).test {
            choosePhoto().eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.action.isConfirming() }.last().eventSink(ChatThemeEvent.SharePhoto)
            consumeItemsUntilPredicate { it.action == AsyncAction.Loading }
        }
        assertThat(service.sentThemes).isEmpty()
        upload.complete(Unit)
        testScheduler.runCurrent()
        assertThat(service.sentThemes.map { (it.background as ChatBackground.Photo).url }).containsExactly("mxc://gua.global/upload-1")
        assertThat(snackbarDispatcher.snackbarMessage.first()).isNull()
    }

    @Test
    fun `a change that fails after the screen is left is reported on the next screen`() = runTest {
        val service = FakeChatBackgroundService()
        val upload = CompletableDeferred<Unit>()
        val snackbarDispatcher = SnackbarDispatcher()

        createPhotoPresenter(service, PhotoUploadClient(isFailing = true, upload = upload), snackbarDispatcher = snackbarDispatcher).test {
            choosePhoto().eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.action.isConfirming() }.last().eventSink(ChatThemeEvent.SharePhoto)
            consumeItemsUntilPredicate { it.action == AsyncAction.Loading }
        }
        assertThat(snackbarDispatcher.snackbarMessage.first()).isNull()
        upload.complete(Unit)
        testScheduler.runCurrent()
        assertThat(snackbarDispatcher.snackbarMessage.first()?.messageResId).isEqualTo(R.string.gua_chat_background_error_generic)
        assertThat(service.sentThemes).isEmpty()
    }

    @Test
    fun `losing the permission while the confirmation is open shows the error and uploads nothing`() = runTest {
        val service = FakeChatBackgroundService()
        val matrixClient = PhotoUploadClient()
        var canChange = true

        createPhotoPresenter(service, matrixClient, canChange = { canChange }).test {
            choosePhoto().eventSink(ChatThemeEvent.Save)
            val confirming = consumeItemsUntilPredicate { it.action.isConfirming() }.last()
            canChange = false
            confirming.eventSink(ChatThemeEvent.SharePhoto)
            val failed = consumeItemsUntilPredicate { it.action is AsyncAction.Failure }.last()
            assertThat(failed.operation).isEqualTo(ChatThemeOperation.Save)
            assertThat(failed.photoDraft).isNotNull()
        }
        assertThat(matrixClient.uploads).isEqualTo(0)
        assertThat(service.sentEdits).isEmpty()
    }

    @Test
    fun `when the theme change fails, a retry asks again and reuses the uploaded photo, and another photo is uploaded itself`() = runTest {
        var isFailing = true
        val service = FakeChatBackgroundService(setResult = { if (isFailing) Result.failure(IllegalStateException("403")) else Result.success(Unit) })
        val matrixClient = PhotoUploadClient()

        suspend fun TurbineTestContext<ChatThemeState>.share(editing: ChatThemeState) {
            editing.eventSink(ChatThemeEvent.Save)
            consumeItemsUntilPredicate { it.action.isConfirming() }.last().eventSink(ChatThemeEvent.SharePhoto)
        }

        suspend fun TurbineTestContext<ChatThemeState>.failSharing(editing: ChatThemeState): ChatThemeState {
            share(editing)
            consumeItemsUntilPredicate { it.action is AsyncAction.Failure }.last().eventSink(ChatThemeEvent.ClearError)
            return consumeItemsUntilPredicate { it.action == AsyncAction.Uninitialized }.last()
        }
        createPhotoPresenter(service, matrixClient).test {
            val retried = failSharing(failSharing(choosePhoto()))
            assertThat(matrixClient.uploads).isEqualTo(1)
            retried.eventSink(ChatThemeEvent.Cancel)
            val gallery = consumeItemsUntilPredicate { it.photoDraft == null }.last()
            isFailing = false
            share(choosePhoto(from = gallery))
            consumeItemsUntilPredicate { it.photoDraft == null && it.action == AsyncAction.Uninitialized }
        }
        assertThat(service.sentThemes.map { (it.background as ChatBackground.Photo).url }).containsExactly(
            "mxc://gua.global/upload-1",
            "mxc://gua.global/upload-1",
            "mxc://gua.global/upload-2",
        ).inOrder()
    }

    @Test
    fun `built-in photography is set without a confirmation`() = runTest {
        val service = FakeChatBackgroundService()
        val ipe = ChatArtwork.PhotoIpe.theme

        createChatPresenter(service = service).test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.SelectTheme(ipe))
            awaitItem().eventSink(ChatThemeEvent.Save)
            val states = consumeItemsUntilPredicate { it.preview == null && it.current == ipe }
            assertThat(states.none { it.action.isConfirming() }).isTrue()
        }
        assertThat(service.sentThemes).containsExactly(ipe)
    }

    @Test
    fun `a failed save keeps the preview open with an error`() = runTest {
        val snackbarDispatcher = SnackbarDispatcher()
        val presenter = createChatPresenter(
            service = FakeChatBackgroundService(setResult = { Result.failure(IllegalStateException("403")) }),
            snackbarDispatcher = snackbarDispatcher,
        )

        presenter.test {
            consumeItemsUntilPredicate { it.canChange }.last().eventSink(ChatThemeEvent.SelectTheme(sunsetPink))
            awaitItem().eventSink(ChatThemeEvent.Save)
            val failed = consumeItemsUntilPredicate { it.action is AsyncAction.Failure }.last()
            assertThat(failed.operation).isEqualTo(ChatThemeOperation.Save)
            assertThat(failed.preview?.saved).isEqualTo(sunsetPink)
            assertThat(failed.current).isEqualTo(ChatTheme.STOCK)
        }
        assertWithMessage("The dialog already shows the error").that(snackbarDispatcher.snackbarMessage.first()).isNull()
    }

    @Test
    fun `without permission nothing opens or saves`() = runTest {
        val service = FakeChatBackgroundService(auroraGreen)
        var processedPhotos = 0
        val presenter = createChatPresenter(
            service = service,
            pickerProvider = FakePickerProvider().apply { givenResult(aPhotoUri) },
            photoProcessor = FakeChatBackgroundPhotoProcessor {
                processedPhotos++
                Result.success(aChatBackgroundPhotoUpload())
            },
            canChange = { false },
        )

        presenter.test {
            val state = consumeItemsUntilPredicate { it.hasPermission == false }.last()
            assertThat(state.current).isEqualTo(auroraGreen)
            assertThat(state.canChange).isFalse()
            state.eventSink(ChatThemeEvent.SelectTheme(sunsetPink))
            state.eventSink(ChatThemeEvent.SelectDefault)
            state.eventSink(ChatThemeEvent.OpenBubblePicker)
            state.eventSink(ChatThemeEvent.OpenWallpaperPicker)
            state.eventSink(ChatThemeEvent.SelectWallpaper(ChatBackground.None))
            state.eventSink(ChatThemeEvent.ChoosePhoto)
            state.eventSink(ChatThemeEvent.Save)
            expectNoEvents()
        }
        assertThat(service.sentThemes).isEmpty()
        assertThat(processedPhotos).isEqualTo(0)
    }

    @Test
    fun `nothing can change until the permissions have loaded`() = runTest {
        createChatPresenter().test {
            val loading = awaitItem()
            assertThat(loading.hasPermission).isNull()
            assertThat(loading.canChange).isFalse()
            loading.eventSink(ChatThemeEvent.SelectTheme(sunsetPink))
            val loaded = consumeItemsUntilPredicate { it.hasPermission != null }.last()
            assertThat(loaded.canChange).isTrue()
            assertThat(loaded.preview).isNull()
        }
    }

    @Test
    fun `a chat photo is hidden in a public room while media is off, and shown in a private chat`() = runTest {
        val photo = ChatTheme(aChatBackgroundPhoto(), ChatBubbleColor.Blue)
        val mediaOff = MediaPreviewConfig(mediaPreviewValue = MediaPreviewValue.Off, hideInviteAvatar = false)

        createChatPresenter(service = FakeChatBackgroundService(photo), joinRule = JoinRule.Public, mediaPreviewConfig = mediaOff).test {
            val state = consumeItemsUntilPredicate { it.canChange }.last()
            assertThat(state.isPhotoHidden).isTrue()
            assertThat(state.shownBase).isEqualTo(ChatTheme(bubble = ChatBubbleColor.Blue))
        }
        createChatPresenter(service = FakeChatBackgroundService(photo), joinRule = JoinRule.Invite, mediaPreviewConfig = mediaOff).test {
            val state = consumeItemsUntilPredicate { it.canChange }.last()
            assertThat(state.isPhotoHidden).isFalse()
            assertThat(state.shownBase).isEqualTo(photo)
        }
    }

    private fun TestScope.createChatPresenter(
        service: FakeChatBackgroundService = FakeChatBackgroundService(),
        setting: FakeChatThemeSetting = FakeChatThemeSetting(),
        matrixClient: MatrixClient = FakeMatrixClient(),
        pickerProvider: FakePickerProvider = FakePickerProvider(),
        photoProcessor: FakeChatBackgroundPhotoProcessor = FakeChatBackgroundPhotoProcessor(),
        canChange: () -> Boolean = { true },
        joinRule: JoinRule = JoinRule.Public,
        mediaPreviewConfig: MediaPreviewConfig = MediaPreviewConfig.DEFAULT,
        snackbarDispatcher: SnackbarDispatcher = SnackbarDispatcher(),
        sessionCoroutineScope: CoroutineScope = unconfinedSessionScope(),
    ) = ChatThemePresenter(
        target = RoomChatThemeTarget(
            room = FakeJoinedRoom(
                baseRoom = FakeBaseRoom(
                    initialRoomInfo = aRoomInfo(joinRule = joinRule),
                    roomPermissions = FakeRoomPermissions(
                        canSendState = { it == StateEventType.Custom(CHAT_BACKGROUND_EVENT_TYPE) && canChange() },
                    ),
                ),
            ),
            chatBackgroundService = service,
            chatThemeSetting = setting,
            mediaPreviewService = FakeMediaPreviewService(MutableStateFlow(mediaPreviewConfig)),
            matrixClient = matrixClient,
        ),
        matrixClient = matrixClient,
        photoProcessor = photoProcessor,
        mediaPickerProvider = pickerProvider,
        snackbarDispatcher = snackbarDispatcher,
        sessionCoroutineScope = sessionCoroutineScope,
    )

    private fun TestScope.createPhotoPresenter(
        service: FakeChatBackgroundService,
        matrixClient: MatrixClient,
        canChange: () -> Boolean = { true },
        snackbarDispatcher: SnackbarDispatcher = SnackbarDispatcher(),
        sessionCoroutineScope: CoroutineScope = unconfinedSessionScope(),
    ) = createChatPresenter(
        service = service,
        matrixClient = matrixClient,
        pickerProvider = FakePickerProvider().apply { givenResult(aPhotoUri) },
        canChange = canChange,
        snackbarDispatcher = snackbarDispatcher,
        sessionCoroutineScope = sessionCoroutineScope,
    )

    private suspend fun TurbineTestContext<ChatThemeState>.choosePhoto(from: ChatThemeState? = null): ChatThemeState {
        val opened = from ?: consumeItemsUntilPredicate { it.canChange }.last()
        opened.eventSink(ChatThemeEvent.ChoosePhoto)
        return consumeItemsUntilPredicate { it.photoDraft != null && it.action == AsyncAction.Uninitialized }.last()
    }

    private fun TestScope.createDefaultPresenter(
        setting: FakeChatThemeSetting = FakeChatThemeSetting(),
        matrixClient: FakeMatrixClient = FakeMatrixClient(),
        pickerProvider: FakePickerProvider = FakePickerProvider(),
        photoProcessor: FakeChatBackgroundPhotoProcessor = FakeChatBackgroundPhotoProcessor(),
    ) = ChatThemePresenter(
        target = PersonalDefaultChatThemeTarget(setting),
        matrixClient = matrixClient,
        photoProcessor = photoProcessor,
        mediaPickerProvider = pickerProvider,
        snackbarDispatcher = SnackbarDispatcher(),
        sessionCoroutineScope = unconfinedSessionScope(),
    )

    /** Outlives the presenter. Unconfined like the presenter's own scope in a test, so that a save gives the same states. */
    private fun TestScope.unconfinedSessionScope() = backgroundScope + UnconfinedTestDispatcher(testScheduler)
}

/** Gives each upload its own address. */
private class PhotoUploadClient(
    private val isFailing: Boolean = false,
    private val upload: CompletableDeferred<Unit> = CompletableDeferred(Unit),
) : MatrixClient by FakeMatrixClient(getMaxUploadSizeResult = { Result.success(10_000) }) {
    var uploads = 0
        private set

    override suspend fun uploadMedia(mimeType: String, data: ByteArray): Result<String> {
        uploads++
        upload.await()
        return if (isFailing) Result.failure(IllegalStateException("upload failed")) else Result.success("mxc://gua.global/upload-$uploads")
    }
}
