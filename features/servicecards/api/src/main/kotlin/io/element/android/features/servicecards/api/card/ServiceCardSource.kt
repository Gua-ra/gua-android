/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.UserId
import java.security.MessageDigest

/** Who a card comes from. An approval covers these three together, never one of them alone. */
data class ServiceCardSource(
    val sender: UserId,
    val service: ServiceOrigin,
    val roomId: RoomId,
)

private const val ANY_ROOM = "*"
private const val HEX_DIGITS = "0123456789abcdef"

/** The two entries that approve this source: the one for its room and the one for any room. */
fun ServiceCardSource.approvalEntries(): List<String> = listOf(roomId.value, ANY_ROOM).map { room ->
    MessageDigest.getInstance("SHA-256")
        .digest("${sender.value}\n${service.value}\n$room".toByteArray())
        .joinToString("") { byte -> "${HEX_DIGITS[byte.toInt() shr 4 and 0xF]}${HEX_DIGITS[byte.toInt() and 0xF]}" }
}
