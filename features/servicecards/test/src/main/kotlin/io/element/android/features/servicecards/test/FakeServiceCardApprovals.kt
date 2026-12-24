/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.test

import io.element.android.features.servicecards.api.ServiceCardApprovals
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceLocale

class FakeServiceCardApprovals(vararg approved: ServiceCardSource) : ServiceCardApprovals {
    var approved: Set<ServiceCardSource> = approved.toSet()

    override val isEmpty: Boolean get() = approved.isEmpty()

    /** The language each source's approval names. */
    var locales: Map<ServiceCardSource, ServiceLocale> = emptyMap()

    override fun isApproved(source: ServiceCardSource): Boolean = source in approved

    override fun locale(source: ServiceCardSource): ServiceLocale? = locales[source]
}
