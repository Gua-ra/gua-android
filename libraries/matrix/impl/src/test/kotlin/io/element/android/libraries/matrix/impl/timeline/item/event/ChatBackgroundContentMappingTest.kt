/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.timeline.item.event

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.room.CHAT_BACKGROUND_EVENT_TYPE
import io.element.android.libraries.matrix.api.timeline.item.event.OtherState
import io.element.android.libraries.matrix.api.timeline.item.event.StateContent
import io.element.android.libraries.matrix.api.timeline.item.event.UnknownContent
import org.junit.Test

class ChatBackgroundContentMappingTest {
    @Test
    fun `a chat background state event is mapped with its content`() {
        val content = StateContent("", OtherState.Custom(CHAT_BACKGROUND_EVENT_TYPE))

        val mapped = content.withChatBackgroundContent {
            """{"type":"$CHAT_BACKGROUND_EVENT_TYPE","state_key":"","content":{"v":1,"kind":"preset","preset":"mint"},"origin_server_ts":1}"""
        }

        assertThat(mapped).isEqualTo(StateContent("", OtherState.ChatBackground("""{"v":1,"kind":"preset","preset":"mint"}""")))
    }

    @Test
    fun `a chat background event with unreadable JSON is mapped without content`() {
        val content = StateContent("", OtherState.Custom(CHAT_BACKGROUND_EVENT_TYPE))

        assertThat(content.withChatBackgroundContent { null }).isEqualTo(StateContent("", OtherState.ChatBackground(null)))
        assertThat(content.withChatBackgroundContent { "not json" }).isEqualTo(StateContent("", OtherState.ChatBackground(null)))
    }

    @Test
    fun `other content and chat background events with a non-empty state key are unchanged`() {
        val other = StateContent("", OtherState.Custom("org.example.custom"))
        val withStateKey = StateContent("key", OtherState.Custom(CHAT_BACKGROUND_EVENT_TYPE))

        assertThat(other.withChatBackgroundContent { error("The event JSON must not be read") }).isEqualTo(other)
        assertThat(withStateKey.withChatBackgroundContent { error("The event JSON must not be read") }).isEqualTo(withStateKey)
        assertThat(UnknownContent.withChatBackgroundContent { error("The event JSON must not be read") }).isEqualTo(UnknownContent)
    }
}
