/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.api.gif

import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId

data class SeenGif(
    val eventId: EventId,
    val width: Int?,
    val height: Int?,
)

/** Which GIFs of the chats the user has seen. It is kept on this device only, and nothing about it is ever logged. */
interface SeenGifs {
    /** One for each time a chat is opened. It lives until the chat is closed, also while another screen covers the chat. */
    fun openChat(roomId: RoomId): GifsOnScreen
}

/** The GIFs that are on the user's screen in one open chat. */
interface GifsOnScreen {
    /**
     * Takes all of them, the newest first, and remembers the ones that were not there before.
     * Only while the media previews setting shows the media of the chat.
     */
    suspend fun update(gifs: List<SeenGif>)
}
