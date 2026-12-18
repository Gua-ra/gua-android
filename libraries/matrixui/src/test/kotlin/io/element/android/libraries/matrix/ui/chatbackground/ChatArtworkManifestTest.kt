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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

class ChatArtworkManifestTest {
    // Unit tests run from the module's folder.
    private val assets = File("src/main/assets/${ChatArtwork.ASSETS_FOLDER}")
    private val manifest = Json.parseToJsonElement(File(assets, "manifest.json").readText()).jsonObject
    private val artworks = manifest.getValue("artworks").jsonArray.map { it.jsonObject }

    // Set only where the private store is checked out; without it a restricted artwork's files are not checked.
    private val store = System.getenv("GUA_LICENSED_ASSETS_DIR")?.takeIf { it.isNotEmpty() }?.let { File(it, "wallpapers") }

    private fun fileOf(artwork: ChatArtwork, name: String): File? = if (artwork.isRestricted) store?.let { File(it, name) } else File(assets, name)

    @Test
    fun `the catalog lists the manifest's artworks in its order`() {
        assertThat(ChatArtwork.entries.map { it.id }).isEqualTo(artworks.map { it.string("id") })
    }

    @Test
    fun `the retired ids are the manifest's, each with a listed artwork and no longer listed itself`() {
        val aliases = manifest.obj("aliases").mapValues { it.value.jsonPrimitive.content }
        val listed = artworks.map { it.string("id") }
        assertThat(ChatArtwork.aliases.mapValues { it.value.id }).isEqualTo(aliases)
        assertThat(listed).containsAtLeastElementsIn(aliases.values.toSet())
        assertThat(listed).containsNoneIn(aliases.keys)
    }

    @Test
    fun `every artwork agrees with the manifest`() {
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
    fun `a restricted artwork's files are not in the assets`() {
        ChatArtwork.entries.filter { it.isRestricted }.forEach { artwork ->
            listOf(artwork.lightFile, artwork.darkFile).forEach { file ->
                assertWithMessage(file).that(File(assets, file).exists()).isFalse()
            }
        }
    }

    @Test
    fun `every photo has the manifest's credit for each appearance and no other artwork has one`() {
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
                message.that(credit.licence.deedUrl).isEqualTo(entryCredit.string("licence_url"))
                message.that(credit.sourceUrl).isEqualTo(entryCredit.getValue("source_url").jsonPrimitive.contentOrNull)
                message.that(entryCredit.string("modified")).isEqualTo("cropped and resized")
            }
        }
    }

    @Test
    fun `every photo's files carry their credit in XMP and no EXIF`() {
        ChatArtwork.photos.flatMap { photo -> listOf(true, false).map { photo to it } }.forEach { (photo, isLight) ->
            val credit = requireNotNull(photo.credit(isLight))
            val chunks = webpChunks(fileOf(photo, photo.file(isLight)) ?: return@forEach)
            val message = assertWithMessage(photo.file(isLight))
            message.that(chunks.keys).doesNotContain("EXIF")
            val xmp = chunks.getValue("XMP ").decodeToString()
            message.that(xmp).contains("<dc:creator><rdf:Seq><rdf:li>${xmlEscaped(credit.author)}</rdf:li></rdf:Seq></dc:creator>")
            message.that(xmp).contains("<rdf:li xml:lang=\"x-default\">${xmlEscaped(credit.text ?: "Photo: ${credit.author}")}. ")
            message.that(xmp).contains("<xmpRights:WebStatement>${credit.licence.deedUrl}</xmpRights:WebStatement>")
            val source = credit.sourceUrl
            if (source == null) {
                message.that(xmp).doesNotContain("<dc:source>")
            } else {
                message.that(xmp).contains("<dc:source>${xmlEscaped(source)}</dc:source>")
            }
        }
    }

    @Test
    fun `every artwork's images, plates and Android shader are in the assets with the manifest's checksums`() {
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
    fun `the assets hold only the files the manifest lists for Android, so no iOS shader and nothing of a removed artwork`() {
        val unrestricted = ChatArtwork.entries.zip(artworks).filterNot { (artwork, _) -> artwork.isRestricted }.map { (_, entry) -> entry }
        val listed = unrestricted.flatMap { it.androidFiles() } + ChatArtwork.NOISE_FILE + "manifest.json"
        assertThat(assets.list().orEmpty().toList()).containsExactlyElementsIn(listed)
    }

    @Test
    fun `exactly the shaders that declare a plate have one for each appearance, named after the artwork`() {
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
    fun `the grain tile is in the assets with the manifest's checksum`() {
        val noise = manifest.obj("noise")
        assertThat(noise.string("file")).isEqualTo(ChatArtwork.NOISE_FILE)
        assertThat(sha256(File(assets, ChatArtwork.NOISE_FILE))).isEqualTo(noise.string("sha256"))
    }
}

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
