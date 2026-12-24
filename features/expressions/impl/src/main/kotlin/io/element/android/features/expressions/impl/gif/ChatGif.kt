/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import androidx.compose.runtime.Immutable
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.media.MediaSource

/** Where a GIF was seen, and nothing about the GIF but its shape. */
data class ChatGifEntry(
    val roomId: RoomId,
    val eventId: EventId,
    val lastSeen: Long,
    val width: Int?,
    val height: Int?,
) {
    fun isSameMessage(other: ChatGifEntry) = roomId == other.roomId && eventId == other.eventId
}

/** A GIF as its message describes it now. */
@Immutable
data class ChatGif(
    val entry: ChatGifEntry,
    val roomName: String?,
    val source: MediaSource,
    val mimeType: String?,
    val fileSize: Long?,
) {
    /**
     * Two GIFs with one of these in common are the same picture. A new upload has a new address, and a new key in an encrypted chat,
     * so the size in bytes and the shape have to tell.
     */
    val pictures: Set<Any>
        get() = setOfNotNull(source.safeUrl, fileSize?.takeIf { it > 0 }?.let { Triple(it, entry.width, entry.height) })
}
