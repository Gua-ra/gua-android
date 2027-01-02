/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.json

import io.element.android.features.servicecards.api.card.CardTextRules
import io.element.android.features.servicecards.api.card.ServiceRef
import io.element.android.features.servicecards.api.card.withNoBreakSpaces
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The exception message must not contain the field value, which can be sensitive. */
internal class InvalidFieldException(field: String) : Exception("Invalid $field")

/** Unknown fields are ignored. `null` and blank text are treated as absent. Any other invalid value throws [InvalidFieldException]. */
internal class StrictFields(private val json: JsonObject) {
    fun string(key: String): String = optionalString(key) ?: throw InvalidFieldException(key)

    fun optionalString(key: String): String? {
        val value = element(key) ?: return null
        return (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw InvalidFieldException(key)
    }

    fun text(key: String, maxLength: Int): String = optionalText(key, maxLength) ?: throw InvalidFieldException(key)

    fun optionalText(key: String, maxLength: Int, isAllowed: (String) -> Boolean = CardTextRules::isAllowed): String? {
        val text = optionalString(key)?.takeUnless { it.isBlank() } ?: return null
        return text.takeIf { it.lengthInCodePoints() <= maxLength && isAllowed(it) }?.withNoBreakSpaces() ?: throw InvalidFieldException(key)
    }

    /** Not validated with [CardTextRules]. */
    fun freeText(key: String, maxLength: Int): String = optionalFreeText(key, maxLength) ?: throw InvalidFieldException(key)

    fun optionalFreeText(key: String, maxLength: Int): String? {
        val text = optionalString(key)?.takeUnless { it.isBlank() } ?: return null
        return text.takeIf { it.lengthInCodePoints() <= maxLength } ?: throw InvalidFieldException(key)
    }

    fun ref(key: String): String = optionalRef(key) ?: throw InvalidFieldException(key)

    fun optionalRef(key: String): String? {
        val ref = optionalString(key) ?: return null
        return ref.takeIf(ServiceRef::isValid) ?: throw InvalidFieldException(key)
    }

    fun whole(key: String, range: LongRange): Long = optionalWhole(key, range) ?: throw InvalidFieldException(key)

    fun optionalWhole(key: String, range: LongRange): Long? {
        val value = element(key) ?: return null
        val digits = (value as? JsonPrimitive)?.takeIf { !it.isString }?.content?.takeIf(WHOLE_NUMBER::matches)
        return digits?.toLong()?.takeIf { it in range } ?: throw InvalidFieldException(key)
    }

    fun optionalFlag(key: String): Boolean? {
        val value = element(key) ?: return null
        return (value as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull() ?: throw InvalidFieldException(key)
    }

    fun fields(key: String): StrictFields = optionalFields(key) ?: throw InvalidFieldException(key)

    fun optionalFields(key: String): StrictFields? {
        val value = element(key) ?: return null
        return StrictFields(value as? JsonObject ?: throw InvalidFieldException(key))
    }

    fun list(key: String, maxSize: Int): List<JsonElement> {
        val value = element(key) ?: return emptyList()
        return (value as? JsonArray)?.takeIf { it.size <= maxSize } ?: throw InvalidFieldException(key)
    }

    fun fieldsList(key: String, maxSize: Int): List<StrictFields> = list(key, maxSize).map { element ->
        StrictFields(element as? JsonObject ?: throw InvalidFieldException(key))
    }

    private fun element(key: String): JsonElement? = json[key]?.takeUnless { it is JsonNull }

    private companion object {
        // Limited to 18 digits to fit in a Long.
        val WHOLE_NUMBER = Regex("0|[1-9][0-9]{0,17}")
    }
}

internal fun String.lengthInCodePoints(): Int = codePointCount(0, length)

internal inline fun <T> JsonObject.readStrictly(read: StrictFields.() -> T): T? = try {
    StrictFields(this).read()
} catch (_: InvalidFieldException) {
    null
}

/** Call this before `toString()` or `equals()` on an untrusted element. Both are recursive and can overflow the stack. */
internal fun JsonElement.isNestedDeeperThan(levels: Int): Boolean = when (this) {
    is JsonPrimitive -> false
    is JsonObject -> levels == 0 || values.any { it.isNestedDeeperThan(levels - 1) }
    is JsonArray -> levels == 0 || any { it.isNestedDeeperThan(levels - 1) }
}
