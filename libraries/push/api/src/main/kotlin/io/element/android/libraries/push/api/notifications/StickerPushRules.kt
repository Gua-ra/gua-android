/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.push.api.notifications

/** The default push rules do not match stickers. Without these rules, stickers do not trigger notifications. */
interface StickerPushRules {
    /** Call when a session starts and when the default notification mode changes. No-op while stickers are disabled. */
    fun update()
}
