/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.core.mimetype

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GifFileNamesTest {
    @Test
    fun `only the extension of a GIF is left out, once and at the end`() {
        assertThat("Bom dia: a capybara.webp".withoutGifExtension()).isEqualTo("Bom dia: a capybara")
        assertThat("GIF.GIF".withoutGifExtension()).isEqualTo("GIF")
        assertThat("cat.gif.webp".withoutGifExtension()).isEqualTo("cat.gif")
        for (name in listOf("photo.png", "a webp", "cat.webp again", ".gif", "")) {
            assertThat(name.withoutGifExtension()).isEqualTo(name)
        }
    }
}
