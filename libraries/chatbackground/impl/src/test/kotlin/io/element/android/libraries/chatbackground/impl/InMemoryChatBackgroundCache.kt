/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.impl

import io.element.android.libraries.matrix.api.core.RoomId

class InMemoryChatBackgroundCache(
    initial: Map<RoomId, StoredChatBackground> = emptyMap(),
    var defaultTheme: String? = null,
    var defaultPhoto: LocalDefaultPhoto? = null,
    var defaultPhotoReadError: Exception? = null,
    var defaultPhotoWriteError: Exception? = null,
    var beforeDefaultPhotoWrite: suspend () -> Unit = {},
) : ChatBackgroundCache {
    val entries = LinkedHashMap(initial)

    override suspend fun load(): Map<RoomId, StoredChatBackground> = LinkedHashMap(entries)

    override suspend fun save(roomId: RoomId, stored: StoredChatBackground) {
        entries[roomId] = stored
    }

    override suspend fun loadDefaultTheme(): String? = defaultTheme

    override suspend fun saveDefaultTheme(contentJson: String) {
        defaultTheme = contentJson
    }

    override suspend fun loadDefaultPhoto(): Result<LocalDefaultPhoto?> {
        defaultPhotoReadError?.let { return Result.failure(it) }
        return Result.success(defaultPhoto)
    }

    override suspend fun saveDefaultPhoto(photo: LocalDefaultPhoto): Result<Unit> {
        beforeDefaultPhotoWrite()
        defaultPhotoWriteError?.let { return Result.failure(it) }
        defaultPhoto = photo
        return Result.success(Unit)
    }

    override suspend fun forgetDefaultPhoto(fileName: String) {
        if (defaultPhotoWriteError == null && defaultPhoto?.fileName == fileName) defaultPhoto = null
    }
}
