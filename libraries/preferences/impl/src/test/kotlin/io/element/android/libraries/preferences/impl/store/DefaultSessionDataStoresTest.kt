/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.preferences.impl.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultSessionDataStoresTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val key = stringPreferencesKey("key")

    @Test
    fun `a file has a single store during its session`() = runTest {
        val stores = DefaultSessionDataStores(testCoroutineDispatchers())
        val file = aFile()

        val first = stores.get(file, backgroundScope)
        first.write("a")
        val second = stores.get(file, backgroundScope)

        assertThat(second.read()).isEqualTo("a")
        second.write("b")
        assertThat(first.read()).isEqualTo("b")
    }

    @Test
    fun `a new session can read and write the file after the previous session has ended`() = runTest {
        val stores = DefaultSessionDataStores(testCoroutineDispatchers())
        val file = aFile()
        val endedSession = aSessionScope()
        val ended = stores.get(file, endedSession)
        backgroundScope.launch { ended.data.collect { } }
        ended.write("a")
        endedSession.cancel()
        runCurrent()

        val store = stores.get(file, aSessionScope())

        assertThat(store.read()).isEqualTo("a")
        store.write("b")
        assertThat(store.read()).isEqualTo("b")
    }

    @Test
    fun `a new session does not wait for pending jobs of the previous session`() = runTest {
        val stores = DefaultSessionDataStores(testCoroutineDispatchers())
        val file = aFile()
        val endedSession = aSessionScope()
        stores.get(file, endedSession).write("a")
        endedSession.launch { }
        endedSession.cancel()
        assertThat(endedSession.coroutineContext.job.isCompleted).isFalse()

        assertThat(stores.get(file, aSessionScope()).read()).isEqualTo("a")
    }

    @Test
    fun `writes are cancelled after the session has ended`() = runTest {
        val stores = DefaultSessionDataStores(testCoroutineDispatchers())
        val file = aFile()
        val session = aSessionScope()
        val store = stores.get(file, session)
        store.write("a")

        session.cancel()
        file.parentFile!!.deleteRecursively()

        val write = backgroundScope.launch { store.write("b") }
        runCurrent()

        assertThat(write.isCancelled).isTrue()
        assertThat(file.parentFile!!.exists()).isFalse()
    }

    @Test
    fun `accounts have separate stores, and signing out of one does not affect the other`() = runTest {
        val stores = DefaultSessionDataStores(testCoroutineDispatchers())
        val otherSession = aSessionScope()
        val store = stores.get(aFile(), backgroundScope)
        val otherStore = stores.get(aFile(), otherSession)
        store.write("a")
        otherStore.write("b")

        assertThat(store.read()).isEqualTo("a")
        assertThat(otherStore.read()).isEqualTo("b")

        otherSession.cancel()
        assertThat(store.read()).isEqualTo("a")
    }

    private fun aFile() = File(temporaryFolder.newFolder(), "test.preferences_pb")

    private fun TestScope.aSessionScope() = CoroutineScope(backgroundScope.coroutineContext + SupervisorJob(backgroundScope.coroutineContext.job))

    private suspend fun DataStore<Preferences>.write(value: String) {
        edit { it[key] = value }
    }

    private suspend fun DataStore<Preferences>.read(): String? = data.first()[key]
}
