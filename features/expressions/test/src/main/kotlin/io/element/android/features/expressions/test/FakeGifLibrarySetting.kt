/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.test

import io.element.android.features.expressions.api.gif.GifLibrary
import io.element.android.features.expressions.api.gif.GifLibrarySetting
import io.element.android.tests.testutils.lambda.lambdaError
import kotlinx.coroutines.flow.MutableStateFlow

class FakeGifLibrarySetting(
    override val library: MutableStateFlow<GifLibrary> = MutableStateFlow(GifLibrary.EMPTY),
    private val favouriteResult: (String, String) -> Result<Unit> = { _, _ -> lambdaError() },
    private val unfavouriteResult: (String, String) -> Result<Unit> = { _, _ -> lambdaError() },
) : GifLibrarySetting {
    override fun preload() = Unit

    override suspend fun favourite(id: String, provider: String): Result<Unit> = favouriteResult(id, provider)

    override suspend fun unfavourite(id: String, provider: String): Result<Unit> = unfavouriteResult(id, provider)
}
