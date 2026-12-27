/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.api

import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.gif.GifSearchPlaceholder
import org.junit.Test

class GifSearchPlaceholderTest {
    @Test
    fun `the exact language tag comes first, then the language, then nothing`() {
        val placeholder = GifSearchPlaceholder(byLanguage = mapOf("en" to "Search GIFs", "pt" to "Procurar GIFs", "PT-br" to "Buscar GIFs"))

        assertThat(placeholder.text("pt-BR")).isEqualTo("Buscar GIFs")
        assertThat(placeholder.text("pt-PT")).isEqualTo("Procurar GIFs")
        assertThat(placeholder.text("en-CA")).isEqualTo("Search GIFs")
        assertThat(placeholder.text("fr")).isNull()
    }

    @Test
    fun `a text for every language is used for all of them`() {
        assertThat(GifSearchPlaceholder(inEveryLanguage = "Search KLIPY").text("fr")).isEqualTo("Search KLIPY")
    }
}
