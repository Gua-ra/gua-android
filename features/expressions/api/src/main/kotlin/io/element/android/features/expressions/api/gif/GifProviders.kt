/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.api.gif

import kotlinx.coroutines.flow.StateFlow

interface GifProviders {
    /** The providers GIFs can come from, the one to offer first at the front. Empty while GIF search is off, and until [preload] is done. */
    val providers: StateFlow<List<GifProvider>>

    /** Asks the user's homeserver which GIF service it offers, as soon as GIF search is on. After a failure, another call asks again. */
    fun preload()
}
