/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.gif.GifAttribution
import io.element.android.features.expressions.api.parseJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test

class GifServiceParserTest {
    @Test
    fun `a whole service is read`() {
        val service = parse(aService())!!

        assertThat(service.baseUrl).isEqualTo("https://gifs.example.org/v1/".toHttpUrl())
        with(service.description) {
            assertThat(id).isEqualTo("gua")
            assertThat(name).isEqualTo("Gua")
            assertThat(searchPlaceholder.text("pt-BR")).isEqualTo("Buscar GIFs")
            assertThat(attribution).isEqualTo(GifAttribution(text = "GIFs by Gua", url = "https://gifs.example.org/about"))
        }
    }

    @Test
    fun `without the key there is no service`() {
        assertThat(GifServiceParser(allowsLocalHttp = false).parse(parseJsonObject("""{"m.homeserver":{"base_url":"https://matrix.example.org"}}"""))).isNull()
    }

    @Test
    fun `the optional fields can be left out or null`() {
        for (absent in listOf(null, "null")) {
            val description = parse(aService("search_placeholder" to absent, "attribution" to absent))!!.description

            assertThat(description.searchPlaceholder.text("en")).isNull()
            assertThat(description.attribution).isNull()
        }
        val attribution = parse(aService("attribution" to """{"text":"GIFs by Gua"}"""))!!.description.attribution
        assertThat(attribution).isEqualTo(GifAttribution(text = "GIFs by Gua", url = null))
    }

    @Test
    fun `a service with another version is ignored`() {
        assertRefused("v", null, "0", "2", "\"1\"", "null")
    }

    @Test
    fun `an id is short, in lower case and not the one of KLIPY`() {
        assertAccepted("id", "\"g\"", "\"0.a_b-c\"", "\"${"a".repeat(32)}\"")
        assertRefused("id", null, "\"\"", "\"Gua\"", "\"-gua\"", "\"g ua\"", "\"gua\\n\"", "\"klipy\"", "\"${"a".repeat(33)}\"", "1")
    }

    @Test
    fun `a name has 1 to 40 characters`() {
        assertAccepted("name", "\"G\"", "\"${"a".repeat(40)}\"", "\"${"\uD83E\uDDAB".repeat(40)}\"")
        assertRefused("name", null, "\"\"", "\" \"", "\"${"a".repeat(41)}\"", "1")
    }

    @Test
    fun `a base URL gets the final slash it lacks`() {
        assertThat(parse(aService("base_url" to "\"https://gifs.example.org/v1\""))!!.baseUrl).isEqualTo("https://gifs.example.org/v1/".toHttpUrl())
        assertThat(parse(aService("base_url" to "\"https://gifs.example.org\""))!!.baseUrl).isEqualTo("https://gifs.example.org/".toHttpUrl())
    }

    @Test
    fun `a base URL is https, without user, query or fragment`() {
        assertRefused(
            "base_url",
            null,
            "\"\"",
            "\"gifs.example.org/v1/\"",
            "\"http://gifs.example.org/v1/\"",
            "\"http://localhost:8080/v1/\"",
            "\"ftp://gifs.example.org/v1/\"",
            "\"https://someone@gifs.example.org/v1/\"",
            "\"https://@gifs.example.org/v1/\"",
            "\"https://gifs.example.org/v1/?a=b\"",
            "\"https://gifs.example.org/v1/?\"",
            "\"https://gifs.example.org/v1/#a\"",
            "\"https://gifs.example.org/v1/#\"",
            "\" https://gifs.example.org/v1/\"",
            "\"https:///v1/\"",
            "1",
        )
    }

    @Test
    fun `media hosts are 1 to 4 exact hosts`() {
        assertAccepted("media_hosts", """["a.example.org"]""", """["a.example.org","b.example.org:8443","c.example.org","192.0.2.1"]""")
        assertRefused(
            "media_hosts",
            null,
            "[]",
            """["a.example.org","b.example.org","c.example.org","d.example.org","e.example.org"]""",
            "\"a.example.org\"",
            """[""]""",
            """[1]""",
            """["*.example.org"]""",
            """["https://a.example.org"]""",
            """["a.example.org/"]""",
            """["a.example.org/media"]""",
            """["a.example.org?a"]""",
            """["someone@a.example.org"]""",
            """["a.example.org:"]""",
            """["a.example.org:0"]""",
            """["a.example.org:99999"]""",
            """["a.example.org", "a b.example.org"]""",
        )
    }

