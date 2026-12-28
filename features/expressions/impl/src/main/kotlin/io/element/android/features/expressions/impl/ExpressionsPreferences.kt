/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.preferences.api.store.SessionDataStores
import kotlinx.coroutines.CoroutineScope
import java.io.File

/** This device's sticker and GIF data, in the session's directory, which signing out deletes. */
@SingleIn(SessionScope::class)
@Inject
class ExpressionsPreferences(
    matrixClient: MatrixClient,
    sessionDataStores: SessionDataStores,
    @SessionCoroutineScope sessionCoroutineScope: CoroutineScope,
) {
    val store: DataStore<Preferences> = sessionDataStores.get(File(matrixClient.sessionPaths.fileDirectory, FILE_NAME), sessionCoroutineScope)

    private companion object {
        const val FILE_NAME = "expressions.preferences_pb"
    }
}
