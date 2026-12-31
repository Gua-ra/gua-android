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

    fun preload()

    suspend fun set(theme: ChatTheme): Result<Unit>
}
