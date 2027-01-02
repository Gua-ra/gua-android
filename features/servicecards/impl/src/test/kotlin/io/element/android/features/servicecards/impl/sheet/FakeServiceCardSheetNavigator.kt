/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.sheet

import io.element.android.features.servicecards.api.sheet.ConnectReason
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetTarget

class FakeServiceCardSheetNavigator : ServiceCardSheetNavigator {
    val steps = mutableListOf<Step>()

    override fun askToConnect(target: ServiceCardSheetTarget, reason: ConnectReason) = add(Step.AskToConnect(target, reason))

    override fun showPayment(target: ServiceCardSheetTarget) = add(Step.ShowPayment(target))

    override fun openConnectPage(url: String) = add(Step.OpenConnectPage(url))

    override fun leaveTo(url: String?) = add(Step.LeaveTo(url))

    override fun sendReceipt() = add(Step.SendReceipt)

    override fun close() = add(Step.Close)

    private fun add(step: Step) {
        steps += step
    }

    sealed interface Step {
        data class AskToConnect(val target: ServiceCardSheetTarget, val reason: ConnectReason) : Step

        data class ShowPayment(val target: ServiceCardSheetTarget) : Step

        data class OpenConnectPage(val url: String) : Step

        data class LeaveTo(val url: String?) : Step

        data object SendReceipt : Step

        data object Close : Step
    }
}
