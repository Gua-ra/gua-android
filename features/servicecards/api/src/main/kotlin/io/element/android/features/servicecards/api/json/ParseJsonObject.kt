/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.json

import io.element.android.libraries.core.data.tryOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private const val MAX_LEVELS = 32

/** Null for anything but an object. The depth is checked on the text, because the parser recurses and could overflow the stack. */
fun parseJsonObject(text: String): JsonObject? {
    if (text.isNestedDeeperThan(MAX_LEVELS)) return null
    return tryOrNull { Json.parseToJsonElement(text) as? JsonObject }
}

private fun String.isNestedDeeperThan(levels: Int): Boolean {
    var level = 0
    var isInString = false
    var isEscaped = false
    return any { character ->
        when {
            isEscaped -> isEscaped = false
            isInString && character == '\\' -> isEscaped = true
            character == '"' -> isInString = !isInString
            isInString -> Unit
            character == '[' || character == '{' -> level++
            character == ']' || character == '}' -> level--
        }
        level > levels
    }
}
