/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.google.common.truth.Truth.assertThat
import io.element.android.features.servicecards.impl.ANOTHER_TOKEN
import io.element.android.features.servicecards.impl.A_TOKEN
import io.element.android.features.servicecards.impl.aCardJson
import io.element.android.features.servicecards.impl.aStoredConnection
import io.element.android.features.servicecards.test.aServiceOrigin
import io.element.android.libraries.cryptography.api.EncryptionDecryptionService
import io.element.android.libraries.cryptography.api.EncryptionResult
import io.element.android.libraries.cryptography.impl.AESEncryptionDecryptionService
import io.element.android.libraries.cryptography.test.SimpleSecretKeyRepository
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.preferences.api.store.PreferenceDataStoreFactory
import io.element.android.libraries.preferences.test.FakePreferenceDataStoreFactory
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Test
import java.security.ProviderException
import javax.crypto.SecretKey

class DefaultServiceConnectionStoreTest {
    private val sam = SessionId("@sam:example.org")
    private val robin = SessionId("@robin:example.org")
    private val service = aServiceOrigin()
    private val keys = SimpleSecretKeyRepository()

    /** One file for every store of a test, as after a restart. */
    private val dataStore: DataStore<Preferences> = FakePreferenceDataStoreFactory().create("test")

    @Test
    fun `a connection is read back after a restart`() = runTest {
        val connection = aStoredConnection(answers = mapOf("pottery" to StoredAnswer(receivedAt = 5, json = aCardJson())))
            .copy(lastAppId = "app1", chosenTargetIds = mapOf("app1" to "app1a"))
        createStore().save(sam, connection)

        val restarted = createStore()
        assertThat(restarted.connection(sam, service)).isEqualTo(connection)
        assertThat(restarted.connections(sam).first()).containsExactly(connection)
        assertThat(restarted.connection(sam, aServiceOrigin("https://other.example.org"))).isNull()
    }

    @Test
    fun `what is written does not show the account, the service, the token or the values`() = runTest {
        createStore().save(sam, aStoredConnection(answers = mapOf("pottery" to StoredAnswer(receivedAt = 5, json = aCardJson()))))

        val written = dataStore.data.first().asMap().entries.joinToString { "${it.key.name}=${it.value}" }
        assertThat(written).isNotEmpty()
        listOf("craft", "example.org", A_TOKEN, "pottery", "Pottery").forEach { assertThat(written).doesNotContain(it) }
    }

    @Test
    fun `nothing about a connection is printed`() {
        assertThat(aStoredConnection().toString()).isEqualTo("StoredConnection(redacted)")
        assertThat(StoredAnswer(receivedAt = 5, json = aCardJson()).toString()).isEqualTo("StoredAnswer(redacted)")
    }

    @Test
    fun `each account has its own connection to a service`() = runTest {
        val store = createStore()
        store.save(sam, aStoredConnection(token = A_TOKEN))
        store.save(robin, aStoredConnection(token = ANOTHER_TOKEN))

        assertThat(store.connection(sam, service)?.token).isEqualTo(A_TOKEN)
        assertThat(store.remove(robin, service, ANOTHER_TOKEN)).isTrue()
        assertThat(store.connection(robin, service)).isNull()
        assertThat(store.connection(sam, service)?.token).isEqualTo(A_TOKEN)
    }

    @Test
    fun `a new connection replaces the one of the same service with its answers`() = runTest {
        val store = createStore()
        val old = aStoredConnection(answers = mapOf("pottery" to StoredAnswer(receivedAt = 5, json = aCardJson())))
        val other = aStoredConnection(service = "https://other.example.org", token = "other-0123456789")
        assertThat(store.save(sam, old)).isNull()
        store.save(sam, other)

        assertThat(store.save(sam, aStoredConnection(token = ANOTHER_TOKEN))).isEqualTo(old)

        assertThat(store.connections(sam).first()).containsExactly(other, aStoredConnection(token = ANOTHER_TOKEN))
    }

    @Test
    fun `a late change cannot bring a removed or replaced connection back`() = runTest {
        val store = createStore()
        val late = { connection: StoredConnection -> connection.withAnswer("pottery", StoredAnswer(receivedAt = 5, json = aCardJson())) }
        store.save(sam, aStoredConnection(token = A_TOKEN))
        store.save(sam, aStoredConnection(token = ANOTHER_TOKEN))
        store.update(sam, service, A_TOKEN, late)
        assertThat(store.connection(sam, service)?.answers).isEmpty()
        assertThat(store.remove(sam, service, A_TOKEN)).isFalse()

        store.remove(sam, service, ANOTHER_TOKEN)
        store.update(sam, service, ANOTHER_TOKEN, late)
        assertThat(store.connection(sam, service)).isNull()
        assertThat(dataStore.data.first().asMap()).isEmpty()
    }

