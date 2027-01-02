/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

class ServiceOriginTest {
    @Test
    fun `parses an origin with an https scheme, a host and an optional port`() {
        listOf("https://craft.example.org", "https://craft.example.org:8443", "https://localhost").forEach { value ->
            assertWithMessage(value).that(ServiceOrigin.parse(value)?.value).isEqualTo(value)
        }
        assertThat(ServiceOrigin.parse("https://craft.example.org:8443")?.address).isEqualTo("craft.example.org:8443")
    }

    @Test
    fun `rejects non-https URLs, malformed origins and URLs with additional components`() {
        listOf(
            "",
            "craft.example.org",
            "http://craft.example.org",
            "HTTPS://craft.example.org",
            "https://",
            "https://craft.example.org/",
            "https://craft.example.org/path",
            "https://craft.example.org?query",
            "https://craft.example.org#fragment",
            "https://sam@craft.example.org",
            "https://sam:secret@craft.example.org",
            "https://craft.example.org:",
            "https://craft.example.org:0",
            "https://craft.example.org:65536",
            "https://craft.example.org.",
            "https://.example.org",
            "https://-craft.example.org",
            "https://craft_example.org",
            "https://cráft.example.org",
            "https://craft.example.org\n",
            " https://craft.example.org",
            "https://craft.example.org\\@other.example.org",
            "https://[::1]",
            "https://" + "a".repeat(250) + ".example.org",
        ).forEach { value -> assertWithMessage(value).that(ServiceOrigin.parse(value)).isNull() }
    }

    @Test
    fun `owns only URLs with the same scheme, host and port`() {
        val origin = checkNotNull(ServiceOrigin.parse("https://craft.example.org"))
        listOf(
            "https://craft.example.org",
            "https://craft.example.org/a?b=https://other.example.org#c",
            "https://craft.example.org?b",
            "https://CRAFT.example.org/a",
            "https://craft.example.org:443/a",
        ).forEach { url -> assertWithMessage(url).that(origin.owns(url)).isTrue() }
        listOf(
            "http://craft.example.org/a",
            "HTTPS://craft.example.org/a",
            "https://craft.example.org.other.example.org/a",
            "https://other.example.org/craft.example.org",
            "https://craft.example.org:8443/a",
            "https://craft.example.org@other.example.org/a",
            "https://craft.example.org\\@other.example.org/a",
            "https://a.craft.example.org/a",
            "mailto:sam@craft.example.org",
            "",
        ).forEach { url -> assertWithMessage(url).that(origin.owns(url)).isFalse() }
    }
}
