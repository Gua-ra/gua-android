/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.keyboard

import dev.zacsweers.metro.Inject
import io.element.android.features.expressions.api.gif.GifSender
import io.element.android.features.expressions.api.panel.ExpressionComposer
import io.element.android.features.expressions.api.panel.KeyboardContent
import io.element.android.features.expressions.api.sticker.StickerContent
import io.element.android.features.expressions.api.sticker.StickerFile
import io.element.android.features.expressions.api.sticker.StickerImage
import io.element.android.features.expressions.api.sticker.StickerSender
import io.element.android.features.expressions.impl.sticker.StickerImageEncoder
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.extensions.flatMap
import io.element.android.libraries.matrix.api.room.JoinedRoom
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

@Inject
class KeyboardStickers(
    private val room: JoinedRoom,
    private val imageFiles: ImageFiles,
    private val stickerSender: StickerSender,
    private val gifSender: GifSender,
    private val encoder: StickerImageEncoder,
    private val dispatchers: CoroutineDispatchers,
) {
    data class Received(val file: File, val mimeType: String, val route: KeyboardRoute)

    sealed interface Outcome {
        data object NotOurs : Outcome

        data object SentGif : Outcome

        data class SentSticker(val image: StickerImage) : Outcome

        data class Failed(val error: Throwable) : Outcome
    }

    /** Runs inside the receive callback, copying the content while its uri is still readable. */
    fun take(content: KeyboardContent): Received? {
        val mimeType = content.mimeType ?: imageFiles.mimeType(content.uri) ?: return null
        val route = KeyboardContentRules.route(mimeType, content.isFromInputMethod)
        if (route == KeyboardRoute.Unchanged) return null
        // A sticker's file is stored unencrypted, so a picture becomes one only in a chat that is known not to be encrypted.
        if (route != KeyboardRoute.Gif && room.info().isEncrypted != false) return null
        val file = imageFiles.copy(content.uri) ?: return null
        // A GIF is sent byte for byte, so a photo with the wrong type would keep the location stored in it.
        if (route == KeyboardRoute.Gif && !imageFiles.isGif(file)) {
            file.delete()
            return null
        }
        return Received(file, mimeType, route)
    }

    suspend fun send(received: Received, composer: ExpressionComposer): Outcome {
        if (received.route == KeyboardRoute.Gif) {
            val answered = composer.inReplyToEventId
            return gifSender.sendFile(received.file, answered, composer.timelineMode).fold(
                onSuccess = {
                    composer.onSent(answered)
                    Outcome.SentGif
                },
                onFailure = { Outcome.Failed(it) },
            )
        }
        return try {
            // Read first: another reply can be started while the sticker is prepared and uploaded.
            val answered = composer.inReplyToEventId
            val stickerFile = withContext(dispatchers.io) { stickerFile(received) } ?: return Outcome.NotOurs
            val relation = composer.stickerRelation(answered)
            stickerSender.upload(stickerFile)
                .flatMap { image -> stickerSender.send(image, relation).map { image } }
                .fold(
                    onSuccess = { image ->
                        composer.onSent(answered)
                        Outcome.SentSticker(image)
                    },
                    onFailure = { Outcome.Failed(it) },
                )
        } finally {
            withContext(NonCancellable + dispatchers.io) { received.file.delete() }
        }
    }

    private fun stickerFile(received: Received): StickerFile? {
        val facts = imageFiles.facts(received.file, received.mimeType) ?: return null
        if (received.route == KeyboardRoute.StickerIfTransparent && !KeyboardContentRules.isSticker(facts)) return null
        // An animated file cannot be encoded again. The usual route for pictures removes what is private in it.
        if (facts.isAnimated && facts.hasPrivateMetadata) return null
        return if (KeyboardContentRules.needsReencoding(facts, received.file.length())) {
            imageFiles.decode(received.file, KeyboardContentRules.MAX_KEYBOARD_STICKER_SIDE)?.let { encoder.fit(it, StickerContent.DEFAULT_BODY) }
        } else {
            StickerFile(
                bytes = received.file.readBytes(),
                mimetype = KeyboardContentRules.uploadMimeType(received.mimeType),
                width = facts.width,
                height = facts.height,
                body = StickerContent.DEFAULT_BODY,
                isAnimated = facts.isAnimated,
            )
        }
    }
}
