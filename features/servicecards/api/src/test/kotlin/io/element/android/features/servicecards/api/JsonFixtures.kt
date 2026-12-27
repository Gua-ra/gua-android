/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

internal fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

/** The object with [key] set to the JSON [value], or without it when [value] is null. */
internal fun JsonObject.with(key: String, value: String?): JsonObject {
    return JsonObject(if (value == null) this - key else this + (key to Json.parseToJsonElement(value)))
}

/** The same as [with], one level down. */
internal fun JsonObject.withIn(parent: String, key: String, value: String?): JsonObject {
    return JsonObject(this + (parent to getValue(parent).jsonObject.with(key, value)))
}

internal fun nested(levels: Int): JsonElement = (1 until levels).fold(JsonArray(emptyList())) { inner, _ -> JsonArray(listOf(inner)) }
