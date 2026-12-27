/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.store

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.features.servicecards.api.card.ServiceOrigin
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.data.tryOrNull
import io.element.android.libraries.cryptography.api.EncryptionDecryptionService
import io.element.android.libraries.cryptography.api.EncryptionResult
import io.element.android.libraries.cryptography.api.SecretKeyRepository
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.preferences.api.store.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.IOException
import java.security.MessageDigest
import kotlin.io.encoding.Base64

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class DefaultServiceConnectionStore(
    private val secretKeyRepository: SecretKeyRepository,
    private val encryptionDecryptionService: EncryptionDecryptionService,
    private val dispatchers: CoroutineDispatchers,
    preferenceDataStoreFactory: PreferenceDataStoreFactory,
) : ServiceConnectionStore {
    private val dataStore = preferenceDataStoreFactory.create(STORE_NAME)
    private val json = Json { ignoreUnknownKeys = true }

    override fun connections(sessionId: SessionId): Flow<List<StoredConnection>> {
        val key = sessionId.preferencesKey()
        return dataStore.data
            .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
            .map { preferences -> preferences[key] }
            .distinctUntilChanged()
            .map { sealed -> open(sealed) }
            .flowOn(dispatchers.io)
    }

    override suspend fun connection(sessionId: SessionId, service: ServiceOrigin): StoredConnection? {
        return connections(sessionId).first().find { it.service == service.value }
    }

    override suspend fun save(sessionId: SessionId, connection: StoredConnection): StoredConnection? {
        var replaced: StoredConnection? = null
        val isSaved = edit(sessionId) { connections ->
            replaced = connections.find { it.service == connection.service }
            connections.filter { it.service != connection.service } + connection
        }
        // A replaced connection that is still saved must keep its token.
        return replaced.takeIf { isSaved }
    }

    override suspend fun update(
        sessionId: SessionId,
        service: ServiceOrigin,
        token: String,
        change: (StoredConnection) -> StoredConnection,
    ) {
        edit(sessionId) { connections ->
            connections.map { if (it.service == service.value && it.token == token) change(it) else it }
        }
    }

    override suspend fun remove(sessionId: SessionId, service: ServiceOrigin, token: String): Boolean {
        var isRemoved = false
        val isSaved = edit(sessionId) { connections ->
            val kept = connections.filterNot { it.service == service.value && it.token == token }
            isRemoved = kept.size < connections.size
            kept
        }
        return isRemoved && isSaved
    }

    override suspend fun retainAccounts(sessionIds: Set<SessionId>): List<StoredConnection> {
        val kept = sessionIds.map { it.preferencesKey().name }.toSet()
        val removed = mutableListOf<StoredConnection>()
        editAll { preferences ->
            preferences.asMap().keys.filter { it.name.startsWith(KEY_PREFIX) && it.name !in kept }.forEach { key ->
                (preferences[key] as? String)?.let { sealed -> removed += open(sealed) }
                preferences.remove(key)
            }
        }
        return removed
    }

    /** [change] runs inside one edit of the data store, which runs its edits one after the other. False when it was not saved. */
    private suspend fun edit(sessionId: SessionId, change: (List<StoredConnection>) -> List<StoredConnection>): Boolean {
        val key = sessionId.preferencesKey()
        var isSaved = true
        val isWritten = editAll { preferences ->
            val current = open(preferences[key])
            val changed = change(current)
            if (changed != current) isSaved = preferences.write(key, changed)
        }
        return isWritten && isSaved
    }

    private suspend fun editAll(change: suspend (MutablePreferences) -> Unit): Boolean {
        return try {
            dataStore.edit(change)
            true
        } catch (error: IOException) {
            Timber.w(error, "Unable to write the service connections")
            false
        }
    }

    /** False when nothing was written. A key store that fails once must not cost the connections, so they stay as they were. */
    private suspend fun MutablePreferences.write(key: Preferences.Key<String>, connections: List<StoredConnection>): Boolean {
        if (connections.isEmpty()) {
            remove(key)
            return true
        }
        val sealed = seal(connections)
        if (sealed == null) {
            Timber.w("Unable to seal the service connections, keeping the saved ones")
            return false
        }
        this[key] = sealed
        return true
    }

    private suspend fun seal(connections: List<StoredConnection>): String? = tryOrNull {
        val secretKey = secretKeyRepository.getOrCreateKey(SECRET_KEY_ALIAS, false)
        encryptionDecryptionService.encrypt(secretKey, json.encodeToString(connections).toByteArray()).toBase64()
    }

    /** Reads as empty when the key that sealed the value is gone, as after a restore: the person then connects again. */
    private suspend fun open(sealed: String?): List<StoredConnection> {
        if (sealed == null) return emptyList()
        return tryOrNull {
            val secretKey = secretKeyRepository.getOrCreateKey(SECRET_KEY_ALIAS, false)
            val bytes = encryptionDecryptionService.decrypt(secretKey, EncryptionResult.fromBase64(sealed))
            json.decodeFromString<List<StoredConnection>>(bytes.decodeToString())
        }.orEmpty()
    }

    // Hashed, so that the names of the entries do not say which accounts are connected.
    private fun SessionId.preferencesKey(): Preferences.Key<String> {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return stringPreferencesKey(KEY_PREFIX + Base64.UrlSafe.encode(digest))
    }

    private companion object {
        const val STORE_NAME = "gua_service_cards"
        const val KEY_PREFIX = "connections_"
        const val SECRET_KEY_ALIAS = "gua.SECRET_KEY_ALIAS_SERVICE_CARDS"
    }
}
