/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.api

import kotlinx.coroutines.flow.StateFlow

interface ChatThemeSetting {
    /** The stock look until the cached or stored default has loaded. A photo kept on this device replaces the stored wallpaper. */
    val theme: StateFlow<ChatTheme>

    val isContentUnderstood: StateFlow<Boolean>

    fun preload()

    fun currentContent(): ChatThemeDefaultContent

    /** Shows the edited default straight away; a failed write puts the stored default back. */
    suspend fun set(edit: ChatThemeEdit): Result<Unit>

    /** Never uploaded or written to account data. Fails until the stored default has been read. */
    suspend fun setLocalPhoto(photo: ChatBackgroundPhotoUpload, dim: Int, alignX: Int, alignY: Int): Result<Unit>
}
