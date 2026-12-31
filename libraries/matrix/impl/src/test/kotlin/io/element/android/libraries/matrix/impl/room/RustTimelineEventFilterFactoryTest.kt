/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.room

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.room.StateEventType
import io.element.android.libraries.matrix.api.room.join.JoinRule
import org.junit.Test
import uniffi.matrix_sdk_ui.MembershipChangeFilter
import uniffi.matrix_sdk_ui.TimelineEventCondition
import uniffi.matrix_sdk_ui.TimelineEventFilter
import uniffi.ruma_events.TimelineEventType

class RustTimelineEventFilterFactoryTest {
    private val factory = RustTimelineEventFilterFactory()

    @Test
    fun `the filter does not exclude custom state events`() {
        val filter = factory.create(joinRule = JoinRule.Invite, isEncrypted = true, excludedStateTypes = emptyList())

        assertThat(filter).isEqualTo(TimelineEventFilter.Exclude(emptyList()))
    }

    @Test
    fun `the filter excludes the given state types and, in public unencrypted rooms, membership and profile changes`() {
        val filter = factory.create(joinRule = JoinRule.Public, isEncrypted = false, excludedStateTypes = listOf(StateEventType.RoomTopic))

        // TimelineEventType.equals requires the native library. Compare by identity instead.
        val conditions = (filter as TimelineEventFilter.Exclude).v1
        assertThat((conditions.first() as TimelineEventCondition.EventType).v1).isSameInstanceAs(TimelineEventType.RoomTopic)
        assertThat(conditions.drop(1)).containsExactly(
            TimelineEventCondition.MembershipChange(MembershipChangeFilter.JOIN),
            TimelineEventCondition.MembershipChange(MembershipChangeFilter.LEAVE),
            TimelineEventCondition.ProfileChange,
        ).inOrder()
    }
}