    @Test
    fun `a blank search placeholder gives way to the next best`() {
        val placeholder = parse(aService("search_placeholder" to """{"en":" ","pt":"Procurar GIFs","pt-BR":""}"""))!!.description.searchPlaceholder

        assertThat(placeholder.text("pt-BR")).isEqualTo("Procurar GIFs")
        assertThat(placeholder.text("en")).isNull()
    }

    @Test
    fun `a wrong search placeholder or attribution refuses the service`() {
        assertRefused("search_placeholder", "\"Search GIFs\"", """{"en":1}""")
        assertAccepted("attribution", """{"text":"${"a".repeat(80)}"}""", """{"text":"a","url":null}""")
        assertRefused(
            "attribution",
            "\"GIFs by Gua\"",
            "{}",
            """{"text":""}""",
            """{"text":"${"a".repeat(81)}"}""",
            """{"text":"a","url":"http://gifs.example.org/about"}""",
            """{"text":"a","url":"about"}""",
            """{"text":"a","url":1}""",
        )
    }

    @Test
    fun `only the base URL's host and the media hosts are reached, over https and on their own port`() {
        val hosts = parse(aService("media_hosts" to """["media.example.org:8443","[2001:db8::1]"]"""))!!.description.hosts

        for (url in listOf("https://gifs.example.org/v1/gifs/search", "https://media.example.org:8443/m/a/hd.webp", "https://[2001:db8::1]/a")) {
            assertThat(hosts.allows(url.toHttpUrl())).isTrue()
        }
        for (url in listOf(
            "http://gifs.example.org/v1/",
            "https://gifs.example.org:8443/v1/",
            "https://media.example.org/m/a/hd.webp",
            "https://a.gifs.example.org/",
            "https://gifs.example.org.example.com/",
            "https://example.org/",
            "https://static.klipy.com/a.webp",
        )) {
            assertThat(hosts.allows(url.toHttpUrl())).isFalse()
        }
    }

    @Test
    fun `a debug build also reaches a service on the same computer over http`() {
        for (host in listOf("localhost:8080", "127.0.0.1:8080", "[::1]:8080", "10.0.2.2:8080")) {
            val json = aService("base_url" to "\"http://$host/v1/\"", "media_hosts" to "[\"$host\"]")

            assertThat(parse(json)).isNull()
            val hosts = parse(json, allowsLocalHttp = true)!!.description.hosts
            assertThat(hosts.allows("http://$host/v1/gifs/search".toHttpUrl())).isTrue()
            assertThat(hosts.allows("http://localhost:9090/".toHttpUrl())).isFalse()
        }
        assertThat(parse(aService("base_url" to "\"http://gifs.example.org/v1/\""), allowsLocalHttp = true)).isNull()
        assertThat(parse(aService(), allowsLocalHttp = true)!!.description.hosts.allows("http://gifs.example.org/v1/".toHttpUrl())).isFalse()
    }

    private fun assertAccepted(field: String, vararg values: String) {
        for (value in values) assertThat(parse(aService(field to value))?.let { value }).isEqualTo(value)
    }

    private fun assertRefused(field: String, vararg values: String?) {
        for (value in values) assertThat((value ?: "absent").takeIf { parse(aService(field to value)) != null }).isNull()
    }

    private fun parse(service: String, allowsLocalHttp: Boolean = false): GifService? =
        GifServiceParser(allowsLocalHttp).parse(parseJsonObject("""{"global.gua.gif_service":$service}"""))

    /** The example of the contract, with some fields replaced by other JSON, or left out when that is null. */
    private fun aService(vararg changes: Pair<String, String?>): String {
        val example = mapOf(
            "v" to "1",
            "id" to "\"gua\"",
            "name" to "\"Gua\"",
            "base_url" to "\"https://gifs.example.org/v1/\"",
            "media_hosts" to """["gifs.example.org"]""",
            "search_placeholder" to """{"en":"Search GIFs","pt-BR":"Buscar GIFs"}""",
            "attribution" to """{"text":"GIFs by Gua","url":"https://gifs.example.org/about"}""",
        )
        return (example + changes).filterValues { it != null }.entries.joinToString(",", "{", "}") { (key, value) -> "\"$key\":$value" }
    }
}
