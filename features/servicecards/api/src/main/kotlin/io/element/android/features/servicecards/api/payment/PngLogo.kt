/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.payment

import androidx.compose.runtime.Immutable
import java.nio.ByteBuffer
import kotlin.io.encoding.Base64

/** A PNG whose header was checked, so that decoding it cannot ask for more memory than its size limits allow. */
@Immutable
class PngLogo private constructor(private val png: ByteArray) {
    fun toByteArray(): ByteArray = png.copyOf()

    override fun equals(other: Any?): Boolean = other is PngLogo && png.contentEquals(other.png)

    override fun hashCode(): Int = png.contentHashCode()

    companion object {
        private const val MAX_BYTES = 40 * 1024
        private const val MAX_SIDE = 1024

        // Four characters for every three bytes, with padding.
        private const val MAX_CHARACTERS = (MAX_BYTES + 2) / 3 * 4
        private const val HEADER_LENGTH = 13
        private const val SIZE_END = 24
        private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        private val HEADER_TYPE = "IHDR".toByteArray()

        fun fromBase64(value: String): PngLogo? {
            if (value.length > MAX_CHARACTERS) return null
            val bytes = try {
                Base64.decode(value)
            } catch (_: IllegalArgumentException) {
                return null
            }
            return PngLogo(bytes).takeIf { bytes.size in SIZE_END..MAX_BYTES && hasAllowedHeader(bytes) }
        }

        private fun hasAllowedHeader(bytes: ByteArray): Boolean {
            val header = ByteBuffer.wrap(bytes)
            val signature = ByteArray(SIGNATURE.size).also { header.get(it) }
            val length = header.getInt()
            val type = ByteArray(HEADER_TYPE.size).also { header.get(it) }
            val width = header.getInt()
            val height = header.getInt()
            return signature.contentEquals(SIGNATURE) &&
                length == HEADER_LENGTH &&
                type.contentEquals(HEADER_TYPE) &&
                width in 1..MAX_SIDE &&
                height in 1..MAX_SIDE
        }
    }
}
