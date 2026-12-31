/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.preferences.impl.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.coroutine.childScope
import io.element.android.libraries.preferences.api.store.SessionDataStores
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import java.io.File

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class DefaultSessionDataStores(
    private val dispatchers: CoroutineDispatchers,
) : SessionDataStores {
    private data class Entry(val scope: CoroutineScope, val store: DataStore<Preferences>)

    private val entries = mutableMapOf<File, Entry>()

    @Synchronized
    override fun get(file: File, sessionCoroutineScope: CoroutineScope): DataStore<Preferences> {
        entries.values.removeAll { !it.scope.isActive }
        return entries.getOrPut(file) {
            // DataStore releases the file when its scope completes. The child scope prevents other session jobs from delaying the release.
            val scope = sessionCoroutineScope.childScope(dispatchers.io, "DataStore-${file.name}")
            Entry(scope, PreferenceDataStoreFactory.create(scope = scope) { file })
        }.store
    }
}
