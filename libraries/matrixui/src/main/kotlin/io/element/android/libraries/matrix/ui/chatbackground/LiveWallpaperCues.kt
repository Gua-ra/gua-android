/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver

/** Each increment of [sendCount] triggers the send effect. */
@Immutable
data class LiveWallpaperCues(
    val isCovered: Boolean = false,
    val sendCount: Int = 0,
)

/** True while an overlay hides a screen that remains resumed. */
val LocalLiveWallpaperHidden = compositionLocalOf { false }

/** For tests only; accessibility services ignore custom keys. */
val LiveWallpaperCuesKey = SemanticsPropertyKey<LiveWallpaperCues>("LiveWallpaperCues")

internal var SemanticsPropertyReceiver.liveWallpaperCues by LiveWallpaperCuesKey
