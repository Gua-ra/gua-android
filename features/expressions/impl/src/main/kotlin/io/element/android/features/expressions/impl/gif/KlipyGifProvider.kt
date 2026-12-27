/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import io.element.android.features.expressions.api.gif.GifHostRule
import io.element.android.features.expressions.api.gif.GifItem
import io.element.android.features.expressions.api.gif.GifPage
import io.element.android.features.expressions.api.gif.GifProvider
import io.element.android.features.expressions.api.gif.GifProviderDescription
import io.element.android.features.expressions.api.gif.GifSearchPlaceholder
import io.element.android.features.expressions.api.parseJsonObject
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.core.locale.UiLanguage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import timber.log.Timber
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale

/** KLIPY's native API. Requests carry no customer id and nothing about the user. */
class KlipyGifProvider(
    private val apiKey: String,
    private val httpClient: GifHttpClient,
    private val ioDispatcher: CoroutineDispatcher,
    private val locale: () -> String = { klipyLocale() },
    private val baseUrl: HttpUrl = BASE_URL.toHttpUrl(),
) : GifProvider {
    override val description: GifProviderDescription = DESCRIPTION

    override suspend fun search(query: String, page: Int): Result<GifPage> = fetchPage(page) {
        addPathSegment("search").addQueryParameter("q", query)
    }

    override suspend fun trending(page: Int): Result<GifPage> = fetchPage(page) {
        addPathSegment("trending")
    }

    override suspend fun items(ids: List<String>): Result<List<GifItem>> {
        if (ids.isEmpty()) return Result.success(emptyList())
        val url = endpoint()
            .addPathSegment("items")
            .addEncodedQueryParameter("slugs", ids.joinToString(",") { URLEncoder.encode(it, Charsets.UTF_8.name()) })
            .build()
        return fetch(url, requestedPage = 1).map { page ->
            val byId = page.items.associateBy { it.id }
            ids.mapNotNull { byId[it] }
        }
    }

    private suspend fun fetchPage(page: Int, path: HttpUrl.Builder.() -> HttpUrl.Builder): Result<GifPage> {
        val url = endpoint()
            .path()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("per_page", PAGE_SIZE.toString())
            .addQueryParameter("locale", locale())
            .addQueryParameter("content_filter", "medium")
            .addEncodedQueryParameter("format_filter", "webp,jpg")
            .build()
        return fetch(url, requestedPage = page)
    }

    private suspend fun fetch(url: HttpUrl, requestedPage: Int): Result<GifPage> = withContext(ioDispatcher) {
        runCatchingExceptions {
            httpClient.okHttpClient.newCall(Request.Builder().url(url).build()).await().use { response ->
                if (!response.isSuccessful) {
                    // Without the address, which holds the key.
                    Timber.w("KLIPY answered ${response.code}")
                    throw IOException("KLIPY answered ${response.code}")
                }
                val root = parseJsonObject(response.body.string())
                if (root.primitive("result")?.booleanOrNull == false || root["data"] !is JsonObject) throw IOException("KLIPY answered without a result")
                GifJson.page(root, requestedPage, description)
            }
        }
    }

    private fun endpoint(): HttpUrl.Builder = baseUrl.newBuilder()
        .addPathSegment(apiKey)
        .addPathSegment("gifs")

    companion object {
        const val BASE_URL = "https://api.klipy.com/api/v1/"
        const val PAGE_SIZE = 30

        val DESCRIPTION = GifProviderDescription(
            id = "klipy",
            name = "KLIPY",
            // KLIPY's terms ask for this wording, so it is the same in every language.
            searchPlaceholder = GifSearchPlaceholder(inEveryLanguage = "Search KLIPY"),
            attribution = null,
            hosts = KlipyHosts,
        )
    }
}

private object KlipyHosts : GifHostRule {
    private val staticHost = Regex("^static[a-z0-9-]*\\.klipy\\.com$")

    override fun allows(scheme: String, host: String, port: Int): Boolean = scheme == "https" &&
        port == 443 &&
        (host == "api.klipy.com" || staticHost.matches(host))
}

/**
 * KLIPY asks for the language with a country, as in pt_BR. The app's language decides, so that Portuguese on a phone in
 * Canada does not ask for Canadian GIFs.
 */
internal fun klipyLocale(locale: Locale = Locale.getDefault()): String {
    val shown = Locale.forLanguageTag(UiLanguage.tag(locale))
    val country = listOf(shown.country, locale.country).firstOrNull { it.length == 2 } ?: return shown.language
    return "${shown.language}_$country"
}
