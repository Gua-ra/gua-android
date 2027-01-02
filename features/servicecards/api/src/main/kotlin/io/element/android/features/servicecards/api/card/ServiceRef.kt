/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

object ServiceRef {
    private val GRAMMAR = Regex("[A-Za-z0-9._-]{1,64}")
    private val PATH_STEPS = setOf(".", "..")

    /** A ref is used as a single URL path segment. "." and ".." would be resolved as relative segments. */
    fun isValid(ref: String): Boolean = GRAMMAR.matches(ref) && ref !in PATH_STEPS && CardTextRules.isAllowed(ref)
}
