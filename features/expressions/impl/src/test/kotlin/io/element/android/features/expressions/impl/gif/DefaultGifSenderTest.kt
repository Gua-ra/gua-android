/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import android.net.Uri
import com.google.common.truth.Truth.assertThat
import io.element.android.features.expressions.api.gif.GifFile
import io.element.android.features.expressions.api.gif.GifItem
import io.element.android.features.expressions.api.gif.GifProviderDescription
import io.element.android.features.expressions.api.gif.GifRendition
import io.element.android.features.expressions.api.gif.GifSendException
import io.element.android.features.expressions.api.gif.GifSize
import io.element.android.features.expressions.impl.keyboard.FakeImageFiles
import io.element.android.features.expressions.impl.keyboard.ImageFacts
import io.element.android.features.expressions.test.aGifProviderDescription
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.media.ImageInfo
import io.element.android.libraries.matrix.api.media.MatrixMediaLoader
import io.element.android.libraries.matrix.api.media.MediaFile
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrix.api.media.ThumbnailInfo
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.A_THREAD_ID
import io.element.android.libraries.matrix.test.media.FakeMatrixMediaLoader
import io.element.android.libraries.matrix.test.media.FakeMediaFile
import io.element.android.libraries.mediaupload.api.MediaOptimizationConfig
import io.element.android.libraries.mediaupload.api.MediaSender
import io.element.android.libraries.mediaupload.api.MediaSenderFactory
import io.element.android.libraries.mediaupload.api.MediaUploadInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

class DefaultGifSenderTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val server = MockWebServer()

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `the hd file and its still are sent as an animated webp image, untouched`() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(WEBP_BYTES)))
        server.enqueue(MockResponse().setBody(Buffer().write(JPEG_BYTES)))
        val mediaSender = RecordingMediaSender()
        val modes = mutableListOf<Timeline.Mode>()
        val sender = createSender(mediaSender = mediaSender, modes = modes)

        val result = sender.send(anItem(hdSize = 900_000), caption = "Morning!", inReplyToEventId = AN_EVENT_ID, timelineMode = Timeline.Mode.Live)

        assertThat(result.isSuccess).isTrue()
        assertThat(server.takeRequest().path).isEqualTo("/hd.webp")
        assertThat(server.takeRequest().path).isEqualTo("/hd.jpg")
        assertThat(modes).containsExactly(Timeline.Mode.Live)
        val sent = mediaSender.sent.single()
        assertThat(sent.caption).isEqualTo("Morning!")
        assertThat(sent.inReplyToEventId).isEqualTo(AN_EVENT_ID)
        assertThat(sent.fileName).isEqualTo("Happy Birthday.webp")
        assertThat(sent.fileBytes).isEqualTo(WEBP_BYTES.toByteString())
        assertThat(sent.thumbnailBytes).isEqualTo(JPEG_BYTES.toByteString())
        assertThat(sent.imageInfo).isEqualTo(
            ImageInfo(
                height = 280,
                width = 498,
                mimetype = "image/webp",
                size = WEBP_BYTES.size.toLong(),
                thumbnailInfo = ThumbnailInfo(height = 280, width = 498, mimetype = "image/jpeg", size = JPEG_BYTES.size.toLong()),
                thumbnailSource = null,
                blurhash = "a-blurhash",
                isAnimated = true,
            )
        )
    }

    @Test
    fun `an hd file over 1,5 MB sends md, in the thread the composer is in`() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(WEBP_BYTES)))
        server.enqueue(MockResponse().setBody(Buffer().write(JPEG_BYTES)))
        val mediaSender = RecordingMediaSender()
        val modes = mutableListOf<Timeline.Mode>()
        val sender = createSender(mediaSender = mediaSender, modes = modes)

        sender.send(anItem(hdSize = 1_500_001), caption = " ", inReplyToEventId = null, timelineMode = Timeline.Mode.Thread(A_THREAD_ID)).getOrThrow()

        assertThat(server.takeRequest().path).isEqualTo("/md.webp")
        assertThat(modes).containsExactly(Timeline.Mode.Thread(A_THREAD_ID))
        assertThat(mediaSender.sent.single().caption).isNull()
        assertThat(mediaSender.sent.single().imageInfo.width).isEqualTo(320)
    }

    @Test
    fun `a GIF that must be credited says so in the text of the message`() = runTest {
        server.dispatcher = dispatcher(animated = WEBP_BYTES, still = JPEG_BYTES)
        val item = anItem(hdSize = 900_000).copy(credit = "Maria Silva, CC BY 4.0")

        for ((caption, text) in listOf(null to "Happy Birthday", " " to "Happy Birthday", "Morning! " to "Morning!\nHappy Birthday")) {
            val mediaSender = RecordingMediaSender()
            createSender(mediaSender = mediaSender).send(item, caption = caption, inReplyToEventId = null, timelineMode = Timeline.Mode.Live).getOrThrow()

            assertThat(mediaSender.sent.single().caption).isEqualTo("$text (Maria Silva, CC BY 4.0)")
            assertThat(mediaSender.sent.single().fileName).isEqualTo("Happy Birthday.webp")
        }
    }

    @Test
    fun `a missing still sends the GIF without a thumbnail`() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(WEBP_BYTES)))
        server.enqueue(MockResponse().setResponseCode(404))
        val mediaSender = RecordingMediaSender()

        createSender(mediaSender = mediaSender).send(anItem(hdSize = 900_000), caption = null, inReplyToEventId = null, timelineMode = Timeline.Mode.Live)

        val sent = mediaSender.sent.single()
        assertThat(sent.thumbnailBytes).isNull()
        assertThat(sent.imageInfo.thumbnailInfo).isNull()
        assertThat(sent.imageInfo.blurhash).isNull()
    }

    @Test
    fun `a GIF file is sent as one, whatever the provider calls it`() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(GIF_BYTES)))
        server.enqueue(MockResponse().setBody(Buffer().write(JPEG_BYTES)))
        val mediaSender = RecordingMediaSender()

        createSender(mediaSender = mediaSender).send(anItem(hdSize = 900_000), caption = null, inReplyToEventId = null, timelineMode = Timeline.Mode.Live)

        assertThat(mediaSender.sent.single().imageInfo.mimetype).isEqualTo("image/gif")
        assertThat(mediaSender.sent.single().fileName).isEqualTo("Happy Birthday.gif")
    }

    @Test
    fun `a file of the keyboard is named after what it is, and one that is not a GIF is refused`() = runTest {
        for ((bytes, name) in listOf(GIF_BYTES to "GIF.gif", WEBP_BYTES to "GIF.webp")) {
            val mediaSender = RecordingMediaSender()
            createSender(mediaSender = mediaSender)
                .sendFile(temporaryFolder.newFile().apply { writeBytes(bytes) }, inReplyToEventId = null, timelineMode = Timeline.Mode.Live)
                .getOrThrow()
            assertThat(mediaSender.sent.single().fileName).isEqualTo(name)
        }

        val refused = createSender()
            .sendFile(temporaryFolder.newFile().apply { writeBytes(JPEG_BYTES) }, inReplyToEventId = null, timelineMode = Timeline.Mode.Live)
        assertThat(refused.exceptionOrNull()).isInstanceOf(GifSendException.UnreadableFile::class.java)
    }

    @Test
    fun `a GIF of the keyboard is announced as animated only when it has more than one frame`() = runTest {
        for ((isAnimated, announced) in listOf(true to true, false to null)) {
            val mediaSender = RecordingMediaSender()
            createSender(mediaSender = mediaSender, facts = SOME_FACTS.copy(isAnimated = isAnimated))
                .sendFile(temporaryFolder.newFile().apply { writeBytes(GIF_BYTES) }, inReplyToEventId = null, timelineMode = Timeline.Mode.Live)
                .getOrThrow()
            assertThat(mediaSender.sent.single().imageInfo.isAnimated).isEqualTo(announced)
        }
    }

    @Test
    fun `a file that is not an animated image is refused`() = runTest {
        val stillWebp = WEBP_BYTES.copyOf().also { it[20] = 0 }
        val html = "<html></html>".toByteArray()
        for (animated in listOf(stillWebp, JPEG_BYTES, html, byteArrayOf())) {
            assertRefused(animated, JPEG_BYTES)
        }
    }

    @Test
    fun `a still that is not a JPEG is left out`() = runTest {
        for (still in listOf(WEBP_BYTES, "<html></html>".toByteArray(), byteArrayOf())) {
            server.dispatcher = dispatcher(animated = WEBP_BYTES, still = still)
            val mediaSender = RecordingMediaSender()

            createSender(mediaSender = mediaSender).send(anItem(hdSize = 900_000), caption = null, inReplyToEventId = null, timelineMode = Timeline.Mode.Live)

            assertThat(mediaSender.sent.single().thumbnailBytes).isNull()
        }
    }

    @Test
    fun `files over 10 MB are refused`() = runTest {
        val padding = ByteArray(10_000_000)

        assertRefused(WEBP_BYTES + padding, JPEG_BYTES)
        assertRefused(WEBP_BYTES, JPEG_BYTES + padding)
    }

    @Test
    fun `a failed download sends nothing and leaves no file behind`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        val mediaSender = RecordingMediaSender()
        val cacheDir = temporaryFolder.newFolder()

        val result = createSender(mediaSender = mediaSender, cacheDir = cacheDir)
            .send(anItem(hdSize = 900_000), caption = null, inReplyToEventId = null, timelineMode = Timeline.Mode.Live)

        assertThat(result.exceptionOrNull()).isInstanceOf(GifSendException.DownloadFailed::class.java)
        assertThat(mediaSender.sent).isEmpty()
        assertThat(cacheDir.walk().filter { it.isFile }.toList()).isEmpty()
    }

    @Test
    fun `a file on a host that is not the provider's is never asked for`() = runTest {
        val item = anItem(hdSize = 900_000, provider = aGifProviderDescription(hosts = { _, host, _ -> host == "gifs.example.org" }))

        val result = createSender().send(item, caption = null, inReplyToEventId = null, timelineMode = Timeline.Mode.Live)

        assertThat(result.exceptionOrNull()?.cause).isInstanceOf(GifHostRefusedException::class.java)
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test
    fun `a failed send is a send failure and the files are removed`() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(WEBP_BYTES)))
        server.enqueue(MockResponse().setBody(Buffer().write(JPEG_BYTES)))
        val cacheDir = temporaryFolder.newFolder()

        val result = createSender(mediaSender = RecordingMediaSender(result = Result.failure(Exception("offline"))), cacheDir = cacheDir)
            .send(anItem(hdSize = 900_000), caption = null, inReplyToEventId = null, timelineMode = Timeline.Mode.Live)

        assertThat(result.exceptionOrNull()).isInstanceOf(GifSendException.SendFailed::class.java)
        assertThat(cacheDir.walk().filter { it.isFile }.toList()).isEmpty()
    }

    @Test
    fun `an item without an animated rendition is refused`() = runTest {
        val result = createSender().send(
            GifItem(id = "x", provider = aGifProviderDescription(), title = "X", renditions = emptyMap()),
            caption = null,
            inReplyToEventId = null,
            timelineMode = Timeline.Mode.Live,
        )

        assertThat(result.exceptionOrNull()).isInstanceOf(GifSendException.NoRendition::class.java)
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test
    fun `the file is named after the title, with the extension of what it is and nothing a path cannot hold`() {
        for ((title, name) in listOf(
            "Happy Birthday" to "Happy Birthday",
            "Friday: \"who's in?\"" to "Friday: \"who's in?\"",
            "  a / b\\c\n " to "a b c",
            "cat.gif" to "cat",
            ".." to "GIF",
            "" to "GIF",
            "x".repeat(300) to "x".repeat(100),
        )) {
            assertThat(DefaultGifSender.fileName(title, "image/webp")).isEqualTo("$name.webp")
            assertThat(DefaultGifSender.fileName(title, "image/gif")).isEqualTo("$name.gif")
        }
    }

    private suspend fun assertRefused(animated: ByteArray, still: ByteArray) {
        server.dispatcher = dispatcher(animated, still)
        val mediaSender = RecordingMediaSender()

        val result = createSender(mediaSender = mediaSender)
            .send(anItem(hdSize = 900_000), caption = null, inReplyToEventId = null, timelineMode = Timeline.Mode.Live)

        assertThat(result.exceptionOrNull()?.cause).isInstanceOf(GifRefusedException::class.java)
        assertThat(mediaSender.sent).isEmpty()
    }

    @Test
    fun `a GIF of an encrypted chat is sent as a new file that says nothing about that message`() = runTest {
        val source = MediaSource(url = "mxc://gua.global/secret", json = """{"key":"the old key"}""")
        val mediaLoader = RecordingMediaLoader(aTempFile(WEBP_BYTES))
        val mediaSender = RecordingMediaSender()
        val modes = mutableListOf<Timeline.Mode>()

        createSender(mediaSender = mediaSender, modes = modes, mediaLoader = mediaLoader)
            .sendCopy(source, caption = " ", inReplyToEventId = AN_EVENT_ID, timelineMode = Timeline.Mode.Thread(A_THREAD_ID))
            .getOrThrow()

        assertThat(mediaLoader.sources).containsExactly(source)
        assertThat(mediaLoader.closedCount).isEqualTo(1)
        assertThat(modes).containsExactly(Timeline.Mode.Thread(A_THREAD_ID))
        val sent = mediaSender.sent.single()
        assertThat(sent.fileName).isEqualTo("GIF.webp")
        assertThat(sent.caption).isNull()
        assertThat(sent.inReplyToEventId).isEqualTo(AN_EVENT_ID)
        assertThat(sent.fileBytes).isEqualTo(WEBP_BYTES.toByteString())
        assertThat(sent.thumbnailBytes).isEqualTo("still".toByteArray().toByteString())
        assertThat(sent.imageInfo).isEqualTo(
            ImageInfo(
                height = 100,
                width = 200,
                mimetype = "image/webp",
                size = WEBP_BYTES.size.toLong(),
                thumbnailInfo = ThumbnailInfo(height = 100, width = 200, mimetype = "image/jpeg", size = 5),
                thumbnailSource = null,
                blurhash = "a-blurhash",
                isAnimated = true,
            )
        )
        assertThat(sent.toString()).doesNotContain("secret")
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test
    fun `a GIF of a chat without encryption is uploaded again too, with only the user's own caption`() = runTest {
        val mediaLoader = RecordingMediaLoader(aTempFile(GIF_BYTES))
        val mediaSender = RecordingMediaSender()

        createSender(mediaSender = mediaSender, mediaLoader = mediaLoader)
            .sendCopy(MediaSource("mxc://gua.global/open"), caption = "Look! ", inReplyToEventId = null, timelineMode = Timeline.Mode.Live)
            .getOrThrow()

        val sent = mediaSender.sent.single()
        assertThat(sent.fileName).isEqualTo("GIF.gif")
        assertThat(sent.caption).isEqualTo("Look!")
        assertThat(sent.imageInfo.mimetype).isEqualTo("image/gif")
        assertThat(sent.fileBytes).isEqualTo(GIF_BYTES.toByteString())
    }

    @Test
    fun `a file of a chat that is too large, not animated or not there is not sent`() = runTest {
        val tooLarge = aTempFile(GIF_BYTES).also { file -> RandomAccessFile(file, "rw").use { it.setLength(10_000_001) } }
        for ((file, failure) in listOf(
            tooLarge to GifSendException.UnreadableFile::class.java,
            aTempFile(JPEG_BYTES) to GifSendException.UnreadableFile::class.java,
            null to GifSendException.DownloadFailed::class.java,
        )) {
            val mediaSender = RecordingMediaSender()
            val cacheDir = temporaryFolder.newFolder()

            val result = createSender(mediaSender = mediaSender, cacheDir = cacheDir, mediaLoader = RecordingMediaLoader(file))
                .sendCopy(MediaSource("mxc://gua.global/file"), caption = null, inReplyToEventId = null, timelineMode = Timeline.Mode.Live)

            assertThat(result.exceptionOrNull()).isInstanceOf(failure)
            assertThat(mediaSender.sent).isEmpty()
            assertThat(cacheDir.walk().filter { it.isFile }.toList()).isEmpty()
        }
    }

    private fun aTempFile(bytes: ByteArray) = temporaryFolder.newFile().apply { writeBytes(bytes) }

    private fun dispatcher(animated: ByteArray, still: ByteArray) = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest) =
            MockResponse().setBody(Buffer().write(if (request.path.orEmpty().endsWith(".webp")) animated else still))
    }

    private fun anItem(hdSize: Long, provider: GifProviderDescription = aGifProviderDescription()) = GifItem(
        id = "hello-42",
        provider = provider,
        title = "Happy Birthday",
        renditions = mapOf(
            GifSize.Hd to GifRendition(
                animated = GifFile(url = server.url("/hd.webp").toString(), width = 498, height = 280, size = hdSize),
                still = GifFile(url = server.url("/hd.jpg").toString(), width = 498, height = 280, size = 16_000),
            ),
            GifSize.Md to GifRendition(
                animated = GifFile(url = server.url("/md.webp").toString(), width = 320, height = 180, size = 300_000),
                still = GifFile(url = server.url("/md.jpg").toString(), width = 320, height = 180, size = 9000),
            ),
        ),
    )

    private fun createSender(
        mediaSender: RecordingMediaSender = RecordingMediaSender(),
        modes: MutableList<Timeline.Mode> = mutableListOf(),
        cacheDir: File = temporaryFolder.newFolder(),
        mediaLoader: MatrixMediaLoader = FakeMatrixMediaLoader(),
        facts: ImageFacts = SOME_FACTS,
    ) = DefaultGifSender(
        httpClients = GifHttpClients(KlipyConfig(apiKey = "", proxy = GifProxy.None)),
        mediaLoader = mediaLoader,
        mediaSenderFactory = MediaSenderFactory { mode ->
            modes += mode
            mediaSender
        },
        blurhashEncoder = { "a-blurhash" },
        imageFiles = FakeImageFiles(factsResult = { facts }),
        cacheDir = cacheDir,
        dispatchers = CoroutineDispatchers(io = Dispatchers.IO, computation = Dispatchers.Default, main = Dispatchers.Default),
    )

    private class RecordingMediaLoader(private val file: File?) : MatrixMediaLoader by FakeMatrixMediaLoader() {
        val sources = mutableListOf<MediaSource>()
        var closedCount = 0

        override suspend fun downloadMediaFile(source: MediaSource, mimeType: String?, filename: String?, useCache: Boolean): Result<MediaFile> {
            sources += source
            val path = file?.path ?: return Result.failure(Exception("offline"))
            return Result.success(
                object : MediaFile by FakeMediaFile(path) {
                    override fun close() {
                        closedCount++
                    }
                }
            )
        }
    }

    private class RecordingMediaSender(private val result: Result<Unit> = Result.success(Unit)) : MediaSender {
        data class Sent(
            val imageInfo: ImageInfo,
            val fileName: String,
            val fileBytes: ByteString,
            val thumbnailBytes: ByteString?,
            val caption: String?,
            val inReplyToEventId: EventId?,
        )

        val sent = mutableListOf<Sent>()

        override suspend fun sendPreProcessedMedia(
            mediaUploadInfo: MediaUploadInfo,
            caption: String?,
            formattedCaption: String?,
            inReplyToEventId: EventId?,
        ): Result<Unit> {
            val image = mediaUploadInfo as MediaUploadInfo.Image
            sent += Sent(
                imageInfo = image.imageInfo,
                fileName = image.file.name,
                fileBytes = image.file.readBytes().toByteString(),
                thumbnailBytes = image.thumbnailFile?.readBytes()?.toByteString(),
                caption = caption,
                inReplyToEventId = inReplyToEventId,
            )
            return result
        }

        override suspend fun preProcessMedia(uri: Uri, mimeType: String, mediaOptimizationConfig: MediaOptimizationConfig) = error("Not used")

        override suspend fun sendMedia(
            uri: Uri,
            mimeType: String,
            caption: String?,
            formattedCaption: String?,
            inReplyToEventId: EventId?,
            mediaOptimizationConfig: MediaOptimizationConfig,
        ) = error("Not used")

        override suspend fun sendVoiceMessage(uri: Uri, mimeType: String, waveForm: List<Float>, inReplyToEventId: EventId?) = error("Not used")

        override suspend fun sendGallery(
            mediaUploadInfos: List<MediaUploadInfo>,
            caption: String?,
            formattedCaption: String?,
            inReplyToEventId: EventId?,
        ) = error("Not used")

        override fun cleanUp() = Unit
    }

    private companion object {
        val WEBP_BYTES = "RIFF....WEBPVP8X....".toByteArray() + 0x02
        val GIF_BYTES = "GIF89a".toByteArray()
        val SOME_FACTS = ImageFacts(width = 200, height = 100, isAnimated = true, hasTransparency = false)
        val JPEG_BYTES = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
    }
}
