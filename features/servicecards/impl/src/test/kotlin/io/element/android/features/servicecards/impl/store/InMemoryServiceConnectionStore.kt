/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.store

import io.element.android.features.servicecards.api.card.ServiceOrigin
import io.element.android.libraries.matrix.api.core.SessionId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class InMemoryServiceConnectionStore : ServiceConnectionStore {
    private val accounts = MutableStateFlow(emptyMap<SessionId, List<StoredConnection>>())

    fun current(sessionId: SessionId): List<StoredConnection> = accounts.value[sessionId].orEmpty()

    override fun connections(sessionId: SessionId): Flow<List<StoredConnection>> = accounts.map { it[sessionId].orEmpty() }.distinctUntilChanged()

    override suspend fun connection(sessionId: SessionId, service: ServiceOrigin): StoredConnection? = current(sessionId).find { it.service == service.value }

    override suspend fun save(sessionId: SessionId, connection: StoredConnection): StoredConnection? {
        val replaced = current(sessionId).find { it.service == connection.service }
        set(sessionId, current(sessionId).filter { it.service != connection.service } + connection)
        return replaced
    }

    override suspend fun update(sessionId: SessionId, service: ServiceOrigin, token: String, change: (StoredConnection) -> StoredConnection) {
        set(sessionId, current(sessionId).map { if (it.service == service.value && it.token == token) change(it) else it })
    }

    override suspend fun remove(sessionId: SessionId, service: ServiceOrigin, token: String): Boolean {
        val kept = current(sessionId).filterNot { it.service == service.value && it.token == token }
        return (kept.size < current(sessionId).size).also { set(sessionId, kept) }
    }

    override suspend fun retainAccounts(sessionIds: Set<SessionId>): List<StoredConnection> {
        val removed = accounts.value.filterKeys { it !in sessionIds }.values.flatten()
        accounts.value = accounts.value.filterKeys { it in sessionIds }
        return removed
    }

    private fun set(sessionId: SessionId, connections: List<StoredConnection>) {
        accounts.value = accounts.value + (sessionId to connections)
    }
}
