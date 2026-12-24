/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.gif

import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.expressions.api.gif.GifItem
import io.element.android.features.expressions.api.gif.GifRenditions
import io.element.android.features.expressions.api.gif.GifSelection
import io.element.android.features.expressions.api.gif.GifSendException
import io.element.android.features.expressions.api.gif.GifSender
import io.element.android.features.expressions.impl.keyboard.ImageFiles
import io.element.android.features.expressions.impl.keyboard.ImageHeaders
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.extensions.mapFailure
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.core.mimetype.withoutGifExtension
import io.element.android.libraries.di.CacheDirectory
import io.element.android.libraries.di.RoomScope
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.media.ImageInfo
import io.element.android.libraries.matrix.api.media.MatrixMediaLoader
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrix.api.media.ThumbnailInfo
import io.element.android.libraries.matrix.api.media.toFile
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.mediaupload.api.MediaSenderFactory
import io.element.android.libraries.mediaupload.api.MediaUploadInfo
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.util.UUID

/** Sends GIF files as they are: they never go through the media pre-processor. */
@ContributesBinding(RoomScope::class)
class DefaultGifSender(
    private val httpClients: GifHttpClients,
    private val mediaLoader: MatrixMediaLoader,
    private val mediaSenderFactory: MediaSenderFactory,
    private val blurhashEncoder: BlurhashEncoder,
    private val imageFiles: ImageFiles,
    @CacheDirectory private val cacheDir: File,
    private val dispatchers: CoroutineDispatchers,
) : GifSender {
    override suspend fun send(
        item: GifItem,
        caption: String?,
        inReplyToEventId: EventId?,
        timelineMode: Timeline.Mode,
    ): Result<Unit> {
        val selection = GifRenditions.forSending(item) ?: return Result.failure(GifSendException.NoRendition())
        val httpClient = httpClients.clientFor(item.provider)
        return inSendDirectory { directory ->
            val media = withContext(dispatchers.io) { runCatchingExceptions { download(httpClient, selection, directory) } }
                .getOrElse { return@inSendDirectory Result.failure(GifSendException.DownloadFailed(it)) }
            // The credit names the GIF, so that what the user wrote is not taken for the author's.
            // It is part of the caption, because apps do not show a body that is only the file name.
            val lines = listOfNotNull(caption?.trim()?.ifEmpty { null }, item.credit?.let { "${selection.body} ($it)" })
            sendMedia(media, lines.joinToString("\n").ifEmpty { null }, inReplyToEventId, timelineMode)
        }
    }

    override suspend fun sendFile(file: File, inReplyToEventId: EventId?, timelineMode: Timeline.Mode): Result<Unit> = try {
        inSendDirectory { directory ->
            val media = withContext(dispatchers.io) { runCatchingExceptions { prepareFile(file, directory) } }
                .getOrElse { return@inSendDirectory Result.failure(GifSendException.UnreadableFile(it)) }
            sendMedia(media, caption = null, inReplyToEventId, timelineMode)
        }
    } finally {
        withContext(NonCancellable + dispatchers.io) { file.delete() }
    }

    override suspend fun sendCopy(
        source: MediaSource,
        caption: String?,
        inReplyToEventId: EventId?,
        timelineMode: Timeline.Mode,
    ): Result<Unit> = inSendDirectory { directory ->
        val mediaFile = mediaLoader.downloadMediaFile(source, mimeType = null, filename = GifRenditions.DEFAULT_BODY)
            .getOrElse { return@inSendDirectory Result.failure(GifSendException.DownloadFailed(it)) }
        val media = withContext(dispatchers.io) {
            runCatchingExceptions {
                mediaFile.use {
                    val file = it.toFile()
                    checkSize(file.length())
                    prepareFile(file, directory)
                }
            }
        }.getOrElse { return@inSendDirectory Result.failure(GifSendException.UnreadableFile(it)) }
        sendMedia(media, caption?.trim()?.ifEmpty { null }, inReplyToEventId, timelineMode)
    }

    private suspend fun sendMedia(media: MediaUploadInfo, caption: String?, inReplyToEventId: EventId?, timelineMode: Timeline.Mode): Result<Unit> =
        mediaSenderFactory.create(timelineMode)
            .sendPreProcessedMedia(
                mediaUploadInfo = media,
                caption = caption,
                formattedCaption = null,
                inReplyToEventId = inReplyToEventId,
            )
            .mapFailure { GifSendException.SendFailed(it) }

    private suspend fun inSendDirectory(block: suspend (File) -> Result<Unit>): Result<Unit> {
        val directory = File(cacheDir, "$SEND_DIRECTORY/${UUID.randomUUID()}")
        return try {
            block(directory)
        } finally {
            // The send queue has its own copy once the send is queued.
            withContext(NonCancellable + dispatchers.io) { directory.deleteRecursively() }
        }
    }

    private suspend fun download(httpClient: GifHttpClient, selection: GifSelection, directory: File): MediaUploadInfo.Image {
        if (!directory.mkdirs()) throw IOException("Cannot create ${directory.name}")
        val download = File(directory, DOWNLOAD_FILE_NAME).also { fetch(httpClient, selection.file.url, it) }
        val mimeType = animatedMimeType(download)
        // Without a caption the SDK uses the file name as the body, so the file is named after the body.
        val file = File(directory, fileName(selection.body, mimeType))
        if (!download.renameTo(file)) throw IOException("Cannot name the downloaded GIF")
        val stillFile = selection.still?.let { still ->
            File(directory, STILL_FILE_NAME).takeIf { target ->
                runCatchingExceptions { fetch(httpClient, still.url, target) }
                    .onFailure {
                        // The GIF can go without a still that is missing, but not with one that is refused.
                        if (it is GifRefusedException) throw it
                        Timber.w(it, "Sending a GIF without its still")
                    }
                    .isSuccess
            }
        }
        if (stillFile != null && !ImageHeaders.isJpeg(ImageHeaders.read(stillFile))) throw GifRefusedException("The still is not a JPEG")
        return MediaUploadInfo.Image(
            file = file,
            imageInfo = imageInfo(file, selection.file.width, selection.file.height, mimeType, stillFile, isAnimated = true),
            thumbnailFile = stillFile,
        )
    }

    /** Read from the file itself, because the host may call it anything. */
    private fun animatedMimeType(file: File): String {
        val header = ImageHeaders.read(file)
        return when {
            ImageHeaders.isAnimatedWebp(header) -> MimeTypes.WebP
            ImageHeaders.isGif(header) -> MimeTypes.Gif
            else -> throw GifRefusedException("The file is neither an animated WebP nor a GIF")
        }
    }

    private fun prepareFile(source: File, directory: File): MediaUploadInfo.Image {
        if (!directory.mkdirs()) throw IOException("Cannot create ${directory.name}")
        val mimeType = animatedMimeType(source)
        val file = File(directory, fileName(GifRenditions.DEFAULT_BODY, mimeType))
        source.copyTo(file)
        val facts = imageFiles.facts(file) ?: throw IOException("Unreadable GIF")
        val stillFile = File(directory, STILL_FILE_NAME).takeIf { imageFiles.writeFirstFrame(file, it) }
        return MediaUploadInfo.Image(
            file = file,
            imageInfo = imageInfo(file, facts.width, facts.height, mimeType, stillFile, facts.isAnimated),
            thumbnailFile = stillFile,
        )
    }

    private fun imageInfo(file: File, width: Int, height: Int, mimetype: String, stillFile: File?, isAnimated: Boolean) = ImageInfo(
        height = height.toLong(),
        width = width.toLong(),
        mimetype = mimetype,
        size = file.length(),
        thumbnailInfo = stillFile?.let {
            ThumbnailInfo(height = height.toLong(), width = width.toLong(), mimetype = MimeTypes.Jpeg, size = it.length())
        },
        thumbnailSource = null,
        blurhash = stillFile?.let(blurhashEncoder::encode),
        isAnimated = true.takeIf { isAnimated },
    )

    private fun checkSize(size: Long) {
        if (size > MAX_DOWNLOAD_SIZE) throw GifRefusedException("The GIF is larger than $MAX_DOWNLOAD_SIZE bytes")
    }

    private suspend fun fetch(httpClient: GifHttpClient, url: String, target: File) {
        httpClient.okHttpClient.newCall(Request.Builder().url(url).build()).await().use { response ->
            if (!response.isSuccessful) throw IOException("The GIF host answered ${response.code}")
            response.body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        checkSize(total)
                        output.write(buffer, 0, read)
                    }
                }
            }
        }
    }

    companion object {
        private const val SEND_DIRECTORY = "gif-send"
        private const val DOWNLOAD_FILE_NAME = "download"
        private const val STILL_FILE_NAME = "still.jpg"
        private const val MAX_DOWNLOAD_SIZE = 10_000_000L
        private const val MAX_FILE_NAME_LENGTH = 100
        private val unsafeFileNameCharacters = Regex("[\\\\/\\s\\u0000-\\u001F]+")

        /**
         * Web clients show an image whose name has no extension as a file to download.
         * Recipients read the name as the text of the message, so only what a path cannot hold is replaced.
         */
        internal fun fileName(title: String, mimeType: String): String {
            val name = title
                .withoutGifExtension()
                .replace(unsafeFileNameCharacters, " ")
                .trim()
                .take(MAX_FILE_NAME_LENGTH)
                .trim()
                .takeUnless { it.all { char -> char == '.' } }
                ?: GifRenditions.DEFAULT_BODY
            return "$name.${if (mimeType == MimeTypes.Gif) "gif" else "webp"}"
        }
    }
}
