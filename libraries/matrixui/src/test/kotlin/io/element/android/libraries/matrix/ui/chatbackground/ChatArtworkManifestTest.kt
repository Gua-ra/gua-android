/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.ChatArtworkSection
import io.element.android.libraries.chatbackground.api.ChatPhotoCredit
import io.element.android.libraries.chatbackground.api.ChatPhotoLicence
import io.element.android.libraries.chatbackground.api.ChatPhotoLicenceNotice
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.text.Normalizer

class ChatArtworkManifestTest {
    // Relative to the module directory, which is the working directory of Gradle unit tests.
    private val assets = File("src/main/assets/${ChatArtwork.ASSETS_FOLDER}")
    private val manifest = Json.parseToJsonElement(File(assets, "manifest.json").readText()).jsonObject
    private val artworks = manifest.getValue("artworks").jsonArray.map { it.jsonObject }

    // Set only when the private asset store is available. The tests skip restricted files without it.
    private val store = System.getenv("GUA_LICENSED_ASSETS_DIR")?.takeIf { it.isNotEmpty() }?.let { File(it, "wallpapers") }

    private fun fileOf(artwork: ChatArtwork, name: String): File? = if (artwork.isRestricted) store?.let { File(it, name) } else File(assets, name)

    @Test
    fun `the catalog lists the same artworks as the manifest in the same order`() {
        assertThat(ChatArtwork.entries.map { it.id }).isEqualTo(artworks.map { it.string("id") })
    }

    @Test
    fun `retired IDs match the manifest aliases, resolve to listed artworks and are not listed themselves`() {
        val aliases = manifest.obj("aliases").mapValues { it.value.jsonPrimitive.content }
        val listed = artworks.map { it.string("id") }
        assertThat(ChatArtwork.aliases.mapValues { it.value.id }).isEqualTo(aliases)
        assertThat(listed).containsAtLeastElementsIn(aliases.values.toSet())
        assertThat(listed).containsNoneIn(aliases.keys)
    }

    @Test
    fun `every artwork's metadata matches the manifest`() {
        ChatArtwork.entries.zip(artworks).forEach { (artwork, entry) ->
            val message = assertWithMessage(artwork.id)
            message.that(artwork.section.id).isEqualTo(entry.string("section"))
            message.that(artwork.isLive).isEqualTo(entry.getValue("live").jsonPrimitive.boolean)
            message.that(artwork.lightFile).isEqualTo(entry.obj("files").string("light"))
            message.that(artwork.darkFile).isEqualTo(entry.obj("files").string("dark"))
            message.that(artwork.bubble.id).isEqualTo(entry.obj("bubble").string("light"))
            message.that(artwork.bubbleDark.id).isEqualTo(entry.obj("bubble").string("dark"))
            message.that(artwork.anchor.x).isEqualTo(entry.obj("anchor").getValue("x").jsonPrimitive.float)
            message.that(artwork.anchor.y).isEqualTo(entry.obj("anchor").getValue("y").jsonPrimitive.float)
            message.that(artwork.fallbackPreset.id).isEqualTo(entry.string("fallback_preset"))
            message.that(artwork.shaderFile).isEqualTo(entry.obj("files")["agsl"]?.jsonPrimitive?.content)
            message.that(artwork.plateFile(isLight = true)).isEqualTo(entry.obj("files")["plate_light"]?.jsonPrimitive?.content)
            message.that(artwork.plateFile(isLight = false)).isEqualTo(entry.obj("files")["plate_dark"]?.jsonPrimitive?.content)
            if (artwork.isLive) {
                message.that(artwork.stillTime).isEqualTo(entry.getValue("still_time").jsonPrimitive.float)
            } else {
                message.that(entry["still_time"]).isNull()
            }
            message.that(artwork.isRestricted).isEqualTo(entry["restricted"]?.jsonPrimitive?.boolean ?: false)
        }
    }

