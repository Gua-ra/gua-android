/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.impl

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File
import java.util.UUID

/** Valid only while the wallpaper identity in account data equals [basis]. */
@Serializable
data class LocalDefaultPhoto(
    /** Unique per photo, because image caches are keyed by URL. */
    @SerialName("file") val fileName: String,
    @SerialName("w") val width: Int,
    @SerialName("h") val height: Int,
    @SerialName("size") val size: Long,
    @SerialName("blurhash") val blurhash: String?,
    @SerialName("dim") val dim: Int,
    @SerialName("align_x") val alignX: Int,
    @SerialName("align_y") val alignY: Int,
    @SerialName("basis") val basis: String,
)

internal class LocalDefaultPhotoFiles(private val sessionDirectory: File) {
    private val directory = File(sessionDirectory, "chat-theme-default-photo")

    fun file(fileName: String) = File(directory, fileName)

    /** Fails after sign-out, because the deleted session directory must not be recreated. */
    fun write(data: ByteArray): String {
        check(sessionDirectory.isDirectory) { "The session directory does not exist" }
        directory.mkdir()
        val fileName = "${UUID.randomUUID()}.jpg"
        file(fileName).writeBytes(data)
        return fileName
    }

    fun delete(fileName: String) {
        file(fileName).delete()
    }

    fun deleteAllExcept(fileName: String?) {
        directory.listFiles()?.filter { it.name != fileName }?.forEach { it.delete() }
    }
}
