/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.api

import io.element.android.libraries.core.data.tryOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.floor

object ChatThemeContent {
    /** Never equal to a canonical JSON identity. */
    const val IDENTITY_NONE = "none"

    private const val BUBBLE = "bubble"
    private const val BUBBLE_DARK = "bubble_dark"
    private val BUBBLE_KEYS = setOf(BUBBLE, BUBBLE_DARK)
    private val NO_WALLPAPER = JsonObject(mapOf("kind" to JsonPrimitive("none"), "v" to JsonPrimitive(1)))

    fun parse(contentJson: String?): JsonObject? = contentJson?.let { tryOrNull { Json.parseToJsonElement(it) } as? JsonObject }

    fun applyEdit(currentJson: String?, edit: ChatThemeEdit, target: ChatThemeEditTarget): String = applyEdit(parse(currentJson), edit, target)

    fun applyEdit(current: JsonObject?, edit: ChatThemeEdit, target: ChatThemeEditTarget): String = when (edit) {
        ChatThemeEdit.Remove -> ChatBackgroundCodec.REMOVED_CONTENT
        is ChatThemeEdit.Theme -> ChatBackgroundCodec.encode(edit.theme)
        is ChatThemeEdit.Bubbles -> {
            val content = base(current, target).toMutableMap()
            content.setOrRemove(BUBBLE, edit.bubble?.id)
            content.setOrRemove(BUBBLE_DARK, edit.bubbleDark?.id)
            written(JsonObject(content))
        }
        is ChatThemeEdit.Wallpaper -> {
            val base = base(current, target)
            val content = wallpaperContent(edit.background).toMutableMap()
            // Unknown bubble ids are kept only from content of the version this build writes.
            if (base["v"].isVersion1()) content.putAll(base.filterKeys { it in BUBBLE_KEYS })
            written(JsonObject(content))
        }
    }

    // Written as the encoder writes the stock theme, so a chat keeps following the default.
    private fun written(content: JsonObject): String = canonical(content).takeUnless { it == canonical(NO_WALLPAPER) } ?: ChatBackgroundCodec.REMOVED_CONTENT

    fun identity(content: JsonElement?): String {
        val obj = content as? JsonObject ?: return IDENTITY_NONE
        if (obj.isEmpty() || obj["v"].isVersion1() && obj["kind"].stringOrNull() == "none") return IDENTITY_NONE
        return canonical(JsonObject(obj.filterKeys { it !in BUBBLE_KEYS }))
    }

    fun identity(contentJson: String?): String = identity(parse(contentJson))

    /** True even for content that decodes to no theme, since writes start from it. */
    fun hasContent(contentJson: String?): Boolean = !parse(contentJson).isNullOrEmpty()

    /** Also true for a photo this build cannot show. */
    fun hasPhoto(default: ChatThemeDefaultContent): Boolean = hasPhoto(parse(default.contentJson), default.showsLocalPhoto)

    /** Whole numbers are written as integers: room versions 6 and later reject floats in events. */
    fun canonical(element: JsonElement): String = normalized(element).toString()

    /** A file URL must never reach room state or account data. */
    fun isWritable(contentJson: String): Boolean {
        val photo = parse(contentJson)?.get("photo") ?: return true
        val url = ((photo as? JsonObject)?.get("url") as? JsonPrimitive)?.takeIf { it.isString }?.content
        return url?.startsWith("mxc://") == true
    }

    private fun base(current: JsonObject?, target: ChatThemeEditTarget): JsonObject {
        if (!current.isNullOrEmpty()) return current
        return when (target) {
            ChatThemeEditTarget.AccountData -> NO_WALLPAPER
            is ChatThemeEditTarget.Room -> roomBaseFromDefault(parse(target.default.contentJson), target.default.showsLocalPhoto)
        }
    }

    // The default's photo stays private to its owner, so a chat copies only its bubbles.
    private fun roomBaseFromDefault(default: JsonObject?, showsLocalPhoto: Boolean): JsonObject {
        if (default.isNullOrEmpty()) return NO_WALLPAPER
        if (!hasPhoto(default, showsLocalPhoto)) return default
        if (!default["v"].isVersion1()) return NO_WALLPAPER
        return JsonObject(NO_WALLPAPER + default.filterKeys { it in BUBBLE_KEYS })
    }

    private fun hasPhoto(default: JsonObject?, showsLocalPhoto: Boolean): Boolean =
        showsLocalPhoto || default != null && ("photo" in default || default["kind"].stringOrNull() == "photo")

    private fun wallpaperContent(background: ChatBackground): JsonObject {
        // The encoder writes no wallpaper and no bubble as no theme at all.
        return parse(ChatBackgroundCodec.encode(ChatTheme(background)))?.takeIf { it.isNotEmpty() } ?: NO_WALLPAPER
    }

    private fun normalized(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.entries.sortedBy { it.key }.associate { it.key to normalized(it.value) })
        is JsonArray -> JsonArray(element.map(::normalized))
        is JsonPrimitive -> element.wholeNumberOrNull()?.let { JsonPrimitive(it) } ?: element
    }

    private fun MutableMap<String, JsonElement>.setOrRemove(key: String, value: String?) {
        if (value == null) remove(key) else put(key, JsonPrimitive(value))
    }
}

private fun JsonElement?.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonElement?.isVersion1(): Boolean = (this as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull == 1.0

private fun JsonPrimitive.wholeNumberOrNull(): Long? {
    if (isString || content.indexOfAny(charArrayOf('.', 'e', 'E')) < 0) return null
    val number = doubleOrNull ?: return null
    if (!number.isFinite() || number != floor(number)) return null
    if (number < Long.MIN_VALUE.toDouble() || number >= Long.MAX_VALUE.toDouble()) return null
    return number.toLong()
}
