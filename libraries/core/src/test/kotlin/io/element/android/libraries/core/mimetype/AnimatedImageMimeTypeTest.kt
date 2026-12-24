/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.core.mimetype

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.Base64

class AnimatedImageMimeTypeTest {
    private val animatedWebp = decode(
        "UklGRogAAABXRUJQVlA4WAoAAAACAAAAAwAAAwAAQU5JTQYAAAAAAAAAAABBTk1GKgAAAAAAAAAAAAMAAAMAAGQAAAJWUDhMEQAAAC8DwAAAB1C8ehS5/4GI" +
        "6H8AAEFOTUYqAAAAAAAAAAAAAwAAAwAAZAAAAFZQOEwRAAAALwPAAAAHUO7qF6X/gYjofwAA",
    )
    private val animatedWebpWithOneFrame = decode(
        "UklGRlYAAABXRUJQVlA4WAoAAAACAAAAAwAAAwAAQU5JTQYAAAAAAAAAAABBTk1GKgAAAAAAAAAAAAMAAAMAAGQAAAJWUDhMEQAAAC8DwAAAB1C8ehS5/4GI" +
        "6H8AAA==",
    )
    private val stillWebpWithTransparency = decode(
        "UklGRl4AAABXRUJQVlA4WAoAAAAQAAAAAwAAAwAAQUxQSAoAAAABB1CtiAhERP8DVlA4IC4AAAAQAgCdASoEAAQAAUAmJaACdLoB+AH4AAPIAP7tTd/9QWCs" +
        "y/ew/+jBcBwPeEAA",
    )
    private val stillWebp = decode(
        "UklGRh4AAABXRUJQVlA4TBEAAAAvA8AAAAdQvHoUuf+BiOh/AAA=",
    )
    private val animatedGif = decode(
        "R0lGODlhBAAEAIEAAB54yAAAAAAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQACgAAACwAAAAABAAEAAAICQABCBxIsCCAgAAh+QQBCgABACwAAAAABAAE" +
        "AIH63CgAAAAAAAAAAAAICQABCBxIsCCAgAA7",
    )
    private val animatedGifWithColorsPerFrame = decode(
        "R0lGODlhBAAEAAEAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQACgAAACwAAAAABAAEAIEeeMgAAAAAAAAAAAAICQABCBxIsCCAgAAh+QQBCgABACwAAAAABAAE" +
        "AIH63CgAAAAAAAAAAAAICQABCBxIsCCAgAA7",
    )
    private val gifWithOneFrame = decode(
        "R0lGODdhBAAEAIEAAB54yAAAAAAAAAAAACwAAAAABAAEAAAICQABCBxIsCCAgAA7",
    )

    @Test
    fun `an image with more than one frame is animated`() {
        assertThat(animatedWebp.mimeType()).isEqualTo(MimeTypes.WebP)
        assertThat(animatedGif.mimeType()).isEqualTo(MimeTypes.Gif)
        assertThat(animatedGifWithColorsPerFrame.mimeType()).isEqualTo(MimeTypes.Gif)
    }

    @Test
    fun `an image with one frame is not animated, also when its format or its header allows more`() {
        assertThat(gifWithOneFrame.mimeType()).isNull()
        assertThat(animatedWebpWithOneFrame.mimeType()).isNull()
        assertThat(stillWebp.mimeType()).isNull()
        assertThat(stillWebpWithTransparency.mimeType()).isNull()
    }

    @Test
    fun `a file that ends early or is something else is not animated`() {
        for ((image, secondFrame) in listOf(animatedWebp to 94, animatedGif to 82)) {
            for (size in 0..secondFrame) assertThat(image.copyOf(size).mimeType()).isNull()
        }
        assertThat("RIFF    WAVEfmt ".toByteArray().mimeType()).isNull()
        assertThat("GIF is only the first word of this text, and no picture".toByteArray().mimeType()).isNull()
    }

    private fun ByteArray.mimeType() = inputStream().animatedImageMimeType()

    private fun decode(base64: String) = Base64.getDecoder().decode(base64)
}
