/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.eventformatter.impl

import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.eventformatter.impl.mode.RenderingMode
import io.element.android.libraries.matrix.api.timeline.item.event.OtherState
import io.element.android.libraries.matrix.api.timeline.item.event.StateContent
import io.element.android.services.toolbox.impl.strings.AndroidStringProvider
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.annotation.Config

@Config(qualifiers = "en")
class StateContentFormatterChatBackgroundTest : RobolectricTest() {
    private val formatter = StateContentFormatter(AndroidStringProvider(InstrumentationRegistry.getInstrumentation().targetContext.resources))

    private fun format(content: OtherState, senderIsYou: Boolean, renderingMode: RenderingMode = RenderingMode.Timeline) =
        formatter.format(StateContent("", content), senderDisambiguatedDisplayName = "Alice", senderIsYou = senderIsYou, renderingMode = renderingMode)

    @Test
    fun `attributes a theme change to the sender`() {
        val changed = OtherState.ChatBackground("""{"v":1,"kind":"preset","preset":"mint"}""")

        assertThat(format(changed, senderIsYou = true)).isEqualTo("You changed the chat theme")
        assertThat(format(changed, senderIsYou = false)).isEqualTo("Alice changed the chat theme")
    }

    @Test
    fun `treats a bubble colour without a wallpaper as a change`() {
        assertThat(format(OtherState.ChatBackground("""{"bubble":"blue","kind":"none","v":1}"""), senderIsYou = false))
            .isEqualTo("Alice changed the chat theme")
    }

    @Test
    fun `treats empty content as a removal`() {
        val removed = OtherState.ChatBackground("{ }")

        assertThat(format(removed, senderIsYou = true)).isEqualTo("You removed the chat theme")
        assertThat(format(removed, senderIsYou = false)).isEqualTo("Alice removed the chat theme")
    }

    @Test
    fun `treats unavailable content as a change`() {
        assertThat(format(OtherState.ChatBackground(null), senderIsYou = false)).isEqualTo("Alice changed the chat theme")
    }

    @Test
    fun `does not show the notice in the room list`() {
        assertThat(format(OtherState.ChatBackground("{}"), senderIsYou = false, renderingMode = RenderingMode.RoomList)).isNull()
    }

    @Test
    fun `does not show other custom state events`() {
        assertThat(format(OtherState.Custom("org.example.custom"), senderIsYou = false)).isNull()
        assertThat(format(OtherState.Custom("org.example.custom"), senderIsYou = false, renderingMode = RenderingMode.RoomList)).isNull()
    }
}
