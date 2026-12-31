/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api

import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceLocale

/** Allowlist of service card sources. Approval does not grant access to the service's data, which also requires a connection. */
interface ServiceCardApprovals {
    /** An empty allowlist disables service cards. */
    val isEmpty: Boolean

    fun isApproved(source: ServiceCardSource): Boolean

    /** The approved service locale, or null for the app language. */
    fun locale(source: ServiceCardSource): ServiceLocale? = null
}
