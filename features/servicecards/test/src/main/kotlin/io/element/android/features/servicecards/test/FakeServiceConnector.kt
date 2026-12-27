/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.test

import android.content.Intent
import io.element.android.features.servicecards.api.ServiceConnectState
import io.element.android.features.servicecards.api.ServiceConnector
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.tests.testutils.lambda.lambdaError
import kotlinx.coroutines.flow.MutableStateFlow

class FakeServiceConnector(
    private val startResult: (SessionId, ServiceCardSource) -> String? = { _, _ -> lambdaError() },
    private val handleReturnResult: (Intent) -> Boolean = { false },
) : ServiceConnector {
    override val state = MutableStateFlow<ServiceConnectState>(ServiceConnectState.Idle)

    override fun start(sessionId: SessionId, source: ServiceCardSource): String? = startResult(sessionId, source)

    override fun handleReturn(intent: Intent): Boolean = handleReturnResult(intent)

    override fun reset() {
        state.value = ServiceConnectState.Idle
    }
}
