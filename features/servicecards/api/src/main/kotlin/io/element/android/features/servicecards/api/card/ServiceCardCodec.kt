/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

import io.element.android.features.servicecards.api.json.InvalidFieldException
import io.element.android.features.servicecards.api.json.StrictFields
import io.element.android.features.servicecards.api.json.isNestedDeeperThan
import io.element.android.features.servicecards.api.json.readStrictly
import kotlinx.collections.immutable.toImmutableList
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.time.Duration.Companion.seconds

/** Reads cards. One field that breaks a rule refuses the whole card. */
object ServiceCardCodec {
    const val CONTENT_KEY = "global.gua.card"

    internal const val MAX_TITLE = 60
    internal const val MAX_LABEL = 40
    internal const val MAX_AMOUNT = 24
    internal const val MAX_TEXT = 120
    private const val VERSION = 1L
    private const val MAX_BYTES = 8192
    private const val MAX_LEVELS = 8
    private const val MAX_ROWS = 6
    private const val MAX_REFRESH_SECONDS = 86_400L

    /** Reads the card of an event. What depends on the rest of the message is for the caller to check. */
    fun decodeCard(card: JsonElement?): ServiceCard? {
        if (card !is JsonObject || card.isNestedDeeperThan(MAX_LEVELS) || card.toString().toByteArray().size > MAX_BYTES) return null
        return card.readStrictly {
            whole("v", VERSION..VERSION)
            ServiceCard(
                service = ServiceOrigin.parse(string("service")) ?: throw InvalidFieldException("service"),
                ref = optionalRef("ref"),
                replaces = when (string("replaces")) {
                    "body" -> CardReplaces.Body
                    "quote" -> CardReplaces.Quote
                    else -> throw InvalidFieldException("replaces")
                },
                eyebrow = optionalFields("eyebrow")?.run { CardEyebrow(icon = icon(), text = text("text", MAX_TEXT)) },
                content = content(),
                payUrl = optionalString("pay"),
            )
        }
    }

    /** Reads the service's answer for a card. */
    fun decodeLiveCard(answer: JsonObject): LiveCard? = answer.readStrictly {
        whole("v", VERSION..VERSION)
        LiveCard(
            asOf = whole("as_of", 1..Long.MAX_VALUE),
            refreshAfter = whole("refresh_after", 0..MAX_REFRESH_SECONDS).seconds,
            payMode = when (string("pay")) {
                "sheet" -> PayMode.Sheet
                "portal" -> PayMode.Portal
                "none" -> PayMode.None
                else -> throw InvalidFieldException("pay")
            },
            content = content(),
        )
    }

    private fun StrictFields.content() = CardContent(
        title = text("title", MAX_TITLE),
        caption = optionalText("caption", MAX_TEXT),
        value = optionalFields("value")?.run {
            CardValue(
                label = text("label", MAX_LABEL),
                prefix = optionalText("prefix", MAX_TEXT),
                text = text("text", MAX_AMOUNT),
                detail = optionalText("detail", MAX_TEXT),
            )
        },
        status = optionalFields("status")?.run {
            CardStatus(tone = tone(string("tone")), text = text("text", MAX_TEXT), icon = icon())
        },
        progress = optionalWhole("progress", 0L..99L)?.toInt(),
        progressText = optionalText("progress_text", MAX_TEXT),
        rows = fieldsList("rows", MAX_ROWS).map { row -> row.toRow() }.toImmutableList(),
        note = optionalText("note", MAX_TEXT),
    )

    private fun StrictFields.toRow() = CardRow(
        label = text("label", MAX_LABEL),
        text = text("text", MAX_AMOUNT),
        detail = optionalText("detail", MAX_TEXT, CardTextRules::isAllowedDetail),
        tone = tone(optionalString("tone")),
        isSeparated = optionalFlag("separated") ?: false,
    )

    private fun tone(name: String?): CardTone = when (name) {
        "attention" -> CardTone.Attention
        "progress" -> CardTone.Progress
        "positive" -> CardTone.Positive
        else -> CardTone.Neutral
    }

    internal fun StrictFields.icon(): CardIcon? = when (optionalString("icon")) {
        "bell" -> CardIcon.Bell
        "receipt" -> CardIcon.Receipt
        "check" -> CardIcon.Check
        "info" -> CardIcon.Info
        else -> null
    }
}
