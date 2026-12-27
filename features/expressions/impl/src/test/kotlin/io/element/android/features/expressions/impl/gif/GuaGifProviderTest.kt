/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.gif.GifCategory
import io.element.android.features.expressions.api.gif.GifFile
import io.element.android.features.expressions.api.gif.GifProviderDescription
import io.element.android.features.expressions.api.gif.GifSize
import io.element.android.features.expressions.api.parseJsonObject
import io.element.android.features.expressions.test.aGifProviderDescription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Test

class GuaGifProviderTest {
    private val server = MockWebServer()

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `what is searched for goes in the body and never in the URL`() = runTest {
        server.enqueue(MockResponse().setBody(aPage(anItem("g1"))))

        createProvider().search("bom dia", page = 2).getOrThrow()

        val request = server.takeRequest()
        assertThat(request.method).isEqualTo("POST")
        assertThat(request.path).isEqualTo("/v1/gifs/search")
        assertThat(request.getHeader("Content-Type")).startsWith("application/json")
        assertThat(request.json()).isEqualTo(parseJsonObject("""{"q":"bom dia","locale":"pt-BR","page":2,"per_page":30}"""))
    }

    @Test
    fun `a query longer than the service takes is cut`() = runTest {
        repeat(2) { server.enqueue(MockResponse().setBody(aPage())) }
        val provider = createProvider()

        provider.search("a".repeat(300), page = 1).getOrThrow()
        provider.search("a".repeat(199) + "\uD83D\uDE00", page = 1).getOrThrow()

        assertThat(server.takeRequest().json().text("q")).isEqualTo("a".repeat(200))
        assertThat(server.takeRequest().json().text("q")).isEqualTo("a".repeat(199))
    }

    @Test
    fun `a page keeps the service's order and says whether there is more`() = runTest {
        server.enqueue(MockResponse().setBody(aPage(anItem("g2"), anItem("g1"), hasNext = true)))

        val page = createProvider().trending(page = 3).getOrThrow()

        val request = server.takeRequest()
        assertThat(request.path).isEqualTo("/v1/gifs/trending")
        assertThat(request.json()).isEqualTo(parseJsonObject("""{"locale":"pt-BR","page":3,"per_page":30}"""))
        assertThat(page.items.map { it.id }).containsExactly("g2", "g1").inOrder()
        assertThat(page.hasNext).isTrue()
        val item = page.items.first()
        assertThat(item.provider).isEqualTo(description)
        assertThat(item.renditions[GifSize.Sm]?.animated).isEqualTo(GifFile("https://gifs.example.org/m/g2/sm.webp", width = 240, height = 180, size = 9000))
    }

    @Test
    fun `categories come with the smallest still of their cover, and those without one are left out`() = runTest {
        val categories = listOf(
            """{"id":"greetings","title":"Saudações","cover":${anItem("g1")}}""",
            """{"id":"love","title":"Amor","cover":{}}""",
            """{"id":"laughing","cover":${anItem("g2")}}""",
        )
        server.enqueue(MockResponse().setBody("""{"result":true,"data":[${categories.joinToString(",")}]}"""))

        val result = createProvider().categories().getOrThrow()

        val request = server.takeRequest()
        assertThat(request.path).isEqualTo("/v1/gifs/categories")
        assertThat(request.json()).isEqualTo(parseJsonObject("""{"locale":"pt-BR"}"""))
        val cover = GifFile("https://gifs.example.org/m/g1/sm.jpg", width = 240, height = 180, size = 900)
        assertThat(result).containsExactly(GifCategory(id = "greetings", title = "Saudações", cover = cover))
    }

    @Test
    fun `the GIFs of a category come in pages`() = runTest {
        server.enqueue(MockResponse().setBody(aPage(anItem("g1"))))

        val page = createProvider().category("greetings", page = 2).getOrThrow()

        val request = server.takeRequest()
        assertThat(request.path).isEqualTo("/v1/gifs/category")
        assertThat(request.json()).isEqualTo(parseJsonObject("""{"id":"greetings","locale":"pt-BR","page":2,"per_page":30}"""))
        assertThat(page.items.map { it.id }).containsExactly("g1")
    }

