/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.sheet

import io.element.android.features.servicecards.api.sheet.ConnectReason
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetTarget

interface ServiceCardSheetNavigator {
    fun askToConnect(target: ServiceCardSheetTarget, reason: ConnectReason)

    fun showPayment(target: ServiceCardSheetTarget)

    fun openConnectPage(url: String)

    /** Closes the sheet and opens [url] if it is not null. */
    fun leaveTo(url: String?)

    fun sendReceipt()

    fun close()
}
