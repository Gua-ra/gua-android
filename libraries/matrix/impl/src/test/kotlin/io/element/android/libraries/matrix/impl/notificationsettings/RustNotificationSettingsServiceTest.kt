/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.notificationsettings

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.room.RoomNotificationMode
import io.element.android.libraries.matrix.impl.fixtures.fakes.FakeFfiClient
import io.element.android.libraries.matrix.impl.fixtures.fakes.FakeFfiNotificationSettings
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.matrix.rustcomponents.sdk.Action
import org.matrix.rustcomponents.sdk.ComparisonOperator
import org.matrix.rustcomponents.sdk.NotificationSettings
import org.matrix.rustcomponents.sdk.PushCondition
import org.matrix.rustcomponents.sdk.RuleKind
import org.matrix.rustcomponents.sdk.Tweak

class RustNotificationSettingsServiceTest {
    @Test
    fun test() = runTest {
        val sut = createRustNotificationSettingsService()
        val result = sut.getRoomNotificationSettings(
            roomId = A_ROOM_ID,
            isEncrypted = true,
            isOneToOne = true,
        ).getOrNull()!!
        assertThat(result.mode).isEqualTo(RoomNotificationMode.ALL_MESSAGES)
        assertThat(result.isDefault).isTrue()
    }

    @Test
    fun `an event type rule uses the default message actions when notifying and no actions otherwise`() = runTest {
        val setCustomPushRule = lambdaRecorder<String, RuleKind, List<Action>, List<PushCondition>, Unit> { _, _, _, _ -> }
        val sut = createRustNotificationSettingsService(FakeFfiNotificationSettings(setCustomPushRuleResult = setCustomPushRule))

        sut.setEventTypePushRule("one_to_one", "m.sticker", isOneToOne = true, isNotifying = true).getOrThrow()
        sut.setEventTypePushRule("group", "m.sticker", isOneToOne = false, isNotifying = false).getOrThrow()

        val isSticker = PushCondition.EventMatch("type", "m.sticker")
        setCustomPushRule.assertions().isCalledExactly(2).withSequence(
            listOf(
                value("one_to_one"),
                value(RuleKind.Underride),
                value(listOf(Action.Notify, Action.SetTweak(Tweak.Sound("default")))),
                value(listOf(isSticker, PushCondition.RoomMemberCount(ComparisonOperator.EQ, 2uL))),
            ),
            listOf(
                value("group"),
                value(RuleKind.Underride),
                value(emptyList<Action>()),
                value(listOf(isSticker, PushCondition.RoomMemberCount(ComparisonOperator.GT, 2uL))),
            ),
        )
    }

    private fun TestScope.createRustNotificationSettingsService(
        notificationSettings: NotificationSettings = FakeFfiNotificationSettings(),
    ) = RustNotificationSettingsService(
        client = FakeFfiClient(
            notificationSettings = notificationSettings,
        ),
        sessionCoroutineScope = this,
        dispatchers = testCoroutineDispatchers(),
    )
}
