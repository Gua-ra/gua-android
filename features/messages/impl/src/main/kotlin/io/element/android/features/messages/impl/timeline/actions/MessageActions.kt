/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.actions

import io.element.android.features.messages.impl.timeline.model.event.TimelineItemEventContent
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemNoticeContent
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextBasedContent
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextContent
import io.element.android.features.servicecards.api.json.parseJsonObject
import io.element.android.libraries.matrix.api.timeline.item.event.FormattedBody
import io.element.android.libraries.matrix.api.timeline.item.event.LatestJsonProvider
import io.element.android.libraries.matrix.api.timeline.item.event.MessageFormat
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

data class MessageAction(
    val label: String,
    val url: String,
)

/** [sourceDocument] is the document before the fallback link was removed, or null when no link was removed. */
data class ExtractedMessageActions(
    val actions: ImmutableList<MessageAction> = persistentListOf(),
    val sourceDocument: Document? = null,
)

object MessageActions {
    private const val CONTENT_KEY = "global.gua.actions"
    private const val HTML_FORMAT = "org.matrix.custom.html"
    private const val OPEN_URL_TYPE = "open_url"
    private const val MAX_ACTIONS = 3
    private const val MAX_LABEL_LENGTH = 40
    private const val MAX_FORMATTED_BODY_LENGTH = 4096
    private const val MAX_START_TAGS = 200
    private const val MAX_OPEN_ELEMENTS = 20
    private const val MAX_OPEN_WITH_SAME_NAME = 3
    private const val HTML_SPACE = "\t\n\u000C\r "
    private const val HREF = "href="
    private val ALLOWED_CONTROLS = setOf('\t'.code, '\n'.code, '\u000C'.code, '\r'.code)
    private val MESSAGE_TYPES = setOf("m.text", "m.notice")

    private val ELEMENT_NAMES = setOf(
        "a",
        "b",
        "blockquote",
        "code",
        "del",
        "div",
        "em",
        "h1",
        "h2",
        "h3",
        "h4",
        "h5",
        "h6",
        "i",
        "li",
        "ol",
        "p",
        "s",
        "span",
        "strong",
        "sub",
        "sup",
        "u",
        "ul",
    )
    private val HEADINGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")
    private val NOT_IN_PARAGRAPH = HEADINGS + setOf("blockquote", "div", "li", "ol", "p", "ul")
    private val LIST_PARENTS = setOf("ul", "ol")
    private val BREAK_TAG_ENDS = listOf(">", "/>", " />")
    private val NAMED_REFERENCES = listOf("&amp;", "&lt;", "&gt;", "&quot;", "&apos;", "&nbsp;")
    private val SURROGATES = Char.MIN_SURROGATE.code..Char.MAX_SURROGATE.code

    /** Removes the fallback link from [document] in place. Call this before deriving the displayed text from [document]. */
    fun extract(formatted: FormattedBody?, document: Document?, latestJsonProvider: LatestJsonProvider?): ExtractedMessageActions {
        // Validation requires the original formatted_body, which is only available in the event JSON.
        if (formatted?.format != MessageFormat.HTML || latestJsonProvider == null) return ExtractedMessageActions()
        val parsed = fromEventJson(latestJsonProvider())
        val sourceDocument = parsed.fallback?.let { fallback -> document?.let { hideFallbackLink(it, fallback) } }
        return ExtractedMessageActions(actions = parsed.actions, sourceDocument = sourceDocument)
    }

    private fun fromEventJson(eventJson: String?): ParsedActions {
        if (eventJson == null) return ParsedActions()
        val content = parseJsonObject(eventJson)?.get("content") as? JsonObject
        return content?.let(::fromContent) ?: ParsedActions()
    }

