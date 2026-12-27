/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.test

import io.element.android.features.expressions.api.gif.GifsOnScreen
import io.element.android.features.expressions.api.gif.SeenGif
import io.element.android.features.expressions.api.gif.SeenGifs
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.tests.testutils.lambda.lambdaError

class FakeSeenGifs(
    private val updateResult: (RoomId, List<SeenGif>) -> Unit = { _, _ -> lambdaError() },
) : SeenGifs {
    val openedChats = mutableListOf<RoomId>()

    override fun openChat(roomId: RoomId): GifsOnScreen {
        openedChats += roomId
        return object : GifsOnScreen {
            override suspend fun update(gifs: List<SeenGif>) = updateResult(roomId, gifs)
        }
    }
}
