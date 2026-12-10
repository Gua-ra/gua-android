/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundPreset
import io.element.android.libraries.chatbackground.api.ChatBubbleColor
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.chatbackground.api.nameRes
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class ChatArtworkAvailabilityTest : RobolectricTest() {
    private val wolf = ChatArtwork.PhotoManedWolfSmiling
    private val listed = ChatArtwork.entries.flatMap { listOf(it.lightFile, it.darkFile) }.toSet() + ChatArtwork.NOISE_FILE + "manifest.json"

    @Test
    fun `a restricted artwork is unavailable while its file is not in the assets`() {
        assertThat(unavailableArtworks(listed - wolf.lightFile)).containsExactly(wolf)
        assertThat(unavailableArtworks(listed)).isEmpty()
        assertThat(unavailableArtworks(emptyList())).containsExactly(wolf)
    }

    @Test
    fun `an unavailable artwork resolves to its fallback preset and everything else to itself`() {
        assertThat(ChatBackground.Art(wolf).resolved(setOf(wolf))).isEqualTo(ChatBackground.Preset(ChatBackgroundPreset.Mint))
        assertThat(ChatBackground.Art(wolf).resolved(emptySet())).isEqualTo(ChatBackground.Art(wolf))
        val others = listOf(ChatBackground.None, ChatBackground.Preset(ChatBackgroundPreset.Sky), ChatBackground.Art(ChatArtwork.Silk), aChatBackgroundPhoto())
        others.forEach { assertThat(it.resolved(setOf(wolf))).isEqualTo(it) }
    }

    @Test
    fun `a theme with an artwork this build lacks shows and names its fallback, keeping its bubbles`() {
        val theme = ChatTheme(ChatBackground.Art(wolf), ChatBubbleColor.Blue, ChatBubbleColor.Purple)
        val shown = theme.resolved(setOf(wolf))
        assertThat(shown).isEqualTo(ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Mint), ChatBubbleColor.Blue, ChatBubbleColor.Purple))
        assertThat(shown.nameRes(isLight = true)).isEqualTo(ChatBackgroundPreset.Mint.nameRes)
        assertThat(theme.resolved(emptySet())).isEqualTo(theme)
    }

    @Test
    fun `a library build has no licensed asset, so the restricted artwork is unavailable`() = runAndroidComposeUiTest<ComponentActivity> {
        var unavailable: Set<ChatArtwork>? = null
        setContent { unavailable = rememberUnavailableArtworks() }
        waitForIdle()
        assertThat(unavailable).containsExactly(wolf)
    }

    @OptIn(DelicateCoilApi::class)
    @Test
    fun `a chat themed with a restricted artwork this build lacks never loads it, so it draws the fallback`() = runAndroidComposeUiTest<ComponentActivity> {
        val requested = CopyOnWriteArrayList<String>()
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(activity!!)
                .components {
                    add(Interceptor { chain ->
                        requested += chain.request.data.toString()
                        ErrorResult(null, chain.request, IllegalStateException("tests load no images"))
                    })
                }
                .build()
        )
        try {
            setContent {
                Column {
                    ChatBackgroundCanvas(background = ChatBackground.Art(wolf), modifier = Modifier.size(90.dp, 160.dp))
                    ChatBackgroundCanvas(background = ChatBackground.Art(ChatArtwork.Silk), modifier = Modifier.size(90.dp, 160.dp))
                }
            }
            waitUntil(timeoutMillis = 5_000) { requested.isNotEmpty() }
            waitForIdle()
            assertThat(requested.map { it.substringAfterLast('/') }).containsAnyOf(ChatArtwork.Silk.lightFile, ChatArtwork.Silk.darkFile)
            assertThat(requested.filter { wolf.lightFile in it }).isEmpty()
        } finally {
            SingletonImageLoader.reset()
        }
    }

    @Test
    fun `a preview never shows a restricted artwork`() = runAndroidComposeUiTest<ComponentActivity> {
        var unavailable: Set<ChatArtwork>? = null
        setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) { unavailable = rememberUnavailableArtworks() }
        }
        waitForIdle()
        assertThat(unavailable).containsExactly(wolf)
    }

    @Test
    fun `a test can stand in for a build that holds the restricted artwork`() = runAndroidComposeUiTest<ComponentActivity> {
        var unavailable: Set<ChatArtwork>? = null
        setContent {
            CompositionLocalProvider(LocalInspectionMode provides true, LocalUnavailableArtworks provides emptySet()) {
                unavailable = rememberUnavailableArtworks()
            }
        }
        waitForIdle()
        assertThat(unavailable).isEmpty()
    }
}
