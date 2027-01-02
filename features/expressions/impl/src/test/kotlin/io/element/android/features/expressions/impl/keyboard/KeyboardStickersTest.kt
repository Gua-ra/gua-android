/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.keyboard

import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.panel.ExpressionComposer
import io.element.android.features.expressions.api.panel.KeyboardContent
import io.element.android.features.expressions.api.sticker.StickerFile
import io.element.android.features.expressions.api.sticker.StickerImage
import io.element.android.features.expressions.api.sticker.StickerRelation
import io.element.android.features.expressions.impl.sticker.StickerImageEncoder
import io.element.android.features.expressions.test.FakeGifSender
import io.element.android.features.expressions.test.FakeStickerSender
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.AN_EVENT_ID_2
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import io.element.android.libraries.matrix.test.room.FakeJoinedRoom
import io.element.android.libraries.matrix.test.room.aRoomInfo
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.random.Random

private const val PNG_HEADER_SIZE = 33

@RunWith(RobolectricTestRunner::class)
class KeyboardStickersTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val uri = Uri.parse("content://keyboard/1")

    @Test
    fun `does not copy content that is neither a sticker nor a GIF`() = runTest {
        var copies = 0
        val stickers = createKeyboardStickers(
            imageFiles = FakeImageFiles(copyResult = {
                copies++
                null
            }),
        )

        assertThat(stickers.take(KeyboardContent(uri, "image/jpeg", isFromInputMethod = false))).isNull()
        assertThat(copies).isEqualTo(0)
    }

    @Test
    fun `resolves the MIME type from the URI when the keyboard does not provide one`() = runTest {
        val file = temporaryFolder.newFile()
        val stickers = createKeyboardStickers(imageFiles = FakeImageFiles(mimeTypeResult = { "image/gif" }, copyResult = { file }))

        assertThat(stickers.take(KeyboardContent(uri, null, isFromInputMethod = true))?.route).isEqualTo(KeyboardRoute.Gif)
    }

    @Test
    fun `sends an animated keyboard sticker without re-encoding`() = runTest {
        val file = temporaryFolder.newFile().apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val uploads = mutableListOf<StickerFile>()
        val sends = mutableListOf<StickerRelation>()
        val image = StickerImage(url = "mxc://gua.global/new", body = "Sticker", info = null)
        val composer = RecordingComposer()
        val stickers = createKeyboardStickers(
            imageFiles = FakeImageFiles(
                copyResult = { file },
                factsResult = { _, _ -> ImageFacts(400, 300, isAnimated = true, hasTransparency = true) },
            ),
            stickerSender = FakeStickerSender(
                uploadResult = {
                    uploads += it
                    Result.success(image)
                },
                sendResult = { _, relation ->
                    sends += relation
                    Result.success(AN_EVENT_ID)
                },
            ),
        )

        val received = stickers.take(KeyboardContent(uri, "image/webp", isFromInputMethod = true))!!
        val outcome = stickers.send(received, composer)

        assertThat(outcome).isEqualTo(KeyboardStickers.Outcome.SentSticker(image))
        assertThat(uploads.single()).isEqualTo(StickerFile(byteArrayOf(1, 2, 3), "image/webp", 400, 300, "Sticker", isAnimated = true))
        assertThat(sends).containsExactly(StickerRelation.None)
        assertThat(composer.sentCount).isEqualTo(1)
        assertThat(file.exists()).isFalse()
    }

    @Test
    fun `does not create stickers in rooms that are encrypted or have an unknown encryption state`() = runTest {
        val file = temporaryFolder.newFile()
        listOf(true, null).forEach { isEncrypted ->
            val stickers = createKeyboardStickers(isEncrypted = isEncrypted, imageFiles = FakeImageFiles(copyResult = { file }))

            assertThat(stickers.take(KeyboardContent(uri, "image/png", isFromInputMethod = true))).isNull()
            assertThat(stickers.take(KeyboardContent(uri, "image/webp.wasticker", isFromInputMethod = false))).isNull()
            assertThat(stickers.take(KeyboardContent(uri, "image/gif", isFromInputMethod = true))?.route).isEqualTo(KeyboardRoute.Gif)
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `removes the EXIF location from a still keyboard sticker`() = runTest {
        val picture = temporaryFolder.newFile().apply { writeBytes(transparentPng()) }
        ExifInterface(picture).apply {
            setLatLong(-23.5, -46.5)
            saveAttributes()
        }
        assertThat(ExifInterface(picture).latLong).isNotNull()

        assertThat(ExifInterface(uploadedSticker(picture.readBytes()).bytes.inputStream()).latLong).isNull()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `removes PNG text metadata from a still keyboard sticker`() = runTest {
        val sticker = uploadedSticker(transparentPng(text = "Author\u0000drawn by Ana"))

        assertThat(sticker.bytes.toString(Charsets.ISO_8859_1)).doesNotContain("drawn by Ana")
        assertThat(listOf(sticker.width, sticker.height)).containsExactly(64, 48).inOrder()
        assertThat(sticker.mimetype).isEqualTo("image/webp")
        assertThat(sticker.isAnimated).isFalse()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `applies the EXIF orientation to a still keyboard sticker`() = runTest {
        val picture = temporaryFolder.newFile().apply { writeBytes(transparentPng()) }
        ExifInterface(picture).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }

        val sticker = uploadedSticker(picture.readBytes())

        assertThat(listOf(sticker.width, sticker.height)).containsExactly(48, 64).inOrder()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `downscales a still keyboard sticker until it meets the file size limit`() = runTest {
        val random = Random(1)
        val noise = Bitmap.createBitmap(IntArray(900 * 900) { random.nextInt() }, 900, 900, Bitmap.Config.ARGB_8888)

        val sticker = uploadedSticker(noise.toPng())

        assertThat(sticker.width).isLessThan(512)
        assertThat(sticker.bytes.size).isAtMost(300_000)
    }

    @Test
    fun `returns NotOurs for an animated sticker with private metadata`() = runTest {
        val file = temporaryFolder.newFile()
        val stickers = createKeyboardStickers(
            imageFiles = FakeImageFiles(
                copyResult = { file },
                factsResult = { _, _ -> ImageFacts(400, 300, isAnimated = true, hasTransparency = true, hasPrivateMetadata = true) },
            ),
        )

        val outcome = stickers.send(stickers.take(KeyboardContent(uri, "image/webp.wasticker", isFromInputMethod = true))!!, RecordingComposer())

        assertThat(outcome).isEqualTo(KeyboardStickers.Outcome.NotOurs)
    }

    @Test
    fun `returns NotOurs for an opaque keyboard image and deletes the copy`() = runTest {
        val file = temporaryFolder.newFile()
        val stickers = createKeyboardStickers(
            imageFiles = FakeImageFiles(
                copyResult = { file },
                factsResult = { _, _ -> ImageFacts(400, 300, isAnimated = false, hasTransparency = false) },
            ),
        )

        val outcome = stickers.send(stickers.take(KeyboardContent(uri, "image/jpeg", isFromInputMethod = true))!!, RecordingComposer())

        assertThat(outcome).isEqualTo(KeyboardStickers.Outcome.NotOurs)
        assertThat(file.exists()).isFalse()
    }

    @Test
    fun `sends a keyboard GIF as a reply when a reply is active`() = runTest {
        val file = temporaryFolder.newFile()
        val sends = mutableListOf<EventId?>()
        val composer = RecordingComposer(inReplyToEventId = AN_EVENT_ID)
        val stickers = createKeyboardStickers(
            imageFiles = FakeImageFiles(copyResult = { file }),
            gifSender = FakeGifSender(sendFileResult = { _, inReplyTo, _ ->
                sends += inReplyTo
                Result.success(Unit)
            }),
        )

        val outcome = stickers.send(stickers.take(KeyboardContent(uri, "image/gif", isFromInputMethod = false))!!, composer)

        assertThat(outcome).isEqualTo(KeyboardStickers.Outcome.SentGif)
        assertThat(sends).containsExactly(AN_EVENT_ID)
        assertThat(composer.sentCount).isEqualTo(1)
    }

    @Test
    fun `accepts a GIF only when the file has a GIF signature`() = runTest {
        val photo = Uri.parse("content://files/photo")
        val gif = Uri.parse("content://files/gif")
        val context = InstrumentationRegistry.getInstrumentation().context
        shadowOf(context.contentResolver).apply {
            registerInputStream(photo, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte()).inputStream())
            registerInputStream(gif, "GIF89a and the rest".byteInputStream())
        }
        val copies = temporaryFolder.newFolder()
        val stickers = createKeyboardStickers(imageFiles = AndroidImageFiles(context, copies))

        assertThat(stickers.take(KeyboardContent(photo, "image/gif", isFromInputMethod = false))).isNull()
        assertThat(copies.walk().filter { it.isFile }.toList()).isEmpty()
        assertThat(stickers.take(KeyboardContent(gif, "image/gif", isFromInputMethod = false))?.route).isEqualTo(KeyboardRoute.Gif)
    }

    @Test
    fun `sends a sticker as a reply to the original event when the reply target changes during preparation`() = runTest {
        val file = temporaryFolder.newFile().apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val image = StickerImage(url = "mxc://gua.global/new", body = "Sticker", info = null)
        val sends = mutableListOf<StickerRelation>()
        val composer = RecordingComposer(inReplyToEventId = AN_EVENT_ID)
        val stickers = createKeyboardStickers(
            imageFiles = FakeImageFiles(
                copyResult = { file },
                factsResult = { _, _ ->
                    composer.inReplyToEventId = AN_EVENT_ID_2
                    ImageFacts(400, 300, isAnimated = true, hasTransparency = true)
                },
            ),
            stickerSender = FakeStickerSender(
                uploadResult = { Result.success(image) },
                sendResult = { _, relation ->
                    sends += relation
                    Result.success(AN_EVENT_ID)
                },
            ),
        )

        stickers.send(stickers.take(KeyboardContent(uri, "image/png", isFromInputMethod = true))!!, composer)

        assertThat(sends).containsExactly(StickerRelation.Reply(AN_EVENT_ID))
        assertThat(composer.answered).containsExactly(AN_EVENT_ID)
    }

    @Test
    fun `passes the original reply target to onSent when the target changes while a GIF is sent`() = runTest {
        val file = temporaryFolder.newFile()
        val composer = RecordingComposer(inReplyToEventId = AN_EVENT_ID)
        val stickers = createKeyboardStickers(
            imageFiles = FakeImageFiles(copyResult = { file }),
            gifSender = FakeGifSender(sendFileResult = { _, _, _ ->
                composer.inReplyToEventId = AN_EVENT_ID_2
                Result.success(Unit)
            }),
        )

        stickers.send(stickers.take(KeyboardContent(uri, "image/gif", isFromInputMethod = true))!!, composer)

        assertThat(composer.answered).containsExactly(AN_EVENT_ID)
    }

    private fun transparentPng(text: String? = null): ByteArray {
        val picture = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).toPng()
        val chunk = text?.let { "tEXt$it".toByteArray(Charsets.ISO_8859_1) } ?: return picture
        val textChunk = ByteBuffer.allocate(chunk.size + 8).putInt(chunk.size - 4).put(chunk).putInt(CRC32().apply { update(chunk) }.value.toInt()).array()
        return picture.copyOf(PNG_HEADER_SIZE) + textChunk + picture.copyOfRange(PNG_HEADER_SIZE, picture.size)
    }

    private fun Bitmap.toPng(): ByteArray = ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    private suspend fun TestScope.uploadedSticker(picture: ByteArray): StickerFile {
        val context = InstrumentationRegistry.getInstrumentation().context
        shadowOf(context.contentResolver).registerInputStream(uri, picture.inputStream())
        val uploads = mutableListOf<StickerFile>()
        val stickers = createKeyboardStickers(
            imageFiles = AndroidImageFiles(context, temporaryFolder.newFolder()),
            stickerSender = FakeStickerSender(
                uploadResult = {
                    uploads += it
                    Result.success(StickerImage(url = "mxc://gua.global/new", body = "Sticker", info = null))
                },
                sendResult = { _, _ -> Result.success(AN_EVENT_ID) },
            ),
        )

        stickers.send(stickers.take(KeyboardContent(uri, "image/png", isFromInputMethod = true))!!, RecordingComposer())
        return uploads.single()
    }

    private class RecordingComposer(override var inReplyToEventId: EventId? = null) : ExpressionComposer {
        override val timelineMode: Timeline.Mode = Timeline.Mode.Live
        val answered = mutableListOf<EventId?>()
        val sentCount get() = answered.size

        override suspend fun stickerRelation(replyTo: EventId?): StickerRelation = replyTo?.let(StickerRelation::Reply) ?: StickerRelation.None

        override fun insertEmoji(emoji: String) = Unit

        override fun onSent(answered: EventId?) {
            this.answered += answered
        }
    }

    private fun TestScope.createKeyboardStickers(
        isEncrypted: Boolean? = false,
        imageFiles: ImageFiles = FakeImageFiles(),
        stickerSender: FakeStickerSender = FakeStickerSender(),
        gifSender: FakeGifSender = FakeGifSender(),
    ) = KeyboardStickers(
        room = FakeJoinedRoom(baseRoom = FakeBaseRoom(initialRoomInfo = aRoomInfo().copy(isEncrypted = isEncrypted))),
        imageFiles = imageFiles,
        stickerSender = stickerSender,
        gifSender = gifSender,
        encoder = StickerImageEncoder(),
        dispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true),
    )
}
