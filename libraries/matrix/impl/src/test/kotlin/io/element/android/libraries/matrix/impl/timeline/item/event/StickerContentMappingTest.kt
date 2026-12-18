/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.timeline.item.event

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrix.api.timeline.item.event.StickerContent
import io.element.android.libraries.matrix.impl.fixtures.fakes.FakeFfiMediaSource
import org.junit.Test
import org.matrix.rustcomponents.sdk.ImageInfo
import org.matrix.rustcomponents.sdk.MsgLikeContent
import org.matrix.rustcomponents.sdk.MsgLikeKind
import org.matrix.rustcomponents.sdk.TimelineItemContent

class StickerContentMappingTest {
    /** Saving a received sticker relies on both: plain media carries its JSON too, and the body arrives as the filename. */
    @Test
    fun `a plain sticker keeps the JSON of its source and passes its body as the filename`() {
        val url = "mxc://gua.global/wave"
        val sticker = TimelineItemContent.MsgLike(
            content = MsgLikeContent(
                kind = MsgLikeKind.Sticker(
                    body = "Waving cat",
                    info = ImageInfo(
                        height = 160u,
                        width = 160u,
                        mimetype = "image/webp",
                        size = 900u,
                        thumbnailInfo = null,
                        thumbnailSource = null,
                        blurhash = null,
                        isAnimated = true,
                    ),
                    source = FakeFfiMediaSource(url),
                ),
                threadRoot = null,
                inReplyTo = null,
                threadSummary = null,
            ),
        )

        val mapped = TimelineEventContentMapper().map(sticker) as StickerContent

        assertThat(mapped.source).isEqualTo(MediaSource(url, """{"url":"$url"}"""))
        assertThat(mapped.filename).isEqualTo("Waving cat")
        assertThat(mapped.body).isNull()
        assertThat(mapped.info.isAnimated).isTrue()
    }
}
