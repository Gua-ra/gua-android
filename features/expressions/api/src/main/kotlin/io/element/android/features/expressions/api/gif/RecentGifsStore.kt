/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.api.gif

import kotlinx.coroutines.flow.Flow

/** The ids of the GIFs sent from this device, newest first, apart for each provider. */
interface RecentGifsStore {
    fun recents(provider: String): Flow<List<String>>

    suspend fun add(id: String, provider: String)

    suspend fun remove(id: String, provider: String)

    companion object {
        /** For each provider. */
        const val MAX_RECENTS = 30
    }
}