    @Test
    fun `the assets contain no restricted artwork files`() {
        ChatArtwork.entries.filter { it.isRestricted }.forEach { artwork ->
            listOf(artwork.lightFile, artwork.darkFile).forEach { file ->
                assertWithMessage(file).that(File(assets, file).exists()).isFalse()
            }
        }
    }

    @Test
    fun `photo credits match the manifest in both appearances and other artworks have none`() {
        ChatArtwork.entries.zip(artworks).forEach { (artwork, entry) ->
            val message = assertWithMessage(artwork.id)
            if (!artwork.isPhoto) {
                message.that(entry.keys).containsNoneOf("credit", "credit_dark")
                return@forEach
            }
            val entryCredits = mapOf(true to entry.obj("credit"), false to (entry["credit_dark"] ?: entry.getValue("credit")).jsonObject)
            entryCredits.forEach { (isLight, entryCredit) ->
                val credit = requireNotNull(artwork.credit(isLight))
                message.that(credit.author).isEqualTo(entryCredit.string("author"))
                message.that(credit.text).isEqualTo(entryCredit["text"]?.jsonPrimitive?.content)
                message.that(credit.licence.manifestName).isEqualTo(entryCredit.string("licence"))
                message.that(credit.licence.deedUrl).isEqualTo(entryCredit.getValue("licence_url").jsonPrimitive.contentOrNull)
                message.that(credit.notice?.manifestId).isEqualTo(entryCredit["licence_notice"]?.jsonPrimitive?.contentOrNull)
                message.that(credit.sourceUrl).isEqualTo(entryCredit.getValue("source_url").jsonPrimitive.contentOrNull)
                message.that(entryCredit.string("modified")).isEqualTo("cropped and resized")
            }
        }
    }

