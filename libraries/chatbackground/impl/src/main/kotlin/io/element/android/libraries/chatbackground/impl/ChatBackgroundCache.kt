/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.impl

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.core.data.tryOrNull
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.preferences.api.store.SessionDataStores
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

interface ChatBackgroundCache {
    suspend fun load(): Map<RoomId, StoredChatBackground>

    /** Stores [stored] as the most recently used entry. */
    suspend fun save(roomId: RoomId, stored: StoredChatBackground)

    suspend fun loadDefaultTheme(): String?

    suspend fun saveDefaultTheme(contentJson: String)

    /** A failure is a record that could not be read, which may still name a photo in use. */
    suspend fun loadDefaultPhoto(): Result<LocalDefaultPhoto?>

    suspend fun saveDefaultPhoto(photo: LocalDefaultPhoto): Result<Unit>

    /** Removes the record only while it names [fileName]. */
    suspend fun forgetDefaultPhoto(fileName: String)
}

// Lives in the session directory, so signing out deletes it.
@SingleIn(SessionScope::class)
@ContributesBinding(SessionScope::class)
class DataStoreChatBackgroundCache(
    matrixClient: MatrixClient,
    sessionDataStores: SessionDataStores,
    @SessionCoroutineScope sessionCoroutineScope: CoroutineScope,
) : ChatBackgroundCache {
    private val store = sessionDataStores.get(File(matrixClient.sessionPaths.fileDirectory, "chat-backgrounds.preferences_pb"), sessionCoroutineScope)
    private val entriesKey = stringPreferencesKey("entries")
    private val defaultThemeKey = stringPreferencesKey("default_theme")
    private val defaultPhotoKey = stringPreferencesKey("default_photo")

    override suspend fun load(): Map<RoomId, StoredChatBackground> {
        val json = tryOrNull { store.data.first()[entriesKey] } ?: return emptyMap()
        val entries = tryOrNull { Json.decodeFromString<List<CacheEntry>>(json) }.orEmpty()
        return entries.mapNotNull { entry -> tryOrNull { RoomId(entry.roomId) }?.let { it to entry.stored } }.toMap()
    }

    override suspend fun save(roomId: RoomId, stored: StoredChatBackground) {
        tryOrNull {
            store.edit { preferences ->
                val entries = preferences[entriesKey]?.let { tryOrNull { Json.decodeFromString<List<CacheEntry>>(it) } }.orEmpty()
                val updated = listOf(CacheEntry(roomId.value, stored)) + entries.filter { it.roomId != roomId.value }
                preferences[entriesKey] = Json.encodeToString(updated.take(MAX_ROOMS))
            }
        }
    }

    override suspend fun loadDefaultTheme(): String? = tryOrNull { store.data.first()[defaultThemeKey] }

    override suspend fun saveDefaultTheme(contentJson: String) {
        tryOrNull { store.edit { it[defaultThemeKey] = contentJson } }
    }

    override suspend fun loadDefaultPhoto(): Result<LocalDefaultPhoto?> = runCatchingExceptions { store.data.first().defaultPhoto() }

    override suspend fun saveDefaultPhoto(photo: LocalDefaultPhoto): Result<Unit> = runCatchingExceptions {
        store.edit { it[defaultPhotoKey] = Json.encodeToString(photo) }
    }.map { }

    override suspend fun forgetDefaultPhoto(fileName: String) {
        tryOrNull {
            store.edit { if (it.defaultPhoto()?.fileName == fileName) it.remove(defaultPhotoKey) }
        }
    }

    private fun Preferences.defaultPhoto(): LocalDefaultPhoto? = this[defaultPhotoKey]?.let { Json.decodeFromString<LocalDefaultPhoto>(it) }

    private companion object {
        const val MAX_ROOMS = 500
    }
}

@Serializable
private data class CacheEntry(
    val roomId: String,
    val stored: StoredChatBackground,
)
