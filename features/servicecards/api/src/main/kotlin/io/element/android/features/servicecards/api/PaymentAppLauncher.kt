/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api

import androidx.compose.ui.graphics.ImageBitmap
import io.element.android.features.servicecards.api.payment.PaymentTarget

/** The set of installed payment apps is private user information and must not be logged or transmitted. */
interface PaymentAppLauncher {
    fun isInstalled(target: PaymentTarget): Boolean

    fun open(target: PaymentTarget): Boolean

    /** Call only in response to a tap on the store button. */
    fun openStore(target: PaymentTarget): Boolean

    suspend fun icon(target: PaymentTarget): ImageBitmap?
}
