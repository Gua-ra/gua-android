/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.store

import io.element.android.features.servicecards.api.card.LiveCard
import io.element.android.features.servicecards.api.card.ServiceCardCodec
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceOrigin
import io.element.android.features.servicecards.api.json.parseJsonObject
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.core.UserId
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

private const val MAX_ANSWERS = 24

/** Implementations must apply each change in a single transaction. Otherwise a late write could restore a removed connection. */
interface ServiceConnectionStore {
    fun connections(sessionId: SessionId): Flow<List<StoredConnection>>

    suspend fun connection(sessionId: SessionId, service: ServiceOrigin): StoredConnection?

    /** Returns the replaced connection, or null when there was none or saving failed. */
    suspend fun save(sessionId: SessionId, connection: StoredConnection): StoredConnection?

    /** Has no effect when the connection with this [token] was removed or replaced. */
    suspend fun update(sessionId: SessionId, service: ServiceOrigin, token: String, change: (StoredConnection) -> StoredConnection)

    suspend fun remove(sessionId: SessionId, service: ServiceOrigin, token: String): Boolean

    /** Returns the removed connections. */
    suspend fun retainAccounts(sessionIds: Set<SessionId>): List<StoredConnection>
}

@Serializable
data class StoredConnection(
    val service: String,
    val token: String,
    /** In milliseconds since the epoch, on this device's clock. */
    val expiresAt: Long,
    /** The connection ends when the last source is removed. */
    val sources: Set<StoredSource>,
    /** Stored responses keyed by card ref. */
    val answers: Map<String, StoredAnswer> = emptyMap(),
    val lastAppId: String? = null,
    /** Selected target IDs keyed by app ID, for apps with two targets. */
    val chosenTargetIds: Map<String, String> = emptyMap(),
) {
    override fun toString(): String = "StoredConnection(redacted)"
}

@Serializable
data class StoredSource(
    val sender: String,
    val roomId: String,
)

@Serializable
data class StoredAnswer(
    /** In milliseconds since the epoch, on this device's clock. */
    val receivedAt: Long,
    val json: String,
) {
    override fun toString(): String = "StoredAnswer(redacted)"
}

/** Returns null when the stored response is not valid for this app version. */
fun StoredAnswer.card(): LiveCard? = parseJsonObject(json)?.let(ServiceCardCodec::decodeLiveCard)

/** Retains only the newest responses because every update rewrites the whole entry. */
fun StoredConnection.withAnswer(ref: String, answer: StoredAnswer): StoredConnection {
    val newest = (answers - ref + (ref to answer)).entries.sortedByDescending { it.value.receivedAt }.take(MAX_ANSWERS)
    return copy(answers = newest.associate { it.key to it.value })
}

fun StoredConnection.origin(): ServiceOrigin? = ServiceOrigin.parse(service)

fun StoredConnection.cardSources(): List<ServiceCardSource> {
    val origin = origin() ?: return emptyList()
    return sources.map { ServiceCardSource(sender = UserId(it.sender), service = origin, roomId = RoomId(it.roomId)) }
}

fun ServiceCardSource.stored() = StoredSource(sender = sender.value, roomId = roomId.value)
