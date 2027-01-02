/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.parseJsonObject
import io.element.android.features.messages.impl.fixtures.A_STICKER_URL
import io.element.android.features.messages.impl.fixtures.aPlainStickerSource
import io.element.android.features.messages.impl.fixtures.aReceivedStickerContent
import io.element.android.features.messages.impl.fixtures.aStickerInfo
import io.element.android.features.messages.impl.fixtures.anEncryptedStickerSource
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemStickerContent
import io.element.android.libraries.matrix.api.media.MediaSource
import org.junit.Test

class ReceivedStickerImageTest {
    @Test
    fun `a received sticker keeps its name, address and file details`() {
        assertSaved(
            content = aReceivedStickerContent(),
            expected = """{"body":"Waving cat","info":{"h":120,"mimetype":"image/webp","size":900,"w":160},"url":"$A_STICKER_URL"}""",
        )
    }

    // The same event and result as iOS's TimelineStickerSheetViewModelTests.
    @Test
    fun `an animated sticker is saved as on iOS`() {
        assertSaved(
            content = aReceivedStickerContent(
                body = "Dance",
                source = aPlainStickerSource("mxc://gua.global/dance"),
                info = aStickerInfo(mimetype = "image/gif", size = 300, isAnimated = true),
            ),
            expected = """{"body":"Dance","info":{"h":120,"is_animated":true,"mimetype":"image/gif","size":300,"w":160},"url":"mxc://gua.global/dance"}""",
        )
    }

    @Test
    fun `a GIF sent without the animated flag is saved without it`() {
        val content = aReceivedStickerContent(info = aStickerInfo(mimetype = "image/gif"))
        assertThat(content.showsAsAnimated).isTrue()
        assertSaved(
            content = content,
            expected = """{"body":"Waving cat","info":{"h":120,"mimetype":"image/gif","size":900,"w":160},"url":"$A_STICKER_URL"}""",
        )
    }

    @Test
    fun `details the sender left out are not made up`() {
        assertSaved(
            content = aReceivedStickerContent(
                body = " ",
                info = aStickerInfo(width = null, height = null, mimetype = null, size = null),
            ),
            expected = """{"info":{},"url":"$A_STICKER_URL"}""",
        )
    }

    @Test
    fun `a size of zero is left out and an unusual mimetype is kept`() {
        assertSaved(
            content = aReceivedStickerContent(info = aStickerInfo(width = 0, height = 0, mimetype = "video/lottie+json", size = 0)),
            expected = """{"body":"Waving cat","info":{"mimetype":"video/lottie+json"},"url":"$A_STICKER_URL"}""",
        )
    }

    @Test
    fun `a fragment after the address is dropped`() {
        assertThat(aReceivedStickerContent(source = aPlainStickerSource("$A_STICKER_URL#auto")).toStickerImage()?.url).isEqualTo(A_STICKER_URL)
    }

    @Test
    fun `an encrypted sticker cannot be saved`() {
        assertThat(aReceivedStickerContent(source = anEncryptedStickerSource()).toStickerImage()).isNull()
    }

    @Test
    fun `a sticker without an mxc address cannot be saved`() {
        assertThat(aReceivedStickerContent(source = aPlainStickerSource("https://example.org/cat.webp")).toStickerImage()).isNull()
        assertThat(aReceivedStickerContent(source = MediaSource("")).toStickerImage()).isNull()
    }

    private fun assertSaved(content: TimelineItemStickerContent, expected: String) {
        assertThat(content.toStickerImage()?.toJson()).isEqualTo(parseJsonObject(expected))
    }
}
