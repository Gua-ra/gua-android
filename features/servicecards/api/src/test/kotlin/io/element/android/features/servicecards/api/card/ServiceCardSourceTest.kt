/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.UserId
import org.junit.Test

class ServiceCardSourceTest {
    @Test
    fun `a source is approved by the entry of its room or by the one of any room`() {
        val source = ServiceCardSource(
            sender = UserId("@craft:example.org"),
            service = checkNotNull(ServiceOrigin.parse("https://craft.example.org")),
            roomId = RoomId("!room:example.org"),
        )
        assertThat(source.approvalEntries()).containsExactly(
            "55ad97f73a742aa90f1a4df8b5a73cb3bdae49792dfcb73b10a8b06520b010a2",
            "82121504a397b462fea622f91b58bd495e8744132b0f7d92a173a90a08af8559",
        ).inOrder()
    }
}
