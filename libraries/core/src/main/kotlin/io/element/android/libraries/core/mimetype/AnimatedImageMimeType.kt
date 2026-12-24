/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.core.mimetype

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream

private const val WEBP_ANIMATION_FLAG = 0x02
private const val GIF_EXTENSION = 0x21
private const val GIF_IMAGE = 0x2C
private const val GIF_COLOR_TABLE_FLAG = 0x80
private const val GIF_COLOR_TABLE_SIZE = 0x07

/**
 * [MimeTypes.WebP] or [MimeTypes.Gif] when the content is such an image with more than one frame, null for anything else.
 * The frames are counted, because a GIF, and a WebP whose header announces an animation, can hold a single one.
 */
fun InputStream.animatedImageMimeType(): String? {
    val input = DataInputStream(buffered())
    return try {
        when (input.readAscii(4)) {
            "RIFF" -> MimeTypes.WebP.takeIf { input.hasSecondWebpFrame() }
            "GIF8" -> MimeTypes.Gif.takeIf { input.hasSecondGifFrame() }
            else -> null
        }
    } catch (_: EOFException) {
        null
    }
}

private fun DataInputStream.hasSecondWebpFrame(): Boolean {
    skipFully(4)
    if (readAscii(4) != "WEBP" || readAscii(4) != "VP8X") return false
    val headerSize = readWebpChunkSize()
    if (readUnsignedByte() and WEBP_ANIMATION_FLAG == 0) return false
    skipFully(headerSize - 1)
    var frames = 0
    while (true) {
        if (readAscii(4) == "ANMF" && ++frames == 2) return true
        skipFully(readWebpChunkSize())
    }
}

/** Little endian, and padded to an even number of bytes. */
private fun DataInputStream.readWebpChunkSize(): Long {
    val size = Integer.toUnsignedLong(Integer.reverseBytes(readInt()))
    return size + size % 2
}

private fun DataInputStream.hasSecondGifFrame(): Boolean {
    // The rest of the version, the width and the height.
    skipFully(6)
    val flags = readUnsignedByte()
    // The background color and the aspect ratio come before the color table.
    skipFully(2 + gifColorTableSize(flags))
    var frames = 0
    while (true) {
        when (readUnsignedByte()) {
            GIF_EXTENSION -> skipFully(1)
            GIF_IMAGE -> {
                if (++frames == 2) return true
                // The position and the size.
                skipFully(8)
                // The code size comes after the color table.
                skipFully(gifColorTableSize(readUnsignedByte()) + 1)
            }
            else -> return false
        }
        skipGifSubBlocks()
    }
}

private fun gifColorTableSize(flags: Int): Long = if (flags and GIF_COLOR_TABLE_FLAG == 0) 0 else 3L * (2 shl (flags and GIF_COLOR_TABLE_SIZE))

private fun DataInputStream.skipGifSubBlocks() {
    while (true) {
        val size = readUnsignedByte()
        if (size == 0) return
        skipFully(size.toLong())
    }
}

private fun DataInputStream.readAscii(size: Int) = String(ByteArray(size).also { readFully(it) }, Charsets.US_ASCII)

private fun DataInputStream.skipFully(count: Long) {
    var left = count
    while (left > 0) {
        val skipped = skip(left)
        if (skipped > 0) {
            left -= skipped
        } else {
            // Only reading tells a stream that cannot skip at the moment from one that has ended.
            readByte()
            left--
        }
    }
}
