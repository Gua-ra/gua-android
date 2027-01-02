/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.api

import io.element.android.libraries.core.data.tryOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.floor

// Keys are written in sorted order so iOS and Android send identical bytes.
object ChatBackgroundCodec {
    const val REMOVED_CONTENT = "{}"

    private const val VERSION = 1L
    private const val KIND_NONE = "none"
    private const val KIND_PRESET = "preset"
    private const val KIND_PHOTO = "photo"
    private const val KIND_ART = "art"
    private const val MAX_DIMENSION = 8192L
    private const val MAX_BLURHASH_LENGTH = 100

    fun decode(contentJson: String?): ChatTheme {
        val content = tryOrNull { Json.parseToJsonElement(contentJson.orEmpty()) } as? JsonObject ?: return ChatTheme.STOCK
        // Content of any other version keeps only its fallback wallpaper.
        if (content["v"].integerOrNull() != VERSION) return ChatTheme(decodePreset(content["fallback_preset"]))
        val background = when (content["kind"].stringOrNull()) {
            KIND_NONE -> ChatBackground.None
            KIND_PRESET -> decodePreset(content["preset"])
            KIND_PHOTO -> decodePhoto(content["photo"])
            KIND_ART -> ChatArtwork.fromId(content["art"].stringOrNull())?.let(ChatBackground::Art) ?: decodePreset(content["fallback_preset"])
            else -> decodePreset(content["fallback_preset"])
        }
        val bubble = ChatBubbleColor.fromId(content["bubble"].stringOrNull())
        val bubbleDark = ChatBubbleColor.fromId(content["bubble_dark"].stringOrNull())
        return ChatTheme(background, bubble, bubbleDark).normalized()
    }

    fun encode(theme: ChatTheme): String {
        val normalized = theme.normalized()
        if (normalized == ChatTheme.STOCK) return REMOVED_CONTENT
        val artwork = (normalized.background as? ChatBackground.Art)?.artwork
        return buildJsonObject {
            artwork?.let { put("art", it.id) }
            normalized.bubble?.let { put("bubble", it.id) }
            normalized.bubbleDark?.let { put("bubble_dark", it.id) }
            artwork?.let { put("fallback_preset", it.fallbackPreset.id) }
            when (val background = normalized.background) {
                ChatBackground.None -> put("kind", KIND_NONE)
                is ChatBackground.Art -> put("kind", KIND_ART)
                is ChatBackground.Preset -> {
                    put("kind", KIND_PRESET)
                    put("preset", background.preset.id)
                }
                is ChatBackground.Photo -> {
                    put("kind", KIND_PHOTO)
                    putJsonObject("photo") {
                        putJsonObject("align") {
                            put("x", background.alignX)
                            put("y", background.alignY)
                        }
                        background.blurhash?.let { put("blurhash", it) }
                        put("dim", background.dim)
                        put("h", background.height)
                        put("mimetype", background.mimetype)
                        put("size", background.size)
                        put("url", background.url)
                        put("w", background.width)
                    }
                }
            }
            put("v", VERSION)
        }.toString()
    }

    /** False for content this build would show otherwise than stored. */
    fun isUnderstood(contentJson: String?): Boolean {
        val content = tryOrNull { Json.parseToJsonElement(contentJson.orEmpty()) } as? JsonObject ?: return true
        if (content.isEmpty()) return true
        if (content["v"].integerOrNull() != VERSION) return false
        return when (content["kind"].stringOrNull()) {
            KIND_NONE -> true
            KIND_PRESET -> ChatBackgroundPreset.fromId(content["preset"].stringOrNull()) != null
            KIND_PHOTO -> decodePhoto(content["photo"]) is ChatBackground.Photo
            KIND_ART -> ChatArtwork.fromId(content["art"].stringOrNull()) != null
            else -> false
        }
    }

    private fun decodePreset(element: JsonElement?): ChatBackground {
        return ChatBackgroundPreset.fromId(element.stringOrNull())?.let(ChatBackground::Preset) ?: ChatBackground.None
    }

    private fun decodePhoto(element: JsonElement?): ChatBackground {
        val photo = element as? JsonObject ?: return ChatBackground.None
        val url = photo["url"].stringOrNull()?.takeIf { it.startsWith("mxc://") } ?: return ChatBackground.None
        val mimetype = photo["mimetype"].stringOrNull()?.takeIf { it.startsWith("image/") } ?: return ChatBackground.None
        val width = photo["w"].integerOrNull()?.takeIf { it in 1..MAX_DIMENSION } ?: return ChatBackground.None
        val height = photo["h"].integerOrNull()?.takeIf { it in 1..MAX_DIMENSION } ?: return ChatBackground.None
        val size = photo["size"].integerOrNull()?.takeIf { it in 1..ChatBackground.Photo.MAX_SIZE } ?: return ChatBackground.None
        val blurhash = photo["blurhash"].optional { it.stringOrNull()?.takeIf { hash -> hash.length <= MAX_BLURHASH_LENGTH } }
        val dim = photo["dim"].optional { it.clampedIntegerOrNull(ChatBackground.Photo.MAX_DIM) }
        val align = photo["align"].optional { it as? JsonObject }
        val alignX = align.value?.get("x").optional { it.clampedIntegerOrNull(ChatBackground.Photo.MAX_ALIGN) }
        val alignY = align.value?.get("y").optional { it.clampedIntegerOrNull(ChatBackground.Photo.MAX_ALIGN) }
        if (listOf(blurhash, dim, align, alignX, alignY).any { !it.isValid }) return ChatBackground.None
        return ChatBackground.Photo(
            url = url,
            mimetype = mimetype,
            width = width.toInt(),
            height = height.toInt(),
            size = size,
            blurhash = blurhash.value,
            dim = dim.value ?: ChatBackground.Photo.DEFAULT_DIM,
            alignX = alignX.value ?: ChatBackground.Photo.DEFAULT_ALIGN,
            alignY = alignY.value ?: ChatBackground.Photo.DEFAULT_ALIGN,
        )
    }
}

private data class OptionalField<T>(val value: T?, val isValid: Boolean)

private fun <T> JsonElement?.optional(parse: (JsonElement) -> T?): OptionalField<T> {
    if (this == null || this is JsonNull) return OptionalField(null, isValid = true)
    val value = parse(this)
    return OptionalField(value, isValid = value != null)
}

private fun JsonElement?.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

/** Reads 800.0 as 800, as iOS does. */
private fun JsonElement?.integerOrNull(): Long? {
    val number = (this as? JsonPrimitive)?.takeUnless { it.isString } ?: return null
    return number.longOrNull ?: number.doubleOrNull?.takeIf { it.isFinite() && it == floor(it) }?.toLong()
}

private fun JsonElement.clampedIntegerOrNull(max: Int): Int? = integerOrNull()?.coerceIn(0L, max.toLong())?.toInt()
