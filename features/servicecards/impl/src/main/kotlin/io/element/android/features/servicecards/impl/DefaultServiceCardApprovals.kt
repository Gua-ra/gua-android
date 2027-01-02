/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.servicecards.api.ServiceCardApprovals
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.card.approvalEntries

data class ServiceCardsConfig(val approvedEntries: Map<String, ServiceLocale?>) {
    companion object {
        private val HASH = Regex("[0-9a-f]{64}")

        /**
         * Format: comma-separated lower-case SHA-256 hashes, each with an optional `:language` suffix. Invalid hashes are skipped, and an
         * unsupported language falls back to the app language.
         */
        fun parse(approvals: String): ServiceCardsConfig {
            val entries = mutableMapOf<String, ServiceLocale?>()
            for (entry in approvals.split(',').map { it.trim() }) {
                val hash = entry.substringBefore(':')
                if (!HASH.matches(hash)) continue
                entries[hash] = entries[hash] ?: ServiceLocale.parse(entry.substringAfter(':', missingDelimiterValue = ""))
            }
            return ServiceCardsConfig(entries)
        }
    }
}

@ContributesBinding(AppScope::class)
class DefaultServiceCardApprovals(private val config: ServiceCardsConfig) : ServiceCardApprovals {
    override val isEmpty: Boolean get() = config.approvedEntries.isEmpty()

    override fun isApproved(source: ServiceCardSource): Boolean = !isEmpty && source.approvalEntries().any { it in config.approvedEntries }

    /** Prefers the locale of a room-specific entry and falls back to that of the wildcard entry. */
    override fun locale(source: ServiceCardSource): ServiceLocale? = source.approvalEntries().firstNotNullOfOrNull { config.approvedEntries[it] }
}
