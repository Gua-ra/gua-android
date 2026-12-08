/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.chatbackground.impl

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.matrix.ui.chatbackground.LocalUnavailableArtworks
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EnsureNeverCalledWithParam
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.annotation.Config

/** The licence of the smiling maned wolf words its credit, so it reads the same in every language. */
@Config(qualifiers = "w411dp-h1500dp")
class ChatPhotoCreditTextTest : RobolectricTest() {
    @Test
    fun `in English the credit is Foto Gabriel Bonfa`() = assertCredits(
        licenceLine = "Foto: Gabriel Bonfa · All rights reserved",
        otherCredit = "Photo: Gerda Arendt",
    )

    @Config(qualifiers = "+pt-rBR")
    @Test
    fun `in Brazilian Portuguese the credit is Foto Gabriel Bonfa`() = assertCredits(
        licenceLine = "Foto: Gabriel Bonfa · Todos os direitos reservados",
        otherCredit = "Foto: Gerda Arendt",
    )

    @Config(qualifiers = "+es")
    @Test
    fun `in Spanish the credit is Foto Gabriel Bonfa`() = assertCredits(
        licenceLine = "Foto: Gabriel Bonfa · Todos los derechos reservados",
        otherCredit = "Foto: Gerda Arendt",
    )

    @Config(qualifiers = "+fr")
    @Test
    fun `in French the credit is Foto Gabriel Bonfa`() = assertCredits(
        licenceLine = "Foto: Gabriel Bonfa · Tous droits réservés",
        otherCredit = "Photo\u00A0: Gerda Arendt",
    )

    private fun assertCredits(licenceLine: String, otherCredit: String) = runAndroidComposeUiTest<ComponentActivity> {
        val wolf = ChatArtwork.PhotoManedWolfSmiling
        var state by mutableStateOf(aChatThemeState(current = wolf.theme))
        setContent {
            CompositionLocalProvider(LocalUnavailableArtworks provides emptySet()) {
                ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam())
            }
        }
        val wolfName = activity!!.getString(wolf.nameRes)
        onNode(hasText(licenceLine) and hasClickAction()).assertExists()
        state = aChatThemeState(current = wolf.theme, page = ChatThemePage.WallpaperPicker)
        onNode(hasScrollToIndexAction() and hasAnyDescendant(hasContentDescription(otherCredit, substring = true)))
            .performScrollToIndex(ChatArtwork.photos.indexOf(wolf))
        onNode(hasContentDescription("$wolfName, Foto: Gabriel Bonfa")).assertExists()
        state = aChatThemeState(showsPhotoCredits = true)
        val list = onNode(hasScrollToIndexAction())
        list.performScrollToIndex(ChatArtwork.photos.indexOf(wolf))
        onNode(hasText("Foto: Gabriel Bonfa") and hasParent(hasAnyChild(hasText(wolfName)))).assertExists()
        list.performScrollToIndex(ChatArtwork.photos.indexOf(ChatArtwork.PhotoLencoisLagoon))
        onNode(hasText(otherCredit) and hasParent(hasAnyChild(hasText(activity!!.getString(ChatArtwork.PhotoLencoisLagoon.nameRes))))).assertExists()
    }
}
