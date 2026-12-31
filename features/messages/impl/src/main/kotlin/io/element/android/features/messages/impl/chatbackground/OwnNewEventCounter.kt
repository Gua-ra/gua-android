/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.chatbackground

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.libraries.matrix.api.core.TransactionId

/** Counts messages sent from this device since [openedAtMillis]. Ignores older local echoes, which belong to an earlier session. */
class OwnNewEventCounter(private val openedAtMillis: Long = System.currentTimeMillis()) {
    var count by mutableIntStateOf(0)
        private set

    private val counted = HashSet<TransactionId>()

    fun onTimelineItems(items: List<TimelineItem>) {
        val sent = items.count { item ->
            item is TimelineItem.Event &&
                item.isMine &&
                item.transactionId != null &&
                item.sentTimeMillis >= openedAtMillis &&
                counted.add(item.transactionId)
        }
        if (sent > 0) count += sent
    }
}
