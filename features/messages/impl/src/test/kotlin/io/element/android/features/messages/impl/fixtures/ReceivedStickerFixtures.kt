/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.fixtures

import io.element.android.features.messages.impl.timeline.factories.event.TimelineItemContentStickerFactory
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemStickerContent
import io.element.android.libraries.androidutils.filesize.FakeFileSizeFormatter
import io.element.android.libraries.matrix.api.media.ImageInfo
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrix.test.timeline.aStickerContent
import io.element.android.libraries.mediaviewer.test.util.FileExtensionExtractorWithoutValidation

const val A_STICKER_URL = "mxc://gua.global/wave"

/** A plain source as the SDK mapper builds it: the JSON is always there. */
fun aPlainStickerSource(url: String = A_STICKER_URL) = MediaSource(url, """{"url":"$url"}""")

/** Some bridges send a sticker's media encrypted, as the `file` of an attachment. */
fun anEncryptedStickerSource(url: String = A_STICKER_URL) = MediaSource(
    url = url,
    json = """{"file":{"url":"$url","key":{"kty":"oct","key_ops":["encrypt","decrypt"],"alg":"A256CTR","k":"aWF6","ext":true},""" +
        """"iv":"w+sE15fzSc0AAAAAAAAAAA","hashes":{"sha256":"fdSLu/YkRx3Wyh3KQabP3rd6+SFiKg5lsJZQHtkSAYA"},"v":"v2"}}""",
)

fun aStickerInfo(
    width: Long? = 160,
    height: Long? = 120,
    mimetype: String? = "image/webp",
    size: Long? = 900,
    isAnimated: Boolean? = null,
) = ImageInfo(
    height = height,
    width = width,
    mimetype = mimetype,
    size = size,
    thumbnailInfo = null,
    thumbnailSource = null,
    blurhash = null,
    isAnimated = isAnimated,
)

/** The timeline content of an `m.sticker` event, whose `body` the SDK mapper passes as the filename. */
fun aReceivedStickerContent(
    body: String = "Waving cat",
    source: MediaSource = aPlainStickerSource(),
    info: ImageInfo = aStickerInfo(),
) = TimelineItemContentStickerFactory(FakeFileSizeFormatter(), FileExtensionExtractorWithoutValidation())
    .create(aStickerContent(filename = body, body = null, info = info, mediaSource = source)) as TimelineItemStickerContent
