/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.test

import androidx.compose.ui.graphics.ImageBitmap
import io.element.android.features.servicecards.api.PaymentAppLauncher
import io.element.android.features.servicecards.api.payment.PaymentTarget
import io.element.android.tests.testutils.lambda.lambdaError

class FakePaymentAppLauncher(
    private val isInstalledResult: (PaymentTarget) -> Boolean = { lambdaError() },
    private val openResult: (PaymentTarget) -> Boolean = { lambdaError() },
    private val openStoreResult: (PaymentTarget) -> Boolean = { lambdaError() },
) : PaymentAppLauncher {
    override fun isInstalled(target: PaymentTarget): Boolean = isInstalledResult(target)

    override fun open(target: PaymentTarget): Boolean = openResult(target)

    override fun openStore(target: PaymentTarget): Boolean = openStoreResult(target)

    override suspend fun icon(target: PaymentTarget): ImageBitmap? = null
}
