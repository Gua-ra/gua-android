/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.gif.RecentGifsStore
import io.element.android.features.expressions.api.sticker.RecentStickersStore
import io.element.android.features.expressions.api.sticker.StickerImage
import io.element.android.features.expressions.impl.gif.DataStoreRecentGifsStore
import io.element.android.features.expressions.impl.panel.DataStoreExpressionPanelStore
import io.element.android.features.expressions.impl.panel.ExpressionTab
import io.element.android.features.expressions.impl.sticker.DataStoreRecentStickersStore
import io.element.android.libraries.matrix.api.paths.SessionPaths
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.preferences.api.store.SessionDataStores
import io.element.android.libraries.preferences.impl.store.DefaultSessionDataStores
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecentsStoresTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `recent stickers are ordered by last use and preserve their info`() = runTest {
        val store = DataStoreRecentStickersStore(aPreferences())
        val info = buildJsonObject { put("w", JsonPrimitive(128)) }

        store.add(aSticker("a"))
        store.add(aSticker("b").copy(info = info))
        store.add(aSticker("a"))

        assertThat(store.recents.first()).containsExactly(aSticker("a"), aSticker("b").copy(info = info)).inOrder()
    }

    @Test
    fun `recent stickers are capped at MAX_RECENTS entries and can be removed`() = runTest {
        val store = DataStoreRecentStickersStore(aPreferences())

        repeat(RecentStickersStore.MAX_RECENTS + 2) { store.add(aSticker("s$it")) }
        store.remove("mxc://gua.global/s31")

        val recents = store.recents.first()
        assertThat(recents).hasSize(RecentStickersStore.MAX_RECENTS - 1)
        assertThat(recents.first().url).isEqualTo("mxc://gua.global/s30")
        assertThat(recents.last().url).isEqualTo("mxc://gua.global/s2")
    }

    @Test
    fun `recent GIFs are capped at MAX_RECENTS entries and ordered by last use`() = runTest {
        val store = DataStoreRecentGifsStore(aPreferences())

        repeat(RecentGifsStore.MAX_RECENTS + 1) { store.add("g$it") }
        store.add("g5")
        store.remove("g30")

        val recents = store.recents.first()
        assertThat(recents).hasSize(RecentGifsStore.MAX_RECENTS - 1)
        assertThat(recents.take(2)).containsExactly("g5", "g29").inOrder()
    }

    @Test
    fun `recent stickers and GIFs share a data store without overwriting each other`() = runTest {
        val preferences = aPreferences()
        val stickers = DataStoreRecentStickersStore(preferences)
        val gifs = DataStoreRecentGifsStore(preferences)

        stickers.add(aSticker("a"))
        gifs.add("g")

        assertThat(stickers.recents.first()).containsExactly(aSticker("a"))
        assertThat(gifs.recents.first()).containsExactly("g")
    }

    @Test
    fun `session graphs of the same client share the recents, the last tab and the cached library`() = runTest {
        val stores = DefaultSessionDataStores(testCoroutineDispatchers())
        val directory = temporaryFolder.newFolder()
        val first = aPreferences(directory, stores)
        DataStoreRecentStickersStore(first).add(aSticker("a"))
        DataStoreExpressionPanelStore(first).setLastTab(ExpressionTab.Stickers)
        DataStoreAccountDataCache(first).save("type", "library")

        val second = aPreferences(directory, stores)

        assertThat(DataStoreRecentStickersStore(second).recents.first()).containsExactly(aSticker("a"))
        assertThat(DataStoreExpressionPanelStore(second).lastTab()).isEqualTo(ExpressionTab.Stickers)
        assertThat(DataStoreAccountDataCache(second).load("type")).isEqualTo("library")

        DataStoreRecentStickersStore(second).add(aSticker("b"))
        assertThat(DataStoreRecentStickersStore(first).recents.first()).containsExactly(aSticker("b"), aSticker("a")).inOrder()
    }

    @Test
    fun `a new client for the same session restores the recents of the previous client`() = runTest {
        val stores = DefaultSessionDataStores(testCoroutineDispatchers())
        val directory = temporaryFolder.newFolder()
        val endedSession = CoroutineScope(backgroundScope.coroutineContext + SupervisorJob(backgroundScope.coroutineContext.job))
        DataStoreRecentStickersStore(aPreferences(directory, stores, endedSession)).add(aSticker("a"))
        endedSession.cancel()

        val store = DataStoreRecentStickersStore(aPreferences(directory, stores))
        store.add(aSticker("b"))

        assertThat(store.recents.first()).containsExactly(aSticker("b"), aSticker("a")).inOrder()
    }

    private fun TestScope.aPreferences(
        directory: File = temporaryFolder.newFolder(),
        stores: SessionDataStores = DefaultSessionDataStores(testCoroutineDispatchers()),
        sessionCoroutineScope: CoroutineScope = backgroundScope,
    ) = ExpressionsPreferences(
        matrixClient = FakeMatrixClient(sessionPaths = SessionPaths(fileDirectory = directory, cacheDirectory = directory)),
        sessionDataStores = stores,
        sessionCoroutineScope = sessionCoroutineScope,
    )

    private fun aSticker(name: String) = StickerImage(url = "mxc://gua.global/$name", body = name, info = null)
}
