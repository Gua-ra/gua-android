/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.chatbackground.impl

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundPreset
import io.element.android.libraries.chatbackground.api.ChatBubbleColor
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class ChatThemeSectionTest : RobolectricTest() {
    @Test
    fun `the gallery sections are the shared ones, in order`() {
        assertThat(ChatThemeSection.entries.map { it.titleRes }).containsExactly(
            R.string.gua_chat_theme_section_featured,
            R.string.gua_chat_theme_section_live,
            R.string.gua_chat_theme_section_nature,
            R.string.gua_chat_theme_section_photos,
            R.string.gua_chat_theme_section_patterns,
            R.string.gua_chat_theme_section_minimal,
            R.string.gua_chat_theme_section_gradients,
        ).inOrder()
    }

    @Test
    fun `Featured offers the picked artworks with their paired bubbles`() {
        assertThat(ChatThemeSection.Featured.themes.map { it.artworkId() }).containsExactly(
            "silk",
            "glacier-lake",
            "glass-drops",
            "currents",
            "palm-coast",
            "ipe",
            "azulejo",
            "paper",
        ).inOrder()
        assertThat(ChatThemeSection.Featured.themes).contains(
            ChatTheme(ChatBackground.Art(ChatArtwork.GlassDrops), ChatBubbleColor.Purple, ChatBubbleColor.Pink)
        )
        assertThat(ChatThemeSection.Featured.themes).contains(ChatTheme(ChatBackground.Art(ChatArtwork.Silk), ChatBubbleColor.Teal))
    }

    @Test
    fun `Featured never offers a restricted artwork, which builds without the licensed store lack`() {
        assertThat(ChatThemeSection.Featured.themes.map { (it.background as ChatBackground.Art).artwork }.filter { it.isRestricted }).isEmpty()
    }

    @Test
    fun `Live, Nature, Photos and Patterns hold the manifest's artworks of their section in its order`() {
        val manifest = ApplicationProvider.getApplicationContext<Context>().assets.open("${ChatArtwork.ASSETS_FOLDER}/manifest.json")
            .use { Json.parseToJsonElement(it.readBytes().decodeToString()).jsonObject }
        val idsBySection = manifest.getValue("artworks").jsonArray.map { it.jsonObject }
            .groupBy({ it.getValue("section").jsonPrimitive.content }, { it.getValue("id").jsonPrimitive.content })
        mapOf(
            ChatThemeSection.Live to "live",
            ChatThemeSection.Nature to "nature",
            ChatThemeSection.Photos to "photos",
            ChatThemeSection.Patterns to "patterns",
        ).forEach { (section, id) ->
            assertWithMessage(id).that(section.themes.map { it.artworkId() }).isEqualTo(idsBySection.getValue(id))
        }
        assertThat(ChatThemeSection.Live.themes.all { (it.background as ChatBackground.Art).artwork.isLive }).isTrue()
    }

    @Test
    fun `Photos offers the photos with their paired bubbles`() {
        assertThat(ChatThemeSection.Photos.themes).isEqualTo(ChatArtwork.photos.map { it.theme })
        assertThat(ChatThemeSection.Photos.themes).contains(
            ChatTheme(ChatBackground.Art(ChatArtwork.PhotoLencoisLagoon), ChatBubbleColor.Teal, ChatBubbleColor.Purple)
        )
        assertThat(ChatThemeSection.Photos.themes).contains(ChatTheme(ChatBackground.Art(ChatArtwork.PhotoLacDelage), ChatBubbleColor.Blue))
    }

    @Test
    fun `Minimal holds paper, paper-cut, then the six solid presets with their bubbles`() {
        assertThat(ChatThemeSection.Minimal.themes).containsExactly(
            ChatArtwork.Paper.theme,
            ChatTheme(ChatBackground.Art(ChatArtwork.PaperCut), ChatBubbleColor.Teal, ChatBubbleColor.Orange),
            ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Mint), ChatBubbleColor.Green),
            ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Sky), ChatBubbleColor.Blue),
            ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Sand), ChatBubbleColor.Orange),
            ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Blush), ChatBubbleColor.Pink),
            ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Lavender), ChatBubbleColor.Purple),
            ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Graphite), ChatBubbleColor.Graphite),
        ).inOrder()
    }

    @Test
    fun `Gradients offers the eight gradient presets with their bubbles`() {
        assertThat(ChatThemeSection.Gradients.themes.map { (it.background as ChatBackground.Preset).preset to it.bubble }).containsExactly(
            ChatBackgroundPreset.Aurora to ChatBubbleColor.Teal,
            ChatBackgroundPreset.Sunset to ChatBubbleColor.Orange,
            ChatBackgroundPreset.Ocean to ChatBubbleColor.Blue,
            ChatBackgroundPreset.Night to ChatBubbleColor.Purple,
            ChatBackgroundPreset.Dawn to ChatBubbleColor.Pink,
            ChatBackgroundPreset.Forest to ChatBubbleColor.Teal,
            ChatBackgroundPreset.Dusk to ChatBubbleColor.Purple,
            ChatBackgroundPreset.Citrus to ChatBubbleColor.Green,
        ).inOrder()
    }

    @Test
    fun `the wallpaper picker offers every section but Featured`() {
        assertThat(ChatThemeSection.wallpaperSections).containsExactly(
            ChatThemeSection.Live,
            ChatThemeSection.Nature,
            ChatThemeSection.Photos,
            ChatThemeSection.Patterns,
            ChatThemeSection.Minimal,
            ChatThemeSection.Gradients,
        ).inOrder()
    }

    @Test
    fun `no gallery theme holds a dark bubble equal to its bubble`() {
        ChatThemeSection.entries.flatMap { it.themes }.forEach { assertThat(it).isEqualTo(it.normalized()) }
    }
}

private fun ChatTheme.artworkId() = (background as ChatBackground.Art).artwork.id
