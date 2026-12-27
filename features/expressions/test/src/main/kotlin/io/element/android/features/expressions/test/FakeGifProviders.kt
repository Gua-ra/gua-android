/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.test

import io.element.android.features.expressions.api.gif.GifProvider
import io.element.android.features.expressions.api.gif.GifProviders
import kotlinx.coroutines.flow.MutableStateFlow

class FakeGifProviders(
    override val providers: MutableStateFlow<List<GifProvider>> = MutableStateFlow(emptyList()),
    private val preloadResult: () -> Unit = {},
) : GifProviders {
    override fun preload() = preloadResult()
}
