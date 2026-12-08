/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundPreset
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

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
    fun `a library build has no licensed asset, so the restricted artwork is unavailable`() = runAndroidComposeUiTest<ComponentActivity> {
        var unavailable: Set<ChatArtwork>? = null
        setContent { unavailable = rememberUnavailableArtworks() }
        waitForIdle()
        assertThat(unavailable).containsExactly(wolf)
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
}
