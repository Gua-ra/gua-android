/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.features.servicecards.impl.net.FakeServiceCardApi
import io.element.android.features.servicecards.impl.store.InMemoryServiceConnectionStore
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.sessionstorage.test.InMemorySessionStore
import io.element.android.libraries.sessionstorage.test.aSessionData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SignedOutAccountsCleanerTest {
    private val sam = SessionId("@sam:example.org")
    private val robin = SessionId("@robin:example.org")
    private val sessions = InMemorySessionStore(listOf(sam, robin).map { aSessionData(it.value, isTokenValid = true) })
    private val store = InMemoryServiceConnectionStore()
    private val api = FakeServiceCardApi()

    @Test
    fun `signing out removes the account's connection and disconnects from the service`() = runTest {
        connectBoth()
        startCleaner()
        assertThat(store.current(sam)).hasSize(1)
        assertThat(api.disconnected).isEmpty()

        sessions.removeSession(sam.value)
        runCurrent()

        assertThat(store.current(sam)).isEmpty()
        assertThat(store.current(robin)).hasSize(1)
        assertThat(api.disconnected).containsExactly(A_TOKEN)
    }

    @Test
    fun `an account with an invalid token is treated as signed out`() = runTest {
        connectBoth()
        startCleaner()

        sessions.updateData(aSessionData(robin.value, isTokenValid = false))
        runCurrent()

        assertThat(store.current(robin)).isEmpty()
        assertThat(api.disconnected).containsExactly(ANOTHER_TOKEN)
    }

    @Test
    fun `connections of accounts that signed out before the start are removed`() = runTest {
        connectBoth()
        sessions.removeSession(sam.value)

        startCleaner()

        assertThat(store.current(sam)).isEmpty()
        assertThat(api.disconnected).containsExactly(A_TOKEN)
    }

    private suspend fun connectBoth() {
        store.save(sam, aStoredConnection(token = A_TOKEN))
        store.save(robin, aStoredConnection(token = ANOTHER_TOKEN))
    }

    private fun TestScope.startCleaner() {
        val cleaner = SignedOutAccountsCleaner(sessionStore = sessions, store = store, api = api, appCoroutineScope = backgroundScope)
        // The startup hook runs for every created activity.
        repeat(2) { cleaner.start() }
        runCurrent()
    }
}
