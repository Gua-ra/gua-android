/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.BiasAbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.decode.BitmapFactoryDecoder
import coil3.request.ImageRequest
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.androidutils.system.areAnimationsEnabled
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundFill
import io.element.android.libraries.chatbackground.api.ChatBackgroundPreset
import io.element.android.libraries.chatbackground.api.ChatBackgroundService
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.chatbackground.api.UnitPoint
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrixmedia.api.MediaRequestData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.firstOrNull
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

private const val CROSSFADE_DURATION_MS = 200
internal const val MAX_DECODED_EDGE_PX = 2048
private const val MAX_SOURCE_EDGE_PX = 4096
private const val FILE_URL_PREFIX = "file://"

/** Emits when a photo that failed to load may be tried again. */
val LocalChatPhotoRetries = staticCompositionLocalOf<Flow<Unit>> { emptyFlow() }

private enum class PhotoLoad {
    Loading,
    Loaded,
    Failed,

    /** Shows as [Failed] does, so the blurhash does not flash at every attempt. */
    Retrying,

    /** The file arrived but is too large or not an image, so another download would end the same. */
    Refused,
}

@Composable
fun ChatBackgroundService.collectThemeAsState(room: JoinedRoom): State<ChatTheme> {
    val initial = remember { currentTheme(room.roomId) }
    return remember { themeFlow(room) }.collectAsState(initial)
}

@Composable
fun rememberChatBackgroundTransition(background: ChatBackground): Transition<ChatBackground> {
    return updateTransition(targetState = background, label = "chat-background")
}

val Transition<ChatBackground>.isShowingBackground: Boolean
    get() = currentState != ChatBackground.None || targetState != ChatBackground.None

