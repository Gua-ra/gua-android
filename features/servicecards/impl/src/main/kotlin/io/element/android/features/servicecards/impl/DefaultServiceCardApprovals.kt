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

/** The approved list of this build, with the language each entry names. */
data class ServiceCardsConfig(val approvedEntries: Map<String, ServiceLocale?>) {
    companion object {
        private val HASH = Regex("[0-9a-f]{64}")

        /**
         * Reads a comma-separated list of lower-case SHA-256 hashes, each optionally followed by ":" and a language. Anything else is left out.
         * A language the app does not ship still approves, so that the cards keep their connection and follow the app language.
         */
        fun parse(approvals: String): ServiceCardsConfig {
            val entries = mutableMapOf<String, ServiceLocale?>()
            for (entry in approvals.split(',').map { it.trim() }) {
                val hash = entry.substringBefore(':')
                if (!HASH.matches(hash)) continue
                // A repeated hash keeps the first language it names.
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

    /** The entry of the room comes before the one of every room. */
    override fun locale(source: ServiceCardSource): ServiceLocale? = source.approvalEntries().firstNotNullOfOrNull { config.approvedEntries[it] }
}
