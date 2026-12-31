/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

/** Applies to cards and to service responses, except payment codes and the texts of the payment sheet. */
object CardTextRules {
    private const val PAYMENT_KEY_MARKER = "br.gov.bcb.pix"
    private const val LONG_NUMBER = 11
    private const val MAX_DETAIL_LINES = 2
    private val UUID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private val DIGIT_TYPES = setOf(Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER).map { it.toInt() }.toSet()
    private val HIDDEN_TYPES = setOf(
        Character.CONTROL,
        Character.FORMAT,
        Character.LINE_SEPARATOR,
        Character.PARAGRAPH_SEPARATOR,
        Character.SURROGATE,
    ).map { it.toInt() }.toSet()

    // Invisible letters and marks: the combining grapheme joiner and the Hangul fillers.
    private val BLANK_CODE_POINTS = setOf(0x034F, 0x115F, 0x1160, 0x3164, 0xFFA0)

    fun isAllowed(text: String): Boolean {
        return !text.contains("://") &&
            !text.contains('@') &&
            !text.contains(PAYMENT_KEY_MARKER, ignoreCase = true) &&
            !UUID.containsMatchIn(text) &&
            !hasLongNumber(text) &&
            text.codePoints().noneMatch(::isHidden)
    }

    /** Checks the lines as one text to find a number that is split across the line break. */
    fun isAllowedDetail(text: String): Boolean {
        val lines = text.split('\n')
        return lines.size <= MAX_DETAIL_LINES && lines.none { it.isBlank() } && isAllowed(lines.joinToString(" "))
    }

    // Only a letter ends a number. Spaces, punctuation, symbols and marks can separate its digits.
    private fun hasLongNumber(text: String): Boolean {
        var digits = 0
        for (codePoint in text.codePoints().toArray()) {
            when {
                Character.getType(codePoint) in DIGIT_TYPES -> digits++
                Character.isAlphabetic(codePoint) -> digits = 0
            }
            if (digits >= LONG_NUMBER) return true
        }
        return false
    }

    private fun isHidden(codePoint: Int): Boolean = Character.getType(codePoint) in HIDDEN_TYPES || codePoint in BLANK_CODE_POINTS
}
