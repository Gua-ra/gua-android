/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.api

import android.net.Uri
import io.element.android.libraries.core.mimetype.MimeTypes

interface ChatBackgroundPhotoProcessor {
    /** Returns an upright sRGB JPEG of at most 2048 px on the longest side, without the original metadata. */
    suspend fun process(uri: Uri): Result<ChatBackgroundPhotoUpload>
}

@Suppress("UseDataClass")
class ChatBackgroundPhotoUpload(
    val data: ByteArray,
    val width: Int,
    val height: Int,
    val blurhash: String?,
) {
    val mimetype: String get() = MimeTypes.Jpeg
}
