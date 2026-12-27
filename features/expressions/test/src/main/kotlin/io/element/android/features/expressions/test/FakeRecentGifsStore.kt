/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.test

import io.element.android.features.expressions.api.gif.RecentGifsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class FakeRecentGifsStore(
    initialRecents: Map<String, List<String>> = emptyMap(),
) : RecentGifsStore {
    private val recentsByProvider = MutableStateFlow(initialRecents)

    override fun recents(provider: String): Flow<List<String>> = recentsByProvider.map { it[provider].orEmpty() }

    override suspend fun add(id: String, provider: String) = update(provider) { recents ->
        (listOf(id) + recents.filterNot { it == id }).take(RecentGifsStore.MAX_RECENTS)
    }

    override suspend fun remove(id: String, provider: String) = update(provider) { recents -> recents.filterNot { it == id } }

    private fun update(provider: String, transform: (List<String>) -> List<String>) =
        recentsByProvider.update { it + (provider to transform(it[provider].orEmpty())) }
}
