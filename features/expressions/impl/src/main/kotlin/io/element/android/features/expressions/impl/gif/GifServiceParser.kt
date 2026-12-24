/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import io.element.android.features.expressions.api.gif.GifAttribution
import io.element.android.features.expressions.api.gif.GifProviderDescription
import io.element.android.features.expressions.api.gif.GifSearchPlaceholder
import io.element.android.libraries.core.extensions.runCatchingExceptions
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import timber.log.Timber

/** Reads the GIF service out of a homeserver's `/.well-known/matrix/client`. */
class GifServiceParser(
    private val allowsLocalHttp: Boolean,
) {
    /** Null without a service, and for one that breaks any rule: a service that is only partly right is not used at all. */
    fun parse(wellKnown: JsonObject): GifService? {
        val json = wellKnown[KEY] ?: return null
        return runCatchingExceptions { service(json.asObject(KEY)) }
            .onFailure { Timber.w(it, "Ignoring the GIF service of the homeserver") }
            .getOrNull()
    }

    private fun service(json: JsonObject): GifService {
        require(json["v"] == JsonPrimitive(VERSION)) { "Unknown version" }
        val baseUrl = baseUrl(json.text("base_url").orEmpty())
        val mediaHosts = json["media_hosts"] as? JsonArray
        require(mediaHosts != null && mediaHosts.size in 1..MAX_MEDIA_HOSTS) { "Invalid media_hosts" }
        val id = json.text("id").orEmpty()
        require(idForm.matches(id) && id != KlipyGifProvider.DESCRIPTION.id) { "Invalid id" }
        return GifService(
            baseUrl = baseUrl,
            description = GifProviderDescription(
                id = id,
                name = json.requiredText("name", MAX_NAME_LENGTH),
                searchPlaceholder = GifSearchPlaceholder(byLanguage = json.optionalObject("search_placeholder")?.let(::placeholders).orEmpty()),
                attribution = json.optionalObject("attribution")?.let(::attribution),
                hosts = GifServiceHostRule(
                    hosts = mediaHosts.map(::mediaHost).toSet() + baseUrl.toServiceHost(),
                    allowsLocalHttp = allowsLocalHttp,
                ),
            ),
        )
    }

    private fun baseUrl(text: String): HttpUrl {
        require(baseUrlForm.matches(text)) { "Invalid base_url" }
        val url = text.toHttpUrl()
        require(url.isHttps || allowsLocalHttp && url.host in GifServiceHostRule.LOCAL_HOSTS) { "Insecure base_url" }
        return if (url.pathSegments.last().isEmpty()) url else url.newBuilder().addPathSegment("").build()
    }

    private fun mediaHost(json: JsonElement): GifServiceHost {
        val text = json.asText("media_hosts").lowercase()
        val url = "https://$text/".toHttpUrl()
        val host = if (':' in url.host) "[${url.host}]" else url.host
        // A text that the URL spells in another way holds more than a host and a port.
        require('*' !in text && (text == host || text == "$host:${url.port}")) { "Invalid media_hosts" }
        return url.toServiceHost()
    }

    /** Without the blank ones, so that the next best is picked. */
    private fun placeholders(json: JsonObject): Map<String, String> = json
        .mapValues { (_, text) -> text.asText("search_placeholder") }
        .filterValues { it.isNotBlank() }

    private fun attribution(json: JsonObject) = GifAttribution(
        text = json.requiredText("text", MAX_ATTRIBUTION_LENGTH),
        url = json["url"]?.takeIf { it != JsonNull }?.asText("url")?.also { url -> require(url.toHttpUrl().isHttps) { "Insecure attribution" } },
    )

    private fun HttpUrl.toServiceHost() = GifServiceHost(host = host, port = port.takeIf { it != HttpUrl.defaultPort(scheme) })

    private fun JsonObject.requiredText(key: String, maxLength: Int): String {
        val text = text(key).orEmpty()
        require(text.isNotBlank() && text.codePointCount(0, text.length) <= maxLength) { "Invalid $key" }
        return text
    }

    private fun JsonObject.optionalObject(key: String): JsonObject? = get(key)?.takeIf { it != JsonNull }?.asObject(key)

    private fun JsonElement.asObject(key: String): JsonObject = requireNotNull(this as? JsonObject) { "Invalid $key" }

    private fun JsonElement.asText(key: String): String = requireNotNull((this as? JsonPrimitive)?.takeIf { it.isString }) { "Invalid $key" }.content

    private companion object {
        const val KEY = "global.gua.gif_service"
        const val VERSION = 1
        const val MAX_NAME_LENGTH = 40
        const val MAX_MEDIA_HOSTS = 4
        const val MAX_ATTRIBUTION_LENGTH = 80
        val idForm = Regex("[a-z0-9][a-z0-9._-]{0,31}")

        // Checked on the text, because parsing a URL silently drops an empty user, query or fragment, and spaces around it.
        val baseUrlForm = Regex("""https?://[^\s\\/?#@]+(?:/[^\s\\?#]*)?""", RegexOption.IGNORE_CASE)
    }
}
