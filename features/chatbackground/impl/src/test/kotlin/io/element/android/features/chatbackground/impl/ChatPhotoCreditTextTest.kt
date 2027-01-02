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
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.matrix.ui.chatbackground.LocalUnavailableArtworks
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EnsureNeverCalledWithParam
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.annotation.Config

/** The licence of [ChatArtwork.PhotoManedWolfSmiling] prescribes the credit "Foto: Gabriel Bonfa" in every language. */
@Config(qualifiers = "w411dp-h1500dp")
class ChatPhotoCreditTextTest : RobolectricTest() {
    @Test
    fun `the credit keeps its prescribed wording in English`() = assertCredits(
        licenceLine = "Foto: Gabriel Bonfa · All rights reserved",
        otherCredit = "Photo: Wilfredo Rodríguez (Wilfredor)",
    )

    @Config(qualifiers = "+pt-rBR")
    @Test
    fun `the credit keeps its prescribed wording in Brazilian Portuguese`() = assertCredits(
        licenceLine = "Foto: Gabriel Bonfa · Todos os direitos reservados",
        otherCredit = "Foto: Wilfredo Rodríguez (Wilfredor)",
    )

    @Config(qualifiers = "+es")
    @Test
    fun `the credit keeps its prescribed wording in Spanish`() = assertCredits(
        licenceLine = "Foto: Gabriel Bonfa · Todos los derechos reservados",
        otherCredit = "Foto: Wilfredo Rodríguez (Wilfredor)",
    )

    @Config(qualifiers = "+fr")
    @Test
    fun `the credit keeps its prescribed wording in French`() = assertCredits(
        licenceLine = "Foto: Gabriel Bonfa · Tous droits réservés",
        otherCredit = "Photo\u00A0: Wilfredo Rodríguez (Wilfredor)",
    )

    private fun assertCredits(licenceLine: String, otherCredit: String) = runAndroidComposeUiTest<ComponentActivity> {
        val wolf = ChatArtwork.PhotoManedWolfSmiling
        var state by mutableStateOf(aChatThemeState(preview = ChatThemePreview(wolf.theme, wolf.theme)))
        setContent {
            CompositionLocalProvider(LocalUnavailableArtworks provides emptySet()) {
                ChatThemeView(state = state, onBackClick = EnsureNeverCalled(), onOpenUrl = EnsureNeverCalledWithParam())
            }
        }
        val wolfName = activity!!.getString(wolf.nameRes)
        onNode(hasText(licenceLine) and hasClickAction()).assertExists()
        state = aChatThemeState(showsPhotoCredits = true)
        val list = onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText(wolfName))
        onNodeWithText(wolfName).assertTextEquals(wolfName, "Foto: Gabriel Bonfa")
        val otherName = activity!!.getString(ChatArtwork.PhotoGrutaAzul.nameRes)
        list.performScrollToNode(hasText(otherName))
        onNodeWithText(otherName).assertTextEquals(otherName, otherCredit)
    }
}
