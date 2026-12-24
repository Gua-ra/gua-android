/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.api.gif

import kotlinx.coroutines.flow.StateFlow

interface GifProviders {
    /** The providers GIFs can come from, the one to offer first at the front. Empty while GIF search is off. */
    val providers: StateFlow<List<GifProvider>>
}
