/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.sheet

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceLocale

@Stable
interface ServiceCardSheetState {
    val eventSink: (ServiceCardSheetEvent) -> Unit
}

interface ServiceCardSheetEvent {
    data class AskToConnect(val target: ServiceCardSheetTarget, val reason: ConnectReason) : ServiceCardSheetEvent

    data class Pay(val target: ServiceCardSheetTarget) : ServiceCardSheetEvent
}

enum class ConnectReason { SeeCurrentValues, Pay }

@Immutable
data class ServiceCardSheetTarget(
    val source: ServiceCardSource,
    val ref: String,
    val title: String,
    val payUrl: String?,
    val detailsUrl: String?,
    val locale: ServiceLocale? = null,
    val senderDisplayName: String? = null,
)

/** Null on screens that do not host the service card sheet. The pay button then opens its URL. */
val LocalServiceCardSheetSink = compositionLocalOf<((ServiceCardSheetEvent) -> Unit)?> { null }
