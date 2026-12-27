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

/**
 * Keeps connections, saved answers and the payment apps that were opened, per account and service, sealed with a key of this device.
 * Every change is one atomic edit, so nothing written after a removal can bring a connection back.
 */
interface ServiceConnectionStore {
    fun connections(sessionId: SessionId): Flow<List<StoredConnection>>

    suspend fun connection(sessionId: SessionId, service: ServiceOrigin): StoredConnection?

    /** Saves a new connection and returns the one it replaced, whose saved answers are gone with it. */
    suspend fun save(sessionId: SessionId, connection: StoredConnection): StoredConnection?

    /** Changes the connection that holds [token]; does nothing when it is gone or was replaced. */
    suspend fun update(sessionId: SessionId, service: ServiceOrigin, token: String, change: (StoredConnection) -> StoredConnection)

    /** Removes the connection that holds [token], and returns whether it was there. */
    suspend fun remove(sessionId: SessionId, service: ServiceOrigin, token: String): Boolean

    /** Removes everything of the accounts that are not in [sessionIds], and returns the removed connections. */
    suspend fun retainAccounts(sessionIds: Set<SessionId>): List<StoredConnection>
}

@Serializable
data class StoredConnection(
    val service: String,
    val token: String,
    /** In milliseconds since the epoch, on this device's clock. */
    val expiresAt: Long,
    /** Where approved cards of this service were shown. The connection ends with the last of them. */
    val sources: Set<StoredSource>,
    /** The saved answers by ref. */
    val answers: Map<String, StoredAnswer> = emptyMap(),
    val lastAppId: String? = null,
    /** The payment app the person chose where one name stands for two, by the id of that name. */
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
    /** In milliseconds since the epoch, on this device's clock, which decides when the answer is old. */
    val receivedAt: Long,
    val json: String,
) {
    override fun toString(): String = "StoredAnswer(redacted)"
}

/** Null when the saved answer no longer follows the rules of this version of the app. */
fun StoredAnswer.card(): LiveCard? = parseJsonObject(json)?.let(ServiceCardCodec::decodeLiveCard)

/** Keeps the newest answers only, since the saved data is rewritten as a whole on every change. */
fun StoredConnection.withAnswer(ref: String, answer: StoredAnswer): StoredConnection {
    val newest = (answers - ref + (ref to answer)).entries.sortedByDescending { it.value.receivedAt }.take(MAX_ANSWERS)
    return copy(answers = newest.associate { it.key to it.value })
}

/** Null for a stored service that is no longer a valid origin. */
fun StoredConnection.origin(): ServiceOrigin? = ServiceOrigin.parse(service)

fun StoredConnection.cardSources(): List<ServiceCardSource> {
    val origin = origin() ?: return emptyList()
    return sources.map { ServiceCardSource(sender = UserId(it.sender), service = origin, roomId = RoomId(it.roomId)) }
}

fun ServiceCardSource.stored() = StoredSource(sender = sender.value, roomId = roomId.value)
