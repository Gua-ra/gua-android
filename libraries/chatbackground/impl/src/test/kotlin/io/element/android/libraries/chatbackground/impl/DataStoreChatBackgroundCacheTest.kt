/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.paths.SessionPaths
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_ROOM_ID_2
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.preferences.api.store.SessionDataStores
import io.element.android.libraries.preferences.impl.store.DefaultSessionDataStores
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStoreChatBackgroundCacheTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val mint = StoredChatBackground(contentJson = "mint", eventId = "\$mint", timestamp = 1)
    private val sky = StoredChatBackground(contentJson = "sky", eventId = "\$sky", timestamp = 2)

    @Test
    fun `session graphs of the same client share room themes, the default theme and the default photo`() = runTest {
        val stores = DefaultSessionDataStores(testCoroutineDispatchers())
        val client = aClient()
        val first = aCache(client, stores)
        first.save(A_ROOM_ID, mint)
        first.saveDefaultTheme("ocean")
        first.saveDefaultPhoto(aPhoto("first.jpg"))

        val second = aCache(client, stores)

        assertThat(second.load()).containsExactly(A_ROOM_ID, mint)
        assertThat(second.loadDefaultTheme()).isEqualTo("ocean")
        assertThat(second.loadDefaultPhoto().getOrThrow()).isEqualTo(aPhoto("first.jpg"))

        second.save(A_ROOM_ID_2, sky)
        second.saveDefaultTheme("dawn")
        assertThat(second.saveDefaultPhoto(aPhoto("second.jpg")).isSuccess).isTrue()

        assertThat(first.load()).containsExactly(A_ROOM_ID, mint, A_ROOM_ID_2, sky)
        assertThat(first.loadDefaultTheme()).isEqualTo("dawn")
        assertThat(first.loadDefaultPhoto().getOrThrow()).isEqualTo(aPhoto("second.jpg"))
    }

    @Test
    fun `removes the default photo record only when the file name matches`() = runTest {
        val cache = aCache(aClient(), DefaultSessionDataStores(testCoroutineDispatchers()))
        cache.saveDefaultPhoto(aPhoto("kept.jpg"))

        cache.forgetDefaultPhoto("earlier.jpg")
        assertThat(cache.loadDefaultPhoto().getOrThrow()).isEqualTo(aPhoto("kept.jpg"))

        cache.forgetDefaultPhoto("kept.jpg")
        assertThat(cache.loadDefaultPhoto().getOrThrow()).isNull()
    }

    @Test
    fun `a new session scope of the same client reads the data stored by the previous one`() = runTest {
        val stores = DefaultSessionDataStores(testCoroutineDispatchers())
        val client = aClient()
        val endedSession = CoroutineScope(backgroundScope.coroutineContext + SupervisorJob(backgroundScope.coroutineContext.job))
        aCache(client, stores, endedSession).save(A_ROOM_ID, mint)
        endedSession.cancel()

        val cache = aCache(client, stores)

        assertThat(cache.load()).containsExactly(A_ROOM_ID, mint)
        assertThat(cache.saveDefaultPhoto(aPhoto("new.jpg")).isSuccess).isTrue()
        assertThat(cache.loadDefaultPhoto().getOrThrow()).isEqualTo(aPhoto("new.jpg"))
    }

    private fun aClient(): FakeMatrixClient {
        val directory = temporaryFolder.newFolder()
        return FakeMatrixClient(sessionPaths = SessionPaths(fileDirectory = directory, cacheDirectory = directory))
    }

    private fun TestScope.aCache(
        client: FakeMatrixClient,
        stores: SessionDataStores,
        sessionCoroutineScope: CoroutineScope = backgroundScope,
    ) = DataStoreChatBackgroundCache(client, stores, sessionCoroutineScope)

    private fun aPhoto(fileName: String) = LocalDefaultPhoto(
        fileName = fileName,
        width = 800,
        height = 600,
        size = 100,
        blurhash = null,
        dim = 35,
        alignX = 500,
        alignY = 500,
        basis = "ocean",
    )
}
