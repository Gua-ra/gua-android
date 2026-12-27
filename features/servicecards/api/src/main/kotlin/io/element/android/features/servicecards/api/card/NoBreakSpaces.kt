/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

private val SPACE_THAT_HOLDS = Regex("""(?<=\p{Sc}) (?=\d)|(?<=\d) (?=\p{Sc})| (?=· )""")

/** Keeps a currency sign on the line of its number, and a separating dot from starting a line. The text keeps its length. */
fun String.withNoBreakSpaces(): String = replace(SPACE_THAT_HOLDS, "\u00A0")