    @Test
    fun `items are asked for in one request, and those the service no longer has are left out`() = runTest {
        server.enqueue(MockResponse().setBody(aPage(anItem("g2"), anItem("g1"))))

        val items = createProvider().items(listOf("g2", "gone", "g1")).getOrThrow()

        val request = server.takeRequest()
        assertThat(request.path).isEqualTo("/v1/gifs/items")
        assertThat(request.json()).isEqualTo(parseJsonObject("""{"slugs":["g2","gone","g1"],"locale":"pt-BR"}"""))
        assertThat(items.map { it.id }).containsExactly("g2", "g1").inOrder()
    }

    @Test
    fun `no items are asked for without ids`() = runTest {
        assertThat(createProvider().items(emptyList()).getOrThrow()).isEmpty()
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test
    fun `an error is a failure, whatever its status`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"result":false,"error":"rate_limited"}"""))
        server.enqueue(MockResponse().setBody("""{"result":false,"error":"bad_request"}"""))
        server.enqueue(MockResponse().setBody("<html></html>"))
        val provider = createProvider()

        repeat(3) { assertThat(provider.trending(page = 1).isFailure).isTrue() }
    }

    @Test
    fun `an item without a file that can be laid out is left out`() = runTest {
        server.enqueue(MockResponse().setBody(aPage(anItem("g1", width = 0), anItem("g2"))))

        assertThat(createProvider().trending(page = 1).getOrThrow().items.map { it.id }).containsExactly("g2")
    }

    @Test
    fun `files anywhere but on the hosts of the service are left out`() = runTest {
        val elsewhere = listOf(
            "https://other.example.org",
            "https://gifs.example.org.example.com",
            "https://gifs.example.org@example.com",
            "https://gifs.example.org:8443",
            "http://gifs.example.org",
            "file://gifs.example.org",
            "content://gifs.example.org",
            "data:image/webp;base64,",
            "/data",
        )
        val items = elsewhere.mapIndexed { index, origin -> anItem("g$index", origin = origin) } + anItem("ok")
        server.enqueue(MockResponse().setBody(aPage(*items.toTypedArray())))
        val hosts = GifServiceHostRule(hosts = setOf(GifServiceHost(host = "gifs.example.org", port = null)), allowsLocalHttp = false)

        val page = createProvider(aGifProviderDescription(id = "gua", name = "Gua", hosts = hosts)).trending(page = 1).getOrThrow()

        assertThat(page.items.map { it.id }).containsExactly("ok")
    }

    @Test
    fun `the author and the licence are read only when the item has to name them, and it is left out without them`() = runTest {
        val sources = listOf(
            """{"credit":"Gua","licence":"LicenseRef-Gua-Made","licence_url":null,"page_url":null,"attribution_required":false}""",
            """{"credit":"Maria Silva","licence":"CC BY 4.0","licence_url":null,"page_url":null,"attribution_required":true}""",
            """{"credit":"Maria Silva","licence":" ","licence_url":null,"page_url":null,"attribution_required":true}""",
            """{"licence":"CC BY 4.0","attribution_required":true}""",
        )
        server.enqueue(MockResponse().setBody(aPage(*sources.mapIndexed { index, source -> anItem("g$index", source = source) }.toTypedArray())))

        val items = createProvider().trending(page = 1).getOrThrow().items

        assertThat(items.map { it.id to it.credit }).containsExactly("g0" to null, "g1" to "Maria Silva, CC BY 4.0").inOrder()
    }

    private val description = aGifProviderDescription(id = "gua", name = "Gua")

    private fun createProvider(description: GifProviderDescription = this.description) = GuaGifProvider(
        service = GifService(baseUrl = server.url("/v1/"), description = description),
        httpClient = GifHttpClient { OkHttpClient() },
        ioDispatcher = Dispatchers.IO,
        languageTag = { "pt-BR" },
    )

    private fun RecordedRequest.json() = parseJsonObject(body.readUtf8())

    private fun aPage(vararg items: String, hasNext: Boolean = false) =
        """{"result":true,"data":{"current_page":1,"per_page":30,"has_next":$hasNext,"data":[${items.joinToString(",")}]}}"""

    private fun anItem(slug: String, width: Int = 240, source: String = "null", origin: String = "https://gifs.example.org") = """
        {
          "slug": "$slug",
          "title": "Capivara rindo",
          "type": "gif",
          "source": $source,
          "file": {
            "sm": {
              "webp": {"url": "$origin/m/$slug/sm.webp", "width": $width, "height": 180, "size": 9000},
              "jpg": {"url": "$origin/m/$slug/sm.jpg", "width": $width, "height": 180, "size": 900}
            }
          }
        }
    """.trimIndent()
}