    private fun fromContent(content: JsonObject): ParsedActions {
        val displayed = (if (content.isReplacement()) content["m.new_content"] else content) as? JsonObject
        val formattedBody = displayed
            ?.takeIf { it.string("msgtype") in MESSAGE_TYPES && it.string("format") == HTML_FORMAT }
            ?.string("formatted_body")
            ?.takeIf(::isStrictForm)
        val candidates = (displayed?.get(CONTENT_KEY) as? JsonArray).orEmpty().take(MAX_ACTIONS).mapNotNull { it.toAction() }
        if (formattedBody == null || candidates.isEmpty()) return ParsedActions()
        // jsoup does not perform the newline normalisation that the WHATWG HTML specification requires.
        val sentHtml = formattedBody.replace("\r\n", "\n").replace('\r', '\n')
        // HTML in the strict form parses to the same tree in every HTML parser.
        val sentBody = Jsoup.parseBodyFragment(sentHtml).body()
        val hrefs = sentBody.select("a[href]").mapTo(HashSet()) { it.attr("href") }
        val actions = candidates.filter { it.url in hrefs }.distinctBy { it.url }.toImmutableList()
        val trailingLink = sentBody.trailingLink()
        return ParsedActions(
            actions = actions,
            fallback = trailingLink?.let { link -> actions.firstOrNull { link.isLinkTo(it) } },
        )
    }

    private fun hideFallbackLink(document: Document, fallback: MessageAction): Document? {
        val body = document.body()
        // Match by URL only. The label was validated against the original HTML and can differ here: mentions are displayed with a leading @.
        val link = body.trailingLink()?.takeIf { it.attr("href") == fallback.url } ?: return null
        val sourceDocument = document.clone()
        link.removeFromEndOf(body)
        return sourceDocument
    }

    /** Rule 1 of the message actions specification. The length limit counts code points. */
    private fun isStrictForm(html: String): Boolean {
        if (html.codePointCount(0, html.length) > MAX_FORMATTED_BODY_LENGTH || html.codePoints().anyMatch { it.isRejectedScalar() }) return false
        val open = ArrayList<String>()
        var startTags = 0
        var index = 0
        while (index < html.length) {
            val inList = open.lastOrNull() in LIST_PARENTS
            index = when {
                html[index] == '&' -> if (inList) -1 else html.referenceEnd(index)
                html[index] != '<' -> if (inList && html[index] !in HTML_SPACE) -1 else index + 1
                html.startsWith("</", index) -> html.endTagEnd(index, open)
                else -> if (++startTags > MAX_START_TAGS) -1 else html.startTagEnd(index, open, inList)
            }
            if (index < 0) return false
        }
        return open.isEmpty()
    }

    /** Noncharacters are rejected because jsoup treats a literal U+FFFF as the end of the input. */
    private fun Int.isRejectedScalar(): Boolean = Character.isISOControl(this) && this !in ALLOWED_CONTROLS || isNoncharacter()

    private fun Int.isNoncharacter(): Boolean = this in 0xFDD0..0xFDEF || this % 0x10000 >= 0xFFFE

    private fun String.referenceEnd(start: Int): Int {
        NAMED_REFERENCES.firstOrNull { startsWith(it, start) }?.let { return start + it.length }
        if (!startsWith("&#", start)) return -1
        val isHex = getOrNull(start + 2) == 'x' || getOrNull(start + 2) == 'X'
        val (radix, maxDigits) = if (isHex) 16 to 6 else 10 to 7
        val digitsStart = if (isHex) start + 3 else start + 2
        var end = digitsStart
        while (end < length && end - digitsStart < maxDigits && this[end].isAsciiDigit(radix)) end++
        if (end == digitsStart || getOrNull(end) != ';') return -1
        val value = substring(digitsStart, end).toInt(radix)
        val isAllowed = value <= Character.MAX_CODE_POINT && value !in SURROGATES && !Character.isISOControl(value) && !value.isNoncharacter()
        return if (isAllowed) end + 1 else -1
    }

    /** digitToIntOrNull also accepts non-ASCII digits. */
    private fun Char.isAsciiDigit(radix: Int): Boolean = this < '\u0080' && digitToIntOrNull(radix) != null

