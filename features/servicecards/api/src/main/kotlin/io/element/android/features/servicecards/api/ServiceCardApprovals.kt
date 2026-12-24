/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api

import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceLocale

/** Says which cards may be drawn. An approval gives no access to a service: that needs a connection. */
interface ServiceCardApprovals {
    /** True when nothing is approved, which turns the feature off. */
    val isEmpty: Boolean

    fun isApproved(source: ServiceCardSource): Boolean

    /** The language of the texts around the cards of an approved [source], or null for the app language. */
    fun locale(source: ServiceCardSource): ServiceLocale? = null
}
