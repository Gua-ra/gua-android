/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import io.element.android.features.expressions.api.gif.GifCategory
import io.element.android.features.expressions.api.gif.GifFile
import io.element.android.features.expressions.api.gif.GifItem
import io.element.android.features.expressions.api.gif.GifPage
import io.element.android.features.expressions.api.gif.GifProviderDescription
import io.element.android.features.expressions.api.gif.GifRendition
import io.element.android.features.expressions.api.gif.GifSize
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Reads the answers of a provider: KLIPY's format, which other providers use too. */
internal object GifJson {
    private const val GIF_TYPE = "gif"

    fun page(root: JsonObject, requestedPage: Int, provider: GifProviderDescription): GifPage {
        val data = root["data"] as? JsonObject
        val items = (data?.get("data") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { json -> item(json, provider) } }
        return GifPage(
            items = items,
            page = data?.primitive("current_page")?.intOrNull ?: requestedPage,
            hasNext = data?.primitive("has_next")?.booleanOrNull ?: false,
        )
    }

    /** Leaves out a category without a title or a picture to show for it. */
    fun categories(root: JsonObject, provider: GifProviderDescription): List<GifCategory> =
        (root["data"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { json -> category(json, provider) } }

    private fun category(json: JsonObject, provider: GifProviderDescription): GifCategory? {
        val cover = (json["cover"] as? JsonObject)?.let { item(it, provider) } ?: return null
        return GifCategory(
            id = json.nonBlankText("id") ?: return null,
            title = json.nonBlankText("title") ?: return null,
            cover = GifSize.entries.reversed().firstNotNullOfOrNull { cover.renditions[it]?.still } ?: return null,
        )
    }

    /** Null for anything but a GIF, and without a file to show; KLIPY mixes other types, ads included, into some results. */
    fun item(json: JsonObject, provider: GifProviderDescription): GifItem? {
        if (json.primitive("type")?.content != GIF_TYPE) return null
        // Favourites and recents store the slug: KLIPY looks items up by slug, not by numeric id.
        val slug = json.primitive("slug")?.content?.takeIf { it.isNotBlank() } ?: return null
        val files = json["file"] as? JsonObject
        val renditions = GifSize.entries.mapNotNull { size ->
            val formats = files?.get(size.key) as? JsonObject ?: return@mapNotNull null
            val rendition = GifRendition(animated = file(formats["webp"], provider), still = file(formats["jpg"], provider))
            (size to rendition).takeIf { rendition.animated != null }
        }.toMap().ifEmpty { return null }
        val source = (json["source"] as? JsonObject)?.takeIf { it.primitive("attribution_required")?.booleanOrNull == true }
        return GifItem(
            id = slug,
            provider = provider,
            title = json.text("title").orEmpty(),
            renditions = renditions,
            // An item that has to name them and does not is left out.
            credit = source?.let { listOf(it.nonBlankText("credit") ?: return null, it.nonBlankText("licence") ?: return null).joinToString() },
        )
    }

    private fun JsonObject.nonBlankText(key: String): String? = text(key)?.trim()?.takeIf { it.isNotEmpty() }

    /** The host is checked here too, because the previews are shown by Coil, which also reads `file:`, `content:` and `data:` addresses. */
    private fun file(element: JsonElement?, provider: GifProviderDescription): GifFile? {
        val json = element as? JsonObject ?: return null
        val url = json.text("url")?.toHttpUrlOrNull()?.takeIf { provider.hosts.allows(it) } ?: return null
        return GifFile(
            url = url.toString(),
            width = json.primitive("width")?.intOrNull?.takeIf { it > 0 } ?: return null,
            height = json.primitive("height")?.intOrNull?.takeIf { it > 0 } ?: return null,
            size = json.primitive("size")?.longOrNull ?: return null,
        )
    }
}

internal fun JsonObject.primitive(key: String): JsonPrimitive? = get(key) as? JsonPrimitive

internal fun JsonObject.text(key: String): String? = primitive(key)?.takeIf { it.isString }?.content
