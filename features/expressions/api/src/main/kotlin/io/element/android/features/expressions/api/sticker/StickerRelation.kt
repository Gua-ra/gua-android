/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.api.sticker

import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.ThreadId

sealed interface StickerRelation {
    data object None : StickerRelation

    data class Reply(val eventId: EventId) : StickerRelation

    /**
     * A thread message with a reply fallback: `is_falling_back` is true.
     * [latestEventId] is the latest event of the thread, or the replied-to event when replying from the main timeline.
     */
    data class Thread(val rootId: ThreadId, val latestEventId: EventId) : StickerRelation

    /** A reply to a specific event within a thread: `is_falling_back` is false. */
    data class ThreadReply(val rootId: ThreadId, val eventId: EventId) : StickerRelation
}
