/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.api

import kotlinx.coroutines.flow.StateFlow

interface ChatThemeSetting {
    val theme: StateFlow<ChatTheme>

    val isContentUnderstood: StateFlow<Boolean>

    fun preload()

    fun currentContent(): ChatThemeDefaultContent

    suspend fun set(edit: ChatThemeEdit): Result<Unit>

    /** The photo must not be uploaded or written to account data. Fails until the stored default has been read. */
    suspend fun setLocalPhoto(photo: ChatBackgroundPhotoUpload, dim: Int, alignX: Int, alignY: Int): Result<Unit>
}
