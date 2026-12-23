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
     * A fallback reply in a thread, as a plain message in a thread view or a reply from the main chat sends.
     * [latestEventId] is the thread's latest event, or the message answered from the main chat.
     */
    data class Thread(val rootId: ThreadId, val latestEventId: EventId) : StickerRelation

    /** A reply to a chosen message of a thread: unlike [Thread], the reply is not a fallback, so clients with threads show it too. */
    data class ThreadReply(val rootId: ThreadId, val eventId: EventId) : StickerRelation
}