    private fun String.startTagEnd(start: Int, open: MutableList<String>, inList: Boolean): Int {
        var end = nameEnd(start + 1)
        val name = substring(start + 1, end)
        if (inList && name != "li") return -1
        if (name == "br") return BREAK_TAG_ENDS.firstOrNull { startsWith(it, end) }?.let { end + it.length } ?: -1
        if (name !in ELEMENT_NAMES) return -1
        if (name == "a" && getOrNull(end)?.let { it in HTML_SPACE } == true) end = hrefEnd(end)
        if (end < 0 || getOrNull(end) != '>' || !open.mayOpen(name)) return -1
        open.add(name)
        return end + 1
    }

    private fun String.endTagEnd(start: Int, open: MutableList<String>): Int {
        val end = nameEnd(start + 2)
        return if (getOrNull(end) == '>' && open.removeLastOrNull() == substring(start + 2, end)) end + 1 else -1
    }

    /** Rule 1 allows only lower-case names. */
    private fun String.nameEnd(start: Int): Int {
        var end = start
        while (end < length && (this[end] in 'a'..'z' || this[end] in '0'..'9')) end++
        return end
    }

    private fun String.hrefEnd(start: Int): Int {
        var end = start
        while (end < length && this[end] in HTML_SPACE) end++
        if (!startsWith(HREF, end)) return -1
        end += HREF.length
        val quote = getOrNull(end)?.takeIf { it == '"' || it == '\'' } ?: return -1
        end++
        while (end < length && this[end] != quote) {
            end = when (this[end]) {
                '<', '>' -> return -1
                '&' -> referenceEnd(end).takeIf { it >= 0 } ?: return -1
                else -> end + 1
            }
        }
        return if (end < length) end + 1 else -1
    }

    private fun List<String>.mayOpen(name: String): Boolean = when {
        size >= MAX_OPEN_ELEMENTS -> false
        count { it == name } >= MAX_OPEN_WITH_SAME_NAME -> false
        name == "a" && "a" in this -> false
        name in HEADINGS && any { it in HEADINGS } -> false
        name in NOT_IN_PARAGRAPH && "p" in this -> false
        name == "li" -> lastOrNull() in LIST_PARENTS
        else -> true
    }

    private fun JsonElement.toAction(): MessageAction? {
        val action = this as? JsonObject ?: return null
        if (action.string("type") != OPEN_URL_TYPE) return null
        val label = action.string("label")?.trimWhiteSpace() ?: return null
        if (label.codePointCount(0, label.length) !in 1..MAX_LABEL_LENGTH) return null
        val url = action.string("url")?.takeIf(MessageActionUrl::isValid) ?: return null
        return MessageAction(label = label, url = url)
    }

    private fun Element.trailingLink(): Element? = trailingElement()?.takeIf { it.normalName() == "a" }

    private fun Element.isLinkTo(action: MessageAction): Boolean = attr("href") == action.url && textContent().trimWhiteSpace() == action.label

    /** Equivalent to the DOM textContent, which ignores <br>. jsoup's wholeText() returns a line feed for it. */
    private fun Element.textContent(): String = buildString { forEachNode { node -> if (node is TextNode) append(node.wholeText) } }

    private fun JsonObject.isReplacement(): Boolean = (this["m.relates_to"] as? JsonObject)?.string("rel_type") == "m.replace"

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private data class ParsedActions(
        val actions: ImmutableList<MessageAction> = persistentListOf(),
        val fallback: MessageAction? = null,
    )
}

val TimelineItemEventContent.messageActions: ImmutableList<MessageAction>
    get() = when (this) {
        is TimelineItemTextContent -> actions
        is TimelineItemNoticeContent -> actions
        else -> persistentListOf()
    }

val TimelineItemTextBasedContent.formattedBodyWithFallback: CharSequence
    get() = when (this) {
        is TimelineItemTextContent -> sourceFormattedBody
        is TimelineItemNoticeContent -> sourceFormattedBody
        else -> null
    } ?: formattedBody

val TimelineItemTextBasedContent.plainTextWithFallback: String
    get() = when (this) {
        is TimelineItemTextContent -> sourcePlainText
        is TimelineItemNoticeContent -> sourcePlainText
        else -> null
    } ?: plainText

val TimelineItemTextBasedContent.displaysBody: Boolean
    get() = messageActions.isEmpty() || htmlDocument != null && !plainText.isWhiteSpaceOnly()