    @Test
    fun `every photo credit in the manifest has an author and a licence`() {
        val credits = manifestCredits()
        assertThat(credits).isNotEmpty()
        credits.forEach { (where, credit) ->
            assertWithMessage(where).that(credit["author"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()).isNotEmpty()
            assertWithMessage(where).that(credit["licence"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()).isNotEmpty()
        }
    }

    @Test
    fun `every photo credit in the catalog has an author and a licence`() {
        catalogCredits().forEach { (where, credit) ->
            assertWithMessage(where).that(credit.author.trim()).isNotEmpty()
            assertWithMessage(where).that(credit.licence.manifestName.trim()).isNotEmpty()
        }
    }

    @Test
    fun `every credit link in the manifest uses HTTPS and an allowed host`() {
        assertLinksOnCreditSites(manifestLinks())
    }

    @Test
    fun `every credit link in the catalog uses HTTPS and an allowed host`() {
        assertLinksOnCreditSites(catalogLinks())
    }

    @Test
    fun `no credit in the manifest links to a code repository`() {
        manifestLinks().forEach { (where, url) -> assertWithMessage("$where $url").that(isCodeRepository(URI(url))).isFalse() }
    }

    @Test
    fun `no credit in the catalog links to a code repository`() {
        catalogLinks().forEach { (where, url) -> assertWithMessage("$where $url").that(isCodeRepository(URI(url))).isFalse() }
    }

    @Test
    fun `every all-rights-reserved credit in the manifest has a bundled notice and no licence link`() {
        val reserved = manifestCredits().filter { (_, credit) -> credit.string("licence") == ChatPhotoLicence.AllRightsReserved.manifestName }
        assertThat(reserved).isNotEmpty()
        reserved.forEach { (where, credit) ->
            assertWithMessage(where).that(credit.getValue("licence_url")).isEqualTo(JsonNull)
            assertWithMessage(where).that(credit["licence_notice"]?.jsonPrimitive?.contentOrNull).isIn(ChatPhotoLicenceNotice.entries.map { it.manifestId })
        }
    }

    @Test
    fun `every all-rights-reserved credit in the catalog has a bundled notice and no licence link`() {
        val reserved = catalogCredits().filter { (_, credit) -> credit.licence == ChatPhotoLicence.AllRightsReserved }
        assertThat(reserved).isNotEmpty()
        reserved.forEach { (where, credit) ->
            assertWithMessage(where).that(credit.licence.deedUrl).isNull()
            assertWithMessage(where).that(credit.notice).isNotNull()
        }
    }

    @Test
    fun `every photo file contains its credit as XMP metadata and has no EXIF metadata`() {
        ChatArtwork.photos.flatMap { photo -> listOf(true, false).map { photo to it } }.forEach { (photo, isLight) ->
            val credit = requireNotNull(photo.credit(isLight))
            val chunks = webpChunks(fileOf(photo, photo.file(isLight)) ?: return@forEach)
            val message = assertWithMessage(photo.file(isLight))
            message.that(chunks.keys).doesNotContain("EXIF")
            val xmp = chunks.getValue("XMP ").decodeToString()
            // Ignores diacritics, because the metadata of some files contains author names without accents.
            val names = xmp.withoutDiacritics()
            message.that(names).contains("<dc:creator><rdf:Seq><rdf:li>${xmlEscaped(credit.author).withoutDiacritics()}</rdf:li></rdf:Seq></dc:creator>")
            message.that(names).contains("<rdf:li xml:lang=\"x-default\">${xmlEscaped(credit.text ?: "Photo: ${credit.author}").withoutDiacritics()}. ")
            credit.licence.deedUrl?.let { url ->
                message.that(xmp).contains("<xmpRights:WebStatement>$url</xmpRights:WebStatement>")
            }
            val source = credit.sourceUrl
            if (source == null) {
                message.that(xmp).doesNotContain("<dc:source>")
            } else {
                message.that(xmp).contains("<dc:source>${xmlEscaped(source)}</dc:source>")
            }
        }
    }

    @Test
    fun `the images, plates and Android shaders in the assets match the manifest checksums`() {
        ChatArtwork.entries.zip(artworks).forEach { (artwork, entry) ->
            val checksums = entry.obj("sha256")
            entry.androidFiles().forEach { file ->
                val image = fileOf(artwork, file) ?: return@forEach
                assertWithMessage(file).that(image.exists()).isTrue()
                assertWithMessage(file).that(sha256(image)).isEqualTo(checksums.string(file))
            }
        }
    }

    @Test
    fun `the assets contain only the files that the manifest lists for Android`() {
        val unrestricted = ChatArtwork.entries.zip(artworks).filterNot { (artwork, _) -> artwork.isRestricted }.map { (_, entry) -> entry }
        val listed = unrestricted.flatMap { it.androidFiles() } + ChatArtwork.NOISE_FILE + "manifest.json"
        assertThat(assets.list().orEmpty().toList()).containsExactlyElementsIn(listed)
    }

    @Test
    fun `the manifest lists light and dark plates, named after the artwork, for exactly the shaders that declare one`() {
        artworks.forEach { entry ->
            val id = entry.string("id")
            val files = entry.obj("files").mapValues { it.value.jsonPrimitive.content }
            val declaresPlate = files["agsl"]?.let { "uniform shader u_plate;" in File(assets, it).readText() } ?: false
            val expected = if (declaresPlate) listOf("$id-plate-light.webp", "$id-plate-dark.webp") else listOf(null, null)
            assertWithMessage(id).that(listOf(files["plate_light"], files["plate_dark"])).isEqualTo(expected)
        }
    }

    @Test
    fun `every Android shader declares the uniforms the renderer sets`() {
        val uniform = Regex("""^uniform float(\d?) (\w+);$""", RegexOption.MULTILINE)
        ChatArtwork.entries.mapNotNull { it.shaderFile }.forEach { file ->
            val declared = uniform.findAll(File(assets, file).readText()).associate { match ->
                match.groupValues[2] to (match.groupValues[1].toIntOrNull() ?: 1)
            }
            assertWithMessage(file).that(declared).isEqualTo(LIVE_WALLPAPER_UNIFORMS)
        }
    }

    @Test
    fun `the grain tile in the assets matches the manifest checksum`() {
        val noise = manifest.obj("noise")
        assertThat(noise.string("file")).isEqualTo(ChatArtwork.NOISE_FILE)
        assertThat(sha256(File(assets, ChatArtwork.NOISE_FILE))).isEqualTo(noise.string("sha256"))
    }

    // Filters by section instead of by credit, because a photo without a credit must fail the test.
    private fun manifestCredits(): List<Pair<String, JsonObject>> = artworks
        .filter { it.string("section") == ChatArtworkSection.Photos.id }
        .flatMap { entry ->
            val files = entry.obj("files")
            val keys = if (files.string("light") == files.string("dark")) listOf("credit") else listOf("credit", "credit_dark")
            keys.map { key ->
                val where = "manifest ${entry.string("id")} $key"
                where to requireNotNull(entry[key]) { "$where is missing" }.jsonObject
            }
        }

    private fun catalogCredits(): List<Pair<String, ChatPhotoCredit>> = ChatArtwork.entries
        .filter { it.section == ChatArtworkSection.Photos }
        .flatMap { photo ->
            listOf(true, false).map { isLight ->
                val where = "catalog ${photo.id} ${if (isLight) "light" else "dark"}"
                where to requireNotNull(photo.credit(isLight)) { "$where has no credit" }
            }
        }

    private fun manifestLinks(): List<Pair<String, String>> = manifestCredits().flatMap { (where, credit) ->
        listOf("licence_url", "source_url").mapNotNull { key -> credit[key]?.jsonPrimitive?.contentOrNull?.let { "$where $key" to it } }
    }

    private fun catalogLinks(): List<Pair<String, String>> = catalogCredits().flatMap { (where, credit) ->
        listOfNotNull(credit.licence.deedUrl, credit.sourceUrl).map { where to it }
    }

    private fun assertLinksOnCreditSites(links: List<Pair<String, String>>) {
        assertThat(links).isNotEmpty()
        links.forEach { (where, url) ->
            val uri = URI(url)
            assertWithMessage("$where $url").that(uri.scheme).isEqualTo("https")
            assertWithMessage("$where $url").that(uri.host).isIn(CREDIT_LINK_HOSTS)
        }
    }
}

private val CREDIT_LINK_HOSTS = setOf("creativecommons.org", "commons.wikimedia.org", "nationalzoo.si.edu")

private val CODE_HOSTS = listOf("github.com", "githubusercontent.com", "gitlab.com", "bitbucket.org", "codeberg.org")

private val REPOSITORY_PATH = Regex("""/(-/)?(blob|tree|raw|src|commit|commits)/|\.git(/|$)""")

private fun isCodeRepository(uri: URI): Boolean {
    val host = uri.host.orEmpty()
    return CODE_HOSTS.any { host == it || host.endsWith(".$it") } || REPOSITORY_PATH.containsMatchIn(uri.path.orEmpty())
}

private fun String.withoutDiacritics() = Normalizer.normalize(this, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content

private fun JsonObject.obj(key: String) = getValue(key).jsonObject

private fun JsonObject.androidFiles() = obj("files").filterKeys { it != "msl" }.values.map { it.jsonPrimitive.content }.toSet()

private fun webpChunks(file: File): Map<String, ByteArray> {
    val bytes = file.readBytes()
    check(bytes.decodeToString(0, 4) == "RIFF" && bytes.decodeToString(8, 12) == "WEBP") { "${file.name} is not a WebP file" }
    val chunks = mutableMapOf<String, ByteArray>()
    var offset = 12
    while (offset + 8 <= bytes.size) {
        val size = ByteBuffer.wrap(bytes, offset + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        chunks[bytes.decodeToString(offset, offset + 4)] = bytes.copyOfRange(offset + 8, offset + 8 + size)
        offset += 8 + size + size % 2
    }
    return chunks
}

private fun xmlEscaped(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

private fun sha256(file: File): String = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
