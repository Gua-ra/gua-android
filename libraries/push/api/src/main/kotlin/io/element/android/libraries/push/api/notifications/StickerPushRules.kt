/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.push.api.notifications

/** The account's push rules for stickers. No default rule covers stickers, so without these they never notify. */
interface StickerPushRules {
    /**
     * Makes stickers notify in the chats whose messages notify by default, and in no others.
     * Call it when a session starts and when the default changes. It does nothing while stickers are off.
     */
    fun update()
}
