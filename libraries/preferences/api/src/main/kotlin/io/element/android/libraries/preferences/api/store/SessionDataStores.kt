/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.preferences.api.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import java.io.File

/**
 * The preferences kept in files of a session's directory.
 *
 * A second store on a file fails every read and write while the first one is active. A class of the session graph must not create its own:
 * a recreated activity gets a new graph, while the client and its coroutine scope stay.
 */
interface SessionDataStores {
    /**
     * Returns the one store of [file], which stops working when [sessionCoroutineScope] ends. A later scope gets a new store on the same file.
     */
    fun get(file: File, sessionCoroutineScope: CoroutineScope): DataStore<Preferences>
}
