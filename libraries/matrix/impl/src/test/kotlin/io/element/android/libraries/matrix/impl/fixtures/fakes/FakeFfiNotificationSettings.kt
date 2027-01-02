/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.fixtures.fakes

import io.element.android.libraries.matrix.impl.fixtures.factories.aRustRoomNotificationSettings
import io.element.android.tests.testutils.lambda.lambdaError
import org.matrix.rustcomponents.sdk.Action
import org.matrix.rustcomponents.sdk.NoHandle
import org.matrix.rustcomponents.sdk.NotificationSettings
import org.matrix.rustcomponents.sdk.NotificationSettingsDelegate
import org.matrix.rustcomponents.sdk.PushCondition
import org.matrix.rustcomponents.sdk.RoomNotificationSettings
import org.matrix.rustcomponents.sdk.RuleKind

class FakeFfiNotificationSettings(
    private val roomNotificationSettings: RoomNotificationSettings = aRustRoomNotificationSettings(),
    private val setCustomPushRuleResult: (String, RuleKind, List<Action>, List<PushCondition>) -> Unit = { _, _, _, _ -> lambdaError() },
) : NotificationSettings(NoHandle) {
    private var delegate: NotificationSettingsDelegate? = null

    override fun setDelegate(delegate: NotificationSettingsDelegate?) {
        this.delegate = delegate
    }

    override suspend fun getRoomNotificationSettings(
        roomId: String,
        isEncrypted: Boolean,
        isOneToOne: Boolean,
    ): RoomNotificationSettings = roomNotificationSettings

    override suspend fun setCustomPushRule(
        ruleId: String,
        ruleKind: RuleKind,
        actions: List<Action>,
        conditions: List<PushCondition>,
    ) = setCustomPushRuleResult(ruleId, ruleKind, actions, conditions)
}
