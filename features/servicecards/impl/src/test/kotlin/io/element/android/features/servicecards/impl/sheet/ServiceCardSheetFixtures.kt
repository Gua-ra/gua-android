/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.sheet

import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetTarget
import io.element.android.features.servicecards.test.A_CARD_REF
import io.element.android.features.servicecards.test.aServiceCardSource

const val A_PAY_URL = "https://craft.example.org/pottery/pay"
const val A_DETAILS_URL = "https://craft.example.org/pottery"

fun aServiceCardSheetTarget(
    source: ServiceCardSource = aServiceCardSource(),
    ref: String = A_CARD_REF,
    payUrl: String? = A_PAY_URL,
    detailsUrl: String? = A_DETAILS_URL,
) = ServiceCardSheetTarget(
    source = source,
    ref = ref,
    title = "Pottery class",
    payUrl = payUrl,
    detailsUrl = detailsUrl,
)
