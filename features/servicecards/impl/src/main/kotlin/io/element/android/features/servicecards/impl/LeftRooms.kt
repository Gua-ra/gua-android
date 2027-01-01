/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl

import dev.zacsweers.metro.Inject
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.room.CurrentUserMembership
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import timber.log.Timber
import kotlin.jvm.optionals.getOrNull

@Inject
class LeftRooms(private val matrixClient: MatrixClient) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun follow(roomIds: Flow<Set<RoomId>>): Flow<RoomId> = merge(
        matrixClient.roomMembershipObserver.updates.filter { !it.isUserInRoom }.map { it.roomId },
        roomIds.distinctUntilChanged().flatMapLatest { ids -> ids.map(::followRoom).merge() },
    )

    /** A room unknown to the client is not treated as left because the room list may still be loading. */
    private fun followRoom(roomId: RoomId): Flow<RoomId> = flow {
        emit(matrixClient.getRoomInfo(roomId).getOrNull())
        emitAll(matrixClient.getRoomInfoFlow(roomId).map { it.getOrNull() })
    }
        .catch { error -> Timber.w(error, "Unable to observe a room with a connected service") }
        .filter { info -> info?.currentUserMembership in LEFT }
        .map { roomId }

    private companion object {
        val LEFT = setOf(CurrentUserMembership.LEFT, CurrentUserMembership.BANNED)
    }
}
