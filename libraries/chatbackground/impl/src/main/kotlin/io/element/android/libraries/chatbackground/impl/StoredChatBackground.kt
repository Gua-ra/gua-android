/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.impl

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class StoredChatBackground(
    @SerialName("content") val contentJson: String,
    @SerialName("event_id") val eventId: String?,
    /** `origin_server_ts` in milliseconds. A local change uses the previous timestamp plus 1 until the server confirms it. */
    @SerialName("ts") val timestamp: Long,
)
