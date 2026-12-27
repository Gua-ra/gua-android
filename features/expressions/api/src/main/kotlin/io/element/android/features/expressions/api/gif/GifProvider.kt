/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.api.gif

/** Results keep the provider's order. */
interface GifProvider {
    val description: GifProviderDescription

    suspend fun search(query: String, page: Int): Result<GifPage>

    suspend fun trending(page: Int): Result<GifPage>

    /** Empty for a provider that has none. */
    suspend fun categories(): Result<List<GifCategory>> = Result.success(emptyList())

    /** Only for the id of one of the [categories]. */
    suspend fun category(id: String, page: Int): Result<GifPage> = Result.failure(UnsupportedOperationException())

    /** Leaves out the ids the provider no longer has. */
    suspend fun items(ids: List<String>): Result<List<GifItem>>
}
