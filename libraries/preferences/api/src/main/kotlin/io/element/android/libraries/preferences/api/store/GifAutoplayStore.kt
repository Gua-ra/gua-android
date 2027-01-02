/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.preferences.api.store

import kotlinx.coroutines.flow.StateFlow

interface GifAutoplayStore {
    /** Defaults to true. Loaded synchronously to make the stored value available for the first frame. */
    val playGifsAutomatically: StateFlow<Boolean>

    fun setPlayGifsAutomatically(enabled: Boolean)
}