/**
 * A live artwork animates with [live] cues, or as one of a screen's [thumbnails].
 * Without either it shows its still.
 * With [loadsBothAppearances] the other still of a photo pair or a live artwork loads too, so a light and dark toggle shows it at once.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun ChatBackgroundCanvas(
    transition: Transition<ChatBackground>,
    modifier: Modifier = Modifier,
    live: LiveWallpaperCues? = null,
    loadsBothAppearances: Boolean = false,
    thumbnails: LiveThumbnails? = null,
) {
    val context = LocalContext.current
    val animationsEnabled = remember(context) { context.areAnimationsEnabled() }
    val unavailable = rememberUnavailableArtworks()
    transition.Crossfade(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics {
                if (live != null) liveWallpaperCues = live
            },
        animationSpec = if (animationsEnabled) tween(CROSSFADE_DURATION_MS) else snap(),
    ) { background ->
        Box(modifier = Modifier.fillMaxSize()) {
            when (val shown = background.resolved(unavailable)) {
                ChatBackground.None -> Box(Modifier.fillMaxSize().background(ElementTheme.colors.bgCanvasDefault))
                is ChatBackground.Preset -> {
                    val fill = shown.preset.fill(ElementTheme.isLightTheme)
                    val grain = if (fill is ChatBackgroundFill.Solid) null else rememberWallpaperGrain()
                    Box(Modifier.fillMaxSize().drawChatBackgroundFill(fill).wallpaperGrain(grain))
                    ChatBackgroundScrim(photoDim = null)
                }
                is ChatBackground.Art -> ArtBackground(
                    artwork = shown.artwork,
                    live = live,
                    loadsBothAppearances = loadsBothAppearances,
                    thumbnails = thumbnails,
                )
                is ChatBackground.Photo -> PhotoBackground(shown)
            }
        }
    }
}

@Composable
fun ChatBackgroundCanvas(
    background: ChatBackground,
    modifier: Modifier = Modifier,
    live: LiveWallpaperCues? = null,
    loadsBothAppearances: Boolean = false,
    thumbnails: LiveThumbnails? = null,
) {
    ChatBackgroundCanvas(
        transition = rememberChatBackgroundTransition(background),
        modifier = modifier,
        live = live,
        loadsBothAppearances = loadsBothAppearances,
        thumbnails = thumbnails,
    )
}

fun Modifier.drawChatBackgroundFill(fill: ChatBackgroundFill): Modifier = drawBehind { drawFill(fill) }

private fun DrawScope.drawFill(fill: ChatBackgroundFill) {
    when (fill) {
        is ChatBackgroundFill.Solid -> drawRect(Color(fill.color))
        is ChatBackgroundFill.LinearGradient -> drawRect(
            Brush.linearGradient(
                colorStops = fill.stops.map { it.offset to Color(it.color) }.toTypedArray(),
                start = offsetOf(fill.start),
                end = offsetOf(fill.end),
            )
        )
        is ChatBackgroundFill.Aurora -> {
            drawRect(Color(fill.base))
            drawGlow(Color(fill.glowA), ChatBackgroundFill.Aurora.GLOW_A_CENTER, ChatBackgroundFill.Aurora.GLOW_A_RADIUS)
            drawGlow(Color(fill.glowB), ChatBackgroundFill.Aurora.GLOW_B_CENTER, ChatBackgroundFill.Aurora.GLOW_B_RADIUS)
        }
    }
}

private fun DrawScope.drawGlow(color: Color, center: UnitPoint, radius: Float) {
    drawRect(
        Brush.radialGradient(
            colors = listOf(color, color.copy(alpha = 0f)),
            center = offsetOf(center),
            radius = radius * max(size.width, size.height),
        )
    )
}

private fun DrawScope.offsetOf(point: UnitPoint) = Offset(point.x * size.width, point.y * size.height)

@Composable
private fun PhotoBackground(photo: ChatBackground.Photo) {
    var load by remember(photo.url) { mutableStateOf(PhotoLoad.Loading) }
    if (load == PhotoLoad.Failed) {
        val retries = LocalChatPhotoRetries.current
        LaunchedEffect(retries) {
            if (retries.firstOrNull() != null) load = PhotoLoad.Retrying
        }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.roundToInt().coerceIn(1, MAX_DECODED_EDGE_PX)
        val heightPx = with(density) { maxHeight.toPx() }.roundToInt().coerceIn(1, MAX_DECODED_EDGE_PX)
        if (load != PhotoLoad.Loaded) {
            Box(Modifier.fillMaxSize().background(ElementTheme.colors.bgCanvasDefault))
        }
        if (load == PhotoLoad.Loading) {
            ChatBackgroundBlurHash(photo.blurhash, photo.width, photo.height, photo.alignX, photo.alignY)
        }
        if (load != PhotoLoad.Failed && load != PhotoLoad.Refused) {
            val context = LocalContext.current
            val request = remember(photo.url, widthPx, heightPx) {
                // Downloaded to a file, not into memory, so Coil decodes it downsampled; the declared size is not trusted.
                val kind = MediaRequestData.Kind.File(
                    fileName = "chat-background",
                    mimeType = photo.mimetype,
                    maxBytes = ChatBackground.Photo.MAX_SIZE,
                    maxPixelEdge = MAX_SOURCE_EDGE_PX,
                )
                // The personal default's photo can be a file kept on this device.
                val data = if (photo.url.startsWith(FILE_URL_PREFIX)) {
                    File(photo.url.removePrefix(FILE_URL_PREFIX))
                } else {
                    MediaRequestData(MediaSource(photo.url), kind)
                }
                ImageRequest.Builder(context)
                    .data(data)
                    .size(widthPx, heightPx)
                    // Another member's photo must decode as a still raster, never as SVG or an endless animation.
                    .decoderFactory(BitmapFactoryDecoder.Factory())
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = chatBackgroundPhotoAlignment(photo.alignX, photo.alignY),
                onSuccess = { load = PhotoLoad.Loaded },
                // Thrown for a file over the limits or one that does not decode, never for a failed download.
                onError = { load = if (it.result.throwable is IllegalStateException) PhotoLoad.Refused else PhotoLoad.Failed },
            )
        }
        if (load == PhotoLoad.Loading || load == PhotoLoad.Loaded) {
            ChatBackgroundScrim(photoDim = photo.dim)
        }
    }
}

/** With [ContentScale.Crop], a photo overflowing by `o` on an axis is offset by `-o × align / 1000` as on iOS, never mirrored for right-to-left. */
fun chatBackgroundPhotoAlignment(alignX: Int, alignY: Int) = chatBackgroundAlignment(
    UnitPoint(alignX.toFloat() / ChatBackground.Photo.MAX_ALIGN, alignY.toFloat() / ChatBackground.Photo.MAX_ALIGN)
)

/** With [ContentScale.Crop], the image's [anchor] lands on the same point of the frame, so it stays on screen. */
fun chatBackgroundAlignment(anchor: UnitPoint) = BiasAbsoluteAlignment(
    horizontalBias = anchor.x * 2 - 1,
    verticalBias = anchor.y * 2 - 1,
)

@PreviewsDayNight
@Composable
internal fun ChatBackgroundCanvasPreview() = ElementPreview {
    val backgrounds = listOf(ChatBackground.None) +
        ChatBackgroundPreset.entries.map(ChatBackground::Preset) +
        listOf(aChatBackgroundPhoto(dim = 0), aChatBackgroundPhoto(dim = ChatBackground.Photo.MAX_DIM))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(4.dp)) {
        backgrounds.chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { background ->
                    ChatBackgroundCanvas(background = background, modifier = Modifier.size(width = 64.dp, height = 128.dp))
                }
            }
        }
    }
}

fun aChatBackgroundPhoto(dim: Int = ChatBackground.Photo.DEFAULT_DIM) = ChatBackground.Photo(
    url = "mxc://gua.global/AbCdEf",
    mimetype = "image/jpeg",
    width = 1536,
    height = 2048,
    size = 412_337,
    blurhash = "LEHV6nWB2yk8pyo0adR*.7kCMdnj",
    dim = dim,
)
