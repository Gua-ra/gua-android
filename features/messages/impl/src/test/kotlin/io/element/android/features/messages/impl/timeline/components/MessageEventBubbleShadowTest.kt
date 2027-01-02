/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components

import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import io.element.android.features.messages.impl.timeline.model.bubble.aBubbleState
import io.element.android.libraries.designsystem.chatbackground.IncomingBubbleStyle
import org.junit.Test

class MessageEventBubbleShadowTest {
    private val overLightWallpaper = IncomingBubbleStyle(color = Color.White, hasShadow = true)

    @Test
    fun `an incoming bubble over a light wallpaper casts the shadow`() {
        assertThat(aBubbleState(isMine = false).castsIncomingShadow(overLightWallpaper)).isTrue()
    }

    @Test
    fun `an incoming sticker casts no shadow`() {
        assertThat(aBubbleState(isMine = false, displayBackground = false).castsIncomingShadow(overLightWallpaper)).isFalse()
    }

    @Test
    fun `an outgoing bubble casts no shadow`() {
        assertThat(aBubbleState(isMine = true).castsIncomingShadow(overLightWallpaper)).isFalse()
    }

    @Test
    fun `an incoming bubble without a light wallpaper casts no shadow`() {
        assertThat(aBubbleState(isMine = false).castsIncomingShadow(overLightWallpaper.copy(hasShadow = false))).isFalse()
    }
}
