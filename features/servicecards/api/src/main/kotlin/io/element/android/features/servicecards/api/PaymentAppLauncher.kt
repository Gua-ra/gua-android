/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api

import androidx.compose.ui.graphics.ImageBitmap
import io.element.android.features.servicecards.api.payment.PaymentTarget

/** Opens payment apps by package name only. What is installed is never logged nor sent. */
interface PaymentAppLauncher {
    fun isInstalled(target: PaymentTarget): Boolean

    /** Opens the first installed package of [target] on its start screen, and returns whether an app opened. */
    fun open(target: PaymentTarget): Boolean

    /** Opens the store page of [target], and returns whether a store opened. Only for a tap on the store button. */
    fun openStore(target: PaymentTarget): Boolean

    /** The icon this phone shows for the first installed package of [target], or null. */
    suspend fun icon(target: PaymentTarget): ImageBitmap?
}
