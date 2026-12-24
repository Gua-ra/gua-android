/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.zacsweers.metro.Inject
import io.element.android.features.expressions.api.parseJsonObject
import io.element.android.features.expressions.impl.ExpressionsPreferences
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

data class RememberedGifs(
    /** Newest first. */
    val entries: List<ChatGifEntry> = emptyList(),
    /** The chats whose GIFs the user does not want to be remembered. */
    val hiddenRooms: Set<RoomId> = emptySet(),
)

/** A failure to store is returned and never logged: these ids say where the user saw what. */
@Inject
class ChatGifsStore(
    private val preferences: ExpressionsPreferences,
) {
    val content: Flow<RememberedGifs> = preferences.store.data
        .map { decode(it[KEY]) }
        .catch { emit(RememberedGifs()) }

    suspend fun remember(entries: List<ChatGifEntry>): Result<Unit> = update { content ->
        val seen = entries.filterNot { it.roomId in content.hiddenRooms }
        val others = content.entries.filterNot { entry -> seen.any(entry::isSameMessage) }
        content.copy(entries = (seen + others).take(MAX_ENTRIES))
    }

    suspend fun remove(entries: List<ChatGifEntry>): Result<Unit> = update { content ->
        content.copy(entries = content.entries.filterNot { entry -> entries.any(entry::isSameMessage) })
    }

    suspend fun hideRoom(roomId: RoomId): Result<Unit> = update { content ->
        RememberedGifs(entries = content.entries.filterNot { it.roomId == roomId }, hiddenRooms = content.hiddenRooms + roomId)
    }

    suspend fun showHiddenRooms(): Result<Unit> = update { it.copy(hiddenRooms = emptySet()) }

    suspend fun clear(): Result<Unit> = update { it.copy(entries = emptyList()) }

    private suspend fun update(transform: (RememberedGifs) -> RememberedGifs): Result<Unit> = runCatchingExceptions {
        preferences.store.edit { it[KEY] = encode(transform(decode(it[KEY]))) }
    }

    private fun decode(json: String?): RememberedGifs {
        val content = parseJsonObject(json)
        return RememberedGifs(
            entries = (content["entries"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::decodeEntry) },
            hiddenRooms = (content["hidden_rooms"] as? JsonArray).orEmpty().mapNotNull { it.string()?.let(::RoomId) }.toSet(),
        )
    }

    private fun decodeEntry(json: JsonObject): ChatGifEntry? = ChatGifEntry(
        roomId = RoomId(json["room_id"].string() ?: return null),
        eventId = EventId(json["event_id"].string() ?: return null),
        lastSeen = (json["last_seen"] as? JsonPrimitive)?.longOrNull ?: return null,
        width = (json["w"] as? JsonPrimitive)?.intOrNull,
        height = (json["h"] as? JsonPrimitive)?.intOrNull,
    )

    private fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.contentOrNull

    private fun encode(content: RememberedGifs): String = buildJsonObject {
        put("entries", JsonArray(content.entries.map(::encodeEntry)))
        put("hidden_rooms", JsonArray(content.hiddenRooms.map { JsonPrimitive(it.value) }))
    }.toString()

    private fun encodeEntry(entry: ChatGifEntry): JsonObject = buildJsonObject {
        put("room_id", JsonPrimitive(entry.roomId.value))
        put("event_id", JsonPrimitive(entry.eventId.value))
        put("last_seen", JsonPrimitive(entry.lastSeen))
        entry.width?.let { put("w", JsonPrimitive(it)) }
        entry.height?.let { put("h", JsonPrimitive(it)) }
    }

    companion object {
        const val MAX_ENTRIES = 300
        private val KEY = stringPreferencesKey("chat_gifs")
    }
}
