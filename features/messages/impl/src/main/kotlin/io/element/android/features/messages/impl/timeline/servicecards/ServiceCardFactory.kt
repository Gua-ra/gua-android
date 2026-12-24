/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.servicecards

import dev.zacsweers.metro.Inject
import io.element.android.features.messages.api.timeline.HtmlConverterProvider
import io.element.android.features.messages.api.timeline.TextPillificator
import io.element.android.features.messages.impl.timeline.actions.removeFromEndOf
import io.element.android.features.messages.impl.timeline.actions.trailingElement
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextContent
import io.element.android.features.servicecards.api.ServiceCardApprovals
import io.element.android.features.servicecards.api.card.CardReplaces
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.withNoBreakSpaces
import io.element.android.libraries.androidutils.text.safeLinkify
import io.element.android.libraries.htmlrenderer.api.HtmlMessageParser
import io.element.android.libraries.matrix.api.room.BaseRoom
import io.element.android.libraries.matrix.api.timeline.item.event.EventTimelineItem
import io.element.android.libraries.matrix.api.timeline.item.event.MessageShield
import io.element.android.libraries.matrix.api.timeline.item.event.getDisplayName
import org.jsoup.nodes.Document
import org.jsoup.nodes.TextNode

/** Decides whether a message shows its card. When any check fails the message is an ordinary one, and nothing says why. */
@Inject
class ServiceCardFactory(
    private val approvals: ServiceCardApprovals,
    private val room: BaseRoom,
    private val htmlConverterProvider: HtmlConverterProvider,
    private val textPillificator: TextPillificator,
    private val htmlMessageParser: HtmlMessageParser,
) {
    suspend fun create(event: EventTimelineItem, content: TimelineItemTextContent): MessageServiceCard? {
        if (approvals.isEmpty || !event.mayShowCard()) return null
        val cardEvent = event.latestJsonProvider()?.let(ServiceCardEvent::parse) ?: return null
        val card = cardEvent.card
        val source = ServiceCardSource(sender = event.sender, service = card.service, roomId = room.roomId)
        // The approval comes before the checks that read the whole message, so that only approved senders can cause that work.
        if (!approvals.isApproved(source) || !room.isEncrypted() || !cardEvent.isConsistentWith(content.body, content.actions)) return null
        val message = MessageServiceCard(
            source = source,
            card = card,
            sentAt = event.timestamp,
            textAbove = null,
            locale = approvals.locale(source),
            senderDisplayName = event.senderProfile.getDisplayName(),
        )
        return when (card.replaces) {
            CardReplaces.Body -> message
            CardReplaces.Quote -> content.htmlDocument?.withoutLastQuote()?.let { document -> message.copy(textAbove = content.showing(document)) }
        }
    }

    private fun EventTimelineItem.mayShowCard(): Boolean = isRemote && !isOwn && hasTrustedSender()

    // Not the strict shield, which reports an unsigned device as an unverified identity.
    private fun EventTimelineItem.hasTrustedSender(): Boolean = when (messageShieldProvider(strict = false)) {
        null,
        is MessageShield.UnverifiedIdentity,
        is MessageShield.AuthenticityNotGuaranteed -> true
        is MessageShield.UnknownDevice,
        is MessageShield.UnsignedDevice,
        is MessageShield.SentInClear,
        is MessageShield.VerificationViolation,
        is MessageShield.MismatchedSender -> false
    }

    private suspend fun BaseRoom.isEncrypted(): Boolean = info().isEncrypted ?: getUpdatedIsEncrypted().getOrDefault(false)

    /** A copy without the quote it ends with, or null when it does not end with one. A quote inside a quote leaves open which one is meant. */
    private fun Document.withoutLastQuote(): Document? {
        val copy = clone()
        val body = copy.body()
        val quote = body.trailingElement()?.takeIf { it.normalName() == "blockquote" && it.select("blockquote").size == 1 } ?: return null
        quote.removeFromEndOf(body)
        body.traverse { node, _ -> (node as? TextNode)?.run { text(wholeText.withNoBreakSpaces()) } }
        return copy
    }

    /** The same message with only [document] as its text, or null when nothing is left of it. */
    private fun TimelineItemTextContent.showing(document: Document): TimelineItemTextContent? {
        val formattedBody = textPillificator.pillify(htmlConverterProvider.provide().fromDocumentToSpans(document)).safeLinkify()
        val above = TimelineItemTextContent(
            body = body,
            htmlDocument = document,
            formattedBody = formattedBody,
            isEdited = isEdited,
            messageTree = messageTree?.let { htmlMessageParser.parse(document) },
        )
        return above.takeUnless { it.plainText.isBlank() }
    }
}