    @Test
    fun `only the accounts that are signed in are kept`() = runTest {
        val store = createStore()
        store.save(sam, aStoredConnection(token = A_TOKEN))
        store.save(robin, aStoredConnection(token = ANOTHER_TOKEN))

        assertThat(store.retainAccounts(setOf(sam)).map { it.token }).containsExactly(ANOTHER_TOKEN)
        assertThat(store.connection(robin, service)).isNull()
        assertThat(store.connection(sam, service)).isNotNull()

        assertThat(store.retainAccounts(emptySet()).map { it.token }).containsExactly(A_TOKEN)
        assertThat(dataStore.data.first().asMap()).isEmpty()
    }

    @Test
    fun `data sealed with a lost key reads as not connected and can be replaced`() = runTest {
        createStore().save(sam, aStoredConnection())
        val restored = createStore(keys = SimpleSecretKeyRepository())

        assertThat(restored.connection(sam, service)).isNull()
        restored.save(sam, aStoredConnection(token = ANOTHER_TOKEN))
        assertThat(restored.connection(sam, service)?.token).isEqualTo(ANOTHER_TOKEN)
    }

    @Test
    fun `a key store that cannot seal keeps the saved connections`() = runTest {
        val connection = aStoredConnection()
        createStore().save(sam, connection)

        createStore(encryption = SealingFails()).update(sam, service, connection.token) { it.copy(lastAppId = "app2") }

        assertThat(createStore().connection(sam, service)).isEqualTo(connection)
    }

    /** Otherwise a caller would end on the service a connection that is still saved. */
    @Test
    fun `a change that cannot be sealed is not reported as done`() = runTest {
        val other = aStoredConnection(service = "https://other.example.org")
        createStore().save(sam, aStoredConnection())
        createStore().save(sam, other)
        val failing = createStore(encryption = SealingFails())

        assertThat(failing.save(sam, aStoredConnection(token = ANOTHER_TOKEN))).isNull()
        assertThat(failing.remove(sam, service, A_TOKEN)).isFalse()
        assertThat(createStore().connections(sam).first()).containsExactly(aStoredConnection(), other)
    }

    /** Connections in the format of earlier builds, which an update must keep reading. */
    @Test
    fun `a connection saved by earlier builds is read`() {
        val saved = """[{"service":"https://craft.example.org","token":"$A_TOKEN","expiresAt":1797000000000,""" +
            """"sources":[{"sender":"@craft:example.org","roomId":"!craft:example.org"}],"lastAppId":"app1"}]"""

        val connection = Json { ignoreUnknownKeys = true }.decodeFromString<List<StoredConnection>>(saved).single()
        assertThat(connection.token).isEqualTo(A_TOKEN)
        assertThat(connection.expiresAt).isEqualTo(1_797_000_000_000)
        assertThat(connection.sources).containsExactly(StoredSource(sender = "@craft:example.org", roomId = "!craft:example.org"))
        assertThat(connection.lastAppId).isEqualTo("app1")
    }

    @Test
    fun `only the newest answers are kept`() {
        val connection = (1..30L).fold(aStoredConnection()) { current, index ->
            current.withAnswer("ref-$index", StoredAnswer(receivedAt = index, json = aCardJson()))
        }
        assertThat(connection.answers.keys).containsExactlyElementsIn((7..30).map { "ref-$it" })
    }

    @Test
    fun `a saved answer is checked again`() {
        assertThat(StoredAnswer(receivedAt = 5, json = aCardJson()).card()?.content?.title).isEqualTo("Pottery")
        assertThat(StoredAnswer(receivedAt = 5, json = aCardJson(title = "pay@craft.example")).card()).isNull()
        assertThat(StoredAnswer(receivedAt = 5, json = "{").card()).isNull()
    }

    private fun TestScope.createStore(
        keys: SimpleSecretKeyRepository = this@DefaultServiceConnectionStoreTest.keys,
        encryption: EncryptionDecryptionService = AESEncryptionDecryptionService(),
    ) = DefaultServiceConnectionStore(
        secretKeyRepository = keys,
        encryptionDecryptionService = encryption,
        dispatchers = testCoroutineDispatchers(),
        preferenceDataStoreFactory = object : PreferenceDataStoreFactory {
            override fun create(name: String): DataStore<Preferences> = dataStore
        },
    )
}

/** A key store that opens what it sealed before, but cannot seal anything now. */
private class SealingFails(private val aes: EncryptionDecryptionService = AESEncryptionDecryptionService()) : EncryptionDecryptionService by aes {
    override fun encrypt(key: SecretKey, input: ByteArray): EncryptionResult = throw ProviderException("Keystore operation failed")
}
