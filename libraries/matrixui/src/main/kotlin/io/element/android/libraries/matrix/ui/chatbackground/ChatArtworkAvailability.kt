/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatTheme
import io.element.android.libraries.core.extensions.runCatchingExceptions
import timber.log.Timber

private val RESTRICTED: Set<ChatArtwork> = ChatArtwork.entries.filter { it.isRestricted }.toSet()

fun unavailableArtworks(assetNames: Collection<String>): Set<ChatArtwork> =
    RESTRICTED.filterTo(mutableSetOf()) { it.lightFile !in assetNames }

/** Overrides the detected availability in tests. */
val LocalUnavailableArtworks = staticCompositionLocalOf<Set<ChatArtwork>?> { null }

/** Previews and screenshots must not contain restricted artwork. */
@Composable
fun rememberUnavailableArtworks(): Set<ChatArtwork> {
    LocalUnavailableArtworks.current?.let { return it }
    if (LocalInspectionMode.current) return RESTRICTED
    val context = LocalContext.current
    return remember(context) { UnavailableArtworks.get(context) }
}

fun ChatBackground.resolved(unavailable: Set<ChatArtwork>): ChatBackground =
    if (this is ChatBackground.Art && artwork in unavailable) ChatBackground.Preset(artwork.fallbackPreset) else this

fun ChatTheme.resolved(unavailable: Set<ChatArtwork>): ChatTheme = copy(background = background.resolved(unavailable))

private object UnavailableArtworks {
    @Volatile
    private var cached: Set<ChatArtwork>? = null

    fun get(context: Context): Set<ChatArtwork> = cached
        ?: runCatchingExceptions { context.assets.list(ChatArtwork.ASSETS_FOLDER).orEmpty().toList() }
            .onFailure { Timber.w(it, "Could not list the wallpapers") }
            .map { names -> unavailableArtworks(names).also { cached = it } }
            .getOrDefault(RESTRICTED)
}
