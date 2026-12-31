/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

private val SPACE_THAT_HOLDS = Regex("""(?<=\p{Sc}) (?=\d)|(?<=\d) (?=\p{Sc})| (?=· )""")

/** Prevents line breaks between a currency symbol and its amount, and before a middle dot. */
fun String.withNoBreakSpaces(): String = replace(SPACE_THAT_HOLDS, "\u00A0")
