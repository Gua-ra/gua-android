/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.json

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

class ParseJsonObjectTest {
    @Test
    fun `only an object is read`() {
        assertThat(parseJsonObject("""{"a": [1, {"b": "c"}]}""")?.keys).containsExactly("a")
        listOf("", "{", "[]", "null", "1", "\"a\"", "{} {}", "{\"a\": }").forEach { text ->
            assertWithMessage(text).that(parseJsonObject(text)).isNull()
        }
    }

    @Test
    fun `nesting that would overflow the stack is refused`() {
        listOf("[", "{\"a\":").forEach { opening ->
            assertThat(parseJsonObject("""{"a": """ + opening.repeat(100_000))).isNull()
        }
        assertThat(parseJsonObject("""{"a": ${"[".repeat(31)}${"]".repeat(31)}}""")).isNotNull()
        assertThat(parseJsonObject("""{"a": ${"[".repeat(32)}${"]".repeat(32)}}""")).isNull()
    }

    @Test
    fun `brackets inside a text do not count`() {
        assertThat(parseJsonObject("""{"a": "\"${"[{".repeat(100)}"}""")).isNotNull()
        assertThat(parseJsonObject("""{"a": "\\", "b": ${"[".repeat(100_000)}""")).isNull()
    }
}
