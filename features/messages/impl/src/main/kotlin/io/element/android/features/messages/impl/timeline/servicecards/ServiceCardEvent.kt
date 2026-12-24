/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.servicecards

import io.element.android.features.messages.impl.timeline.actions.MessageAction
import io.element.android.features.servicecards.api.card.ServiceCard
import io.element.android.features.servicecards.api.card.ServiceCardCodec
import io.element.android.features.servicecards.api.card.withNoBreakSpaces
import io.element.android.features.servicecards.api.json.parseJsonObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup

/** An event that carries a card. The card alone is valid; [isConsistentWith] checks it against the rest of its message. */
internal class ServiceCardEvent private constructor(
    private val content: JsonObject,
    val card: ServiceCard,
) {
    /** [body] and [buttons] are the ones of the displayed message. */
    fun isConsistentWith(body: String, buttons: List<MessageAction>): Boolean {
        val amounts = listOfNotNull(card.content.value?.text) + card.content.rows.map { it.text }
        val shownBody = body.withNoBreakSpaces()
        return amounts.all { it in shownBody } &&
            buttons.all { card.service.owns(it.url) } &&
            (card.payUrl == null || buttons.any { it.url == card.payUrl }) &&
            links().all { card.service.owns(it) || USER_MENTION.matches(it) }
    }

    /** Every link of the message, one at a time: the ones of its HTML and the addresses written out in either text. */
    private fun links(): Sequence<String> {
        val html = content.string("formatted_body")?.takeIf { content.string("format") == HTML_FORMAT }?.let { Jsoup.parseBodyFragment(it).body() }
        val hrefs = html?.select("[href]")?.asSequence()?.map { it.attr("href") }.orEmpty()
        return hrefs + writtenAddresses(content.string("body").orEmpty()) + writtenAddresses(html?.wholeText().orEmpty())
    }

    /**
     * An address that follows another one without a space is part of the first one and is also returned by itself.
     * All of them together can be far longer than [text].
     */
    private fun writtenAddresses(text: String): Sequence<String> = sequence {
        var separator = text.indexOf(SCHEME_SEPARATOR)
        while (separator >= 0) {
            var start = separator
            while (start > 0 && text[start - 1] in SCHEME_CHARACTERS) start--
            var end = separator + SCHEME_SEPARATOR.length
            while (end < text.length && !text[end].isWhitespace()) end++
            yield(text.substring(start, end).trimEnd(*CLOSING_PUNCTUATION))
            separator = text.indexOf(SCHEME_SEPARATOR, startIndex = separator + SCHEME_SEPARATOR.length)
        }
    }

    companion object {
        private const val HTML_FORMAT = "org.matrix.custom.html"
        private const val SCHEME_SEPARATOR = "://"
        private val SCHEME_CHARACTERS = (('a'..'z') + ('A'..'Z') + ('0'..'9') + listOf('+', '-', '.')).toSet()
        private val CLOSING_PUNCTUATION = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '>', '"', '\'')
        private val USER_MENTION = Regex("""https://matrix\.to/#/(?:@|%40)[^/?#\s]+""")

        fun parse(eventJson: String): ServiceCardEvent? {
            if (ServiceCardCodec.CONTENT_KEY !in eventJson) return null
            val content = displayedContent(eventJson)?.takeIf { it.string("msgtype") == "m.text" } ?: return null
            return ServiceCardCodec.decodeCard(content[ServiceCardCodec.CONTENT_KEY])?.let { card -> ServiceCardEvent(content, card) }
        }

        private fun displayedContent(eventJson: String): JsonObject? {
            val content = parseJsonObject(eventJson)?.get("content") as? JsonObject ?: return null
            val isReplacement = (content["m.relates_to"] as? JsonObject)?.string("rel_type") == "m.replace"
            // An edit is displayed from m.new_content, so its card is read from there too.
            return if (isReplacement) content["m.new_content"] as? JsonObject else content
        }

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}
