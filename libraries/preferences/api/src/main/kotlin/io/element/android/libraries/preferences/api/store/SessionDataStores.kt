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
 * DataStore allows only one active instance per file, and accessing a second instance fails.
 * The stores must outlive the session graph, which is recreated with the activity.
 */
interface SessionDataStores {
    fun get(file: File, sessionCoroutineScope: CoroutineScope): DataStore<Preferences>
}
