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
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class ChatArtworkManifestTest {
    // Relative to the module directory, which is the working directory of Gradle unit tests.
    private val assets = File("src/main/assets/${ChatArtwork.ASSETS_FOLDER}")
    private val manifest = Json.parseToJsonElement(File(assets, "manifest.json").readText()).jsonObject
    private val artworks = manifest.getValue("artworks").jsonArray.map { it.jsonObject }

    @Test
    fun `the catalog lists the same artworks as the manifest in the same order`() {
        assertThat(ChatArtwork.entries.map { it.id }).isEqualTo(artworks.map { it.string("id") })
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
            if (artwork.isLive) {
                message.that(artwork.stillTime).isEqualTo(entry.getValue("still_time").jsonPrimitive.float)
            } else {
                message.that(entry["still_time"]).isNull()
            }
        }
    }

    @Test
    fun `the images and Android shaders in the assets match the manifest checksums`() {
        ChatArtwork.entries.zip(artworks).forEach { (artwork, entry) ->
            val checksums = entry.obj("sha256")
            listOfNotNull(artwork.lightFile, artwork.darkFile, artwork.shaderFile).forEach { file ->
                assertWithMessage(file).that(File(assets, file).exists()).isTrue()
                assertWithMessage(file).that(sha256(File(assets, file))).isEqualTo(checksums.string(file))
            }
        }
    }

    @Test
    fun `the assets contain no iOS shaders`() {
        assertThat(assets.list().orEmpty().filter { it.endsWith(".msl") }).isEmpty()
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
}

private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content

private fun JsonObject.obj(key: String) = getValue(key).jsonObject

private fun sha256(file: File): String = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
