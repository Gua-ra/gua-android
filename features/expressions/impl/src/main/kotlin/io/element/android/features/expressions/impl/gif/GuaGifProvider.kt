/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import io.element.android.features.expressions.api.gif.GifCategory
import io.element.android.features.expressions.api.gif.GifItem
import io.element.android.features.expressions.api.gif.GifPage
import io.element.android.features.expressions.api.gif.GifProvider
import io.element.android.features.expressions.api.gif.GifProviderDescription
import io.element.android.features.expressions.api.parseJsonObject
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.core.locale.UiLanguage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** The GIF service of the user's homeserver. Every call is a POST, so nothing the user typed or picked is part of a URL. */
class GuaGifProvider(
    private val service: GifService,
    private val httpClient: GifHttpClient,
    private val ioDispatcher: CoroutineDispatcher,
    private val languageTag: () -> String = { UiLanguage.tag() },
) : GifProvider {
    override val description: GifProviderDescription = service.description

    override suspend fun search(query: String, page: Int): Result<GifPage> = fetchPage("search", page) {
        // The cut can leave the first half of an emoji at the end.
        put("q", query.take(MAX_QUERY_LENGTH).dropLastWhile { it.isHighSurrogate() })
    }

    override suspend fun trending(page: Int): Result<GifPage> = fetchPage("trending", page)

    override suspend fun categories(): Result<List<GifCategory>> = post("categories").map { GifJson.categories(it, description) }

    override suspend fun category(id: String, page: Int): Result<GifPage> = fetchPage("category", page) {
        put("id", id)
    }

    override suspend fun items(ids: List<String>): Result<List<GifItem>> {
        if (ids.isEmpty()) return Result.success(emptyList())
        return post("items") { putJsonArray("slugs") { ids.take(MAX_IDS).forEach { add(it) } } }
            .map { GifJson.page(it, requestedPage = 1, description).items }
    }

    private suspend fun fetchPage(path: String, page: Int, body: JsonObjectBuilder.() -> Unit = {}): Result<GifPage> =
        post(path) {
            body()
            put("page", page)
            put("per_page", PAGE_SIZE)
        }.map { GifJson.page(it, requestedPage = page, description) }

    private suspend fun post(path: String, body: JsonObjectBuilder.() -> Unit = {}): Result<JsonObject> = withContext(ioDispatcher) {
        runCatchingExceptions {
            val json = buildJsonObject {
                body()
                put("locale", languageTag())
            }
            val request = Request.Builder()
                .url(service.baseUrl.newBuilder().addPathSegments("gifs/$path").build())
                .post(json.toString().toRequestBody(JSON))
                .build()
            httpClient.okHttpClient.newCall(request).await().use { response ->
                if (!response.isSuccessful) throw IOException("The GIF service answered ${response.code}")
                parseJsonObject(response.body.string())
                    .also { if (it.primitive("result")?.booleanOrNull != true) throw IOException("The GIF service answered without a result") }
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 30
        const val MAX_QUERY_LENGTH = 200
        const val MAX_IDS = 100
        val JSON = "application/json".toMediaType()
    }
}
