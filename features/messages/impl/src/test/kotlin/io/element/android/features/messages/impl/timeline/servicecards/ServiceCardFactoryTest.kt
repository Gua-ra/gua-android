/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.servicecards

import android.net.Uri
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.features.messages.impl.fixtures.aTimelineItemContentFactory
import io.element.android.features.messages.impl.messagemenu.FakeMentionSpanUpdater
import io.element.android.features.messages.impl.messagemenu.selectableText
import io.element.android.features.messages.impl.timeline.actions.MessageAction
import io.element.android.features.messages.impl.timeline.factories.event.TimelineItemContentMessageFactory
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextContent
import io.element.android.features.messages.test.timeline.FakeHtmlConverterProvider
import io.element.android.features.messages.test.timeline.FakeTextPillificator
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.card.approvalEntries
import io.element.android.features.servicecards.test.FakeServiceCardApprovals
import io.element.android.features.servicecards.test.aServiceCardSource
import io.element.android.features.servicecards.test.aServiceOrigin
import io.element.android.libraries.androidutils.filesize.FakeFileSizeFormatter
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.libraries.htmlrenderer.api.DocumentNode
import io.element.android.libraries.htmlrenderer.test.FakeHtmlMessageParser
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.permalink.PermalinkData
import io.element.android.libraries.matrix.api.timeline.item.event.EventTimelineItem
import io.element.android.libraries.matrix.api.timeline.item.event.FormattedBody
import io.element.android.libraries.matrix.api.timeline.item.event.LatestJsonProvider
import io.element.android.libraries.matrix.api.timeline.item.event.MessageContent
import io.element.android.libraries.matrix.api.timeline.item.event.MessageFormat
import io.element.android.libraries.matrix.api.timeline.item.event.MessageShield
import io.element.android.libraries.matrix.api.timeline.item.event.MessageShieldProvider
import io.element.android.libraries.matrix.api.timeline.item.event.TextMessageType
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.A_USER_NAME
import io.element.android.libraries.matrix.test.permalink.FakePermalinkParser
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import io.element.android.libraries.matrix.test.room.aRoomInfo
import io.element.android.libraries.matrix.test.timeline.aProfileDetails
import io.element.android.libraries.matrix.test.timeline.anEventTimelineItem
import io.element.android.libraries.mediaviewer.test.util.FileExtensionExtractorWithoutValidation
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Test

class ServiceCardFactoryTest : RobolectricTest() {
    private val fixture = Json.parseToJsonElement(checkNotNull(javaClass.classLoader?.getResource("gua-cards.json")).readText()).jsonObject
    private val cases = fixture.getValue("cases").jsonArray.map { it.jsonObject }
    private val places = content("places")
    private val confirmation = content("confirmation")
    private val source = aServiceCardSource()

    @Test
    fun `the shared fixture cases yield a card only when expected`() = runTest {
        assertThat(cases).hasSize(41)
        cases.forEach { case ->
            val name = case.string("name")
            val message = display(aMessage(case.getValue("content").jsonObject))
            assertWithMessage(name).that(message.serviceCard != null).isEqualTo(case.getValue("card").jsonPrimitive.content.toBooleanStrict())
        }
    }

    @Test
    fun `the computed approval entries match the shared fixture`() {
        val approval = fixture.getValue("approval").jsonObject
        val shared = ServiceCardSource(
            sender = UserId(approval.string("sender")),
            service = aServiceOrigin(approval.string("service")),
            roomId = RoomId(approval.string("room")),
        )
        assertThat(shared).isEqualTo(source)
        assertThat(shared.approvalEntries()).containsExactly(approval.string("entry"), approval.string("entry_any_room")).inOrder()
    }

    @Test
    fun `a card that replaces the body does not change the message content`() = runTest {
        val message = display(aMessage(places))
        val withoutCard = display(aMessage(places), approvals = FakeServiceCardApprovals())

        val serviceCard = checkNotNull(message.serviceCard)
        assertThat(serviceCard.source).isEqualTo(source)
        assertThat(serviceCard.card.ref).isEqualTo("pottery")
        assertThat(serviceCard.sentAt).isEqualTo(aMessage(places).timestamp)
        assertThat(serviceCard.textAbove).isNull()
        assertThat(message.actions).hasSize(2)
        assertThat(message.body).isEqualTo(withoutCard.body)
        assertThat(message.plainText).isEqualTo(withoutCard.plainText)
        assertThat(message.htmlBody).isEqualTo(withoutCard.htmlBody)
        assertThat(message.formattedBody.toString()).isEqualTo(withoutCard.formattedBody.toString())
        assertThat(message.selectableText(FakeMentionSpanUpdater())).isEqualTo(withoutCard.selectableText(FakeMentionSpanUpdater()))
    }

    @Test
    fun `a card includes the approved service locale and the sender display name`() = runTest {
        val approvals = FakeServiceCardApprovals(source).apply { locales = mapOf(source to ServiceLocale.BrazilianPortuguese) }
        val serviceCard = checkNotNull(display(aMessage(places), approvals = approvals).serviceCard)
        assertThat(serviceCard.locale).isEqualTo(ServiceLocale.BrazilianPortuguese)
        assertThat(serviceCard.senderDisplayName).isEqualTo(A_USER_NAME)
        assertThat(checkNotNull(display(aMessage(places)).serviceCard).locale).isNull()
    }

    @Test
    fun `a card that replaces the quote retains the preceding text`() = runTest {
        val message = display(aMessage(confirmation))

        val above = checkNotNull(message.serviceCard?.textAbove)
        assertThat(above.plainText).isEqualTo("@Sam, I recorded the payment of R\$ 1.080,00.")
        assertThat(above.formattedBody.toString()).contains("R\$&nbsp;1.080,00")
        assertThat(above.formattedBody.toString()).doesNotContain("blockquote")
        assertThat(message.plainText).contains("Total paid: R\$ 1.080,00")
        assertThat(message.htmlBody).contains("<blockquote>")
    }

    @Test
    fun `a card has no preceding text when the message contains only the quote`() = runTest {
        val html = confirmation.string("formatted_body").substringAfter("1.080,00.")
        val serviceCard = display(aMessage(confirmation.with("formatted_body", html))).serviceCard
        assertThat(serviceCard).isNotNull()
        assertThat(serviceCard?.textAbove).isNull()
    }

    @Test
    fun `only a trailing quote without nested quotes can be replaced`() = runTest {
        val html = confirmation.string("formatted_body")
        val twoQuotes = html.replace("<blockquote>", "<blockquote>Earlier</blockquote>Then<blockquote>")
        assertThat(display(aMessage(confirmation.with("formatted_body", twoQuotes))).serviceCard?.textAbove?.plainText).contains("Earlier")

        val nested = html.replace("<blockquote>", "<blockquote><blockquote>Earlier</blockquote>")
        assertThat(display(aMessage(confirmation.with("formatted_body", nested))).serviceCard).isNull()
    }

    @Test
    fun `the event JSON is not read when there are no approvals`() = runTest {
        val message = aMessage(places).copy(latestJsonProvider = LatestJsonProvider { error("The event JSON must not be read") })
        val content = display(aMessage(places))
        assertThat(factory(FakeServiceCardApprovals()).create(message, content)).isNull()
    }

    @Test
    fun `an approval applies only to its sender, service and room`() = runTest {
        listOf(
            source.copy(sender = UserId("@other:example.org")),
            source.copy(service = aServiceOrigin("https://other.example.org")),
            source.copy(roomId = RoomId("!other:example.org")),
        ).forEach { approved ->
            assertThat(display(aMessage(places), approvals = FakeServiceCardApprovals(approved)).serviceCard).isNull()
        }
    }

    @Test
    fun `a card requires an encrypted room`() = runTest {
        assertThat(display(aMessage(places), isEncrypted = false).serviceCard).isNull()
        assertThat(display(aMessage(places), isEncrypted = null).serviceCard).isNull()
    }

    @Test
    fun `own messages and local echoes do not display a card`() = runTest {
        assertThat(display(aMessage(places).copy(isOwn = true)).serviceCard).isNull()
        assertThat(display(aMessage(places).copy(isRemote = false)).serviceCard).isNull()
    }

    @Test
    fun `the non-strict message shield determines whether the sender is trusted`() = runTest {
        listOf(
            null to true,
            MessageShield.UnverifiedIdentity(isCritical = false) to true,
            MessageShield.AuthenticityNotGuaranteed(isCritical = false) to true,
            MessageShield.UnknownDevice(isCritical = false) to false,
            MessageShield.UnsignedDevice(isCritical = false) to false,
            MessageShield.SentInClear(isCritical = true) to false,
            MessageShield.VerificationViolation(isCritical = true) to false,
            MessageShield.MismatchedSender(isCritical = true) to false,
        ).forEach { (shield, isShown) ->
            val message = aMessage(places).copy(messageShieldProvider = MessageShieldProvider { strict -> shield.takeUnless { strict } })
            assertWithMessage("$shield").that(display(message).serviceCard != null).isEqualTo(isShown)
        }
    }

    @Test
    fun `an edited message is validated against its replacement content`() = runTest {
        val edited = places.withCard("title", JsonPrimitive("Corrected"))
        assertThat(display(aMessage(edited, eventContent = anEdit(edited))).serviceCard?.card?.content?.title).isEqualTo("Corrected")

        // The card outside m.new_content is a fallback for clients without support for edits.
        val removed = JsonObject(places - CARD_KEY)
        assertThat(display(aMessage(removed, eventContent = JsonObject(anEdit(removed) + (CARD_KEY to places.getValue(CARD_KEY))))).serviceCard).isNull()
        val refused = places.withCard("title", JsonPrimitive("pay@craft.example"))
        assertThat(display(aMessage(refused, eventContent = anEdit(refused))).serviceCard).isNull()
    }

    @Test
    fun `card amounts must appear in the displayed body`() = runTest {
        val message = aMessage(places.with("body", "Another text"), eventContent = places)
        assertThat(display(message).serviceCard).isNull()
    }

    @Test
    fun `only service links and user mentions are allowed`() = runTest {
        val html = places.string("formatted_body")
        val body = places.string("body")
        listOf(
            "https://craft.example.org" to true,
            "https://craft.example.org/a?b=c#d" to true,
            "https://matrix.to/#/@sam:example.org" to true,
            "https://matrix.to/#/%40sam%3Aexample.org" to true,
            "https://matrix.to/#/!room:example.org" to false,
            "https://matrix.to/#/@sam:example.org/\$event" to false,
            "https://matrix.to/#/@sam:example.org?via=https://other.example.org" to false,
            "https://matrix.to/other" to false,
            "http://craft.example.org/a" to false,
            "https://craft.example.org@other.example.org" to false,
            "https://craft.example.org.other.example.org" to false,
            "https://other.example.org/https://craft.example.org" to false,
            "ftp://craft.example.org" to false,
            "://craft.example.org" to false,
        ).forEach { (address, isShown) ->
            listOf(
                places.with("formatted_body", "$html<br><a href=\"$address\">More</a>"),
                places.with("formatted_body", "$html<br>More: ($address)."),
                places.with("body", "$body\nMore: ($address)."),
            ).forEachIndexed { index, content ->
                assertWithMessage("$address in place $index").that(display(aMessage(content)).serviceCard != null).isEqualTo(isShown)
            }
        }
    }

    @Test
    fun `a message with a relative or non-web link yields no card`() = runTest {
        listOf("mailto:sam@example.org", "tel:123", "/book", "#book", "").forEach { address ->
            val content = places.with("formatted_body", places.string("formatted_body") + "<br><a href=\"$address\">More</a>")
            assertWithMessage(address).that(display(aMessage(content)).serviceCard).isNull()
        }
    }

    @Test
    fun `a URL appended to another URL is validated separately`() = runTest {
        val content = places.with("body", places.string("body") + ",https://other.example.org")
        assertThat(display(aMessage(content)).serviceCard).isNull()
    }

    @Test
    fun `a message with a button for another service yields no card`() = runTest {
        val event = aMessage(places)
        val content = display(event)
        val foreign = MessageAction(label = "More", url = "https://other.example.org/a")
        assertThat(factory().create(event, content)).isNotNull()
        assertThat(factory().create(event, content.copy(actions = (content.actions + foreign).toImmutableList()))).isNull()
    }

    @Test
    fun `a notice does not display a card`() = runTest {
        assertThat(display(aMessage(places, eventContent = places.with("msgtype", "m.notice"))).serviceCard).isNull()
    }

    @Test
    fun `a plain text message can display a card that replaces its body`() = runTest {
        val card = JsonObject(places.getValue(CARD_KEY).jsonObject - "pay")
        val plain = JsonObject(places - "formatted_body" - "format" - "global.gua.actions" + (CARD_KEY to card))
        assertThat(display(aMessage(plain)).serviceCard).isNotNull()
        assertThat(display(aMessage(JsonObject(plain + (CARD_KEY to JsonObject(card + ("replaces" to JsonPrimitive("quote"))))))).serviceCard).isNull()
    }

    @Test
    fun `malformed event JSON yields no card`() = runTest {
        val content = display(aMessage(places))
        listOf(
            null,
            "",
            "global.gua.card",
            "[\"global.gua.card\"]",
            "{\"global.gua.card\": {}}",
            "{\"content\": \"global.gua.card\"}",
            "{\"content\": {\"msgtype\": \"m.text\", \"global.gua.card\": " + "[".repeat(60_000),
        ).forEachIndexed { index, json ->
            val message = aMessage(places).copy(latestJsonProvider = LatestJsonProvider { json })
            assertWithMessage("json $index").that(factory().create(message, content)).isNull()
        }
    }

    @Test
    fun `service cards are created for timeline events but not for summaries`() = runTest {
        val card = JsonObject(places.getValue(CARD_KEY).jsonObject - "pay")
        val plain = JsonObject(places - "formatted_body" - "format" - "global.gua.actions" + (CARD_KEY to card))
        val message = aMessage(plain)
        val contentFactory = aTimelineItemContentFactory(serviceCardApprovals = FakeServiceCardApprovals(source), room = aRoom(isEncrypted = true))

        val inTimeline = contentFactory.create(message, roomMembers = emptyList()) as TimelineItemTextContent
        val inSummary = contentFactory.create(
            itemContent = message.content,
            eventId = message.eventId,
            latestJsonProvider = message.latestJsonProvider,
            isEditable = false,
            sender = message.sender,
            senderProfile = message.senderProfile,
        ) as TimelineItemTextContent

        assertThat(inTimeline.serviceCard?.source).isEqualTo(source)
        assertThat(inSummary.serviceCard).isNull()
    }

    private suspend fun display(
        event: EventTimelineItem,
        approvals: FakeServiceCardApprovals = FakeServiceCardApprovals(source),
        isEncrypted: Boolean? = true,
    ): TimelineItemTextContent {
        val content = messageFactory.create(
            content = event.content as MessageContent,
            senderId = event.sender,
            senderProfile = event.senderProfile,
            eventId = event.eventId,
            latestJsonProvider = event.latestJsonProvider,
        ) as TimelineItemTextContent
        return content.copy(serviceCard = factory(approvals, isEncrypted).create(event, content))
    }

    private fun factory(
        approvals: FakeServiceCardApprovals = FakeServiceCardApprovals(source),
        isEncrypted: Boolean? = true,
    ) = ServiceCardFactory(
        approvals = approvals,
        room = aRoom(isEncrypted),
        htmlConverterProvider = htmlConverterProvider,
        textPillificator = FakeTextPillificator(),
        htmlMessageParser = htmlMessageParser,
    )

    private fun aRoom(isEncrypted: Boolean?) = FakeBaseRoom(
        roomId = source.roomId,
        initialRoomInfo = aRoomInfo(id = source.roomId).copy(isEncrypted = isEncrypted),
    )

    private val htmlConverterProvider = FakeHtmlConverterProvider(transformDom = { it.body().html() })
    private val htmlMessageParser = FakeHtmlMessageParser(parseResult = { DocumentNode(persistentListOf()) })
    private val messageFactory = TimelineItemContentMessageFactory(
        fileSizeFormatter = FakeFileSizeFormatter(),
        fileExtensionExtractor = FileExtensionExtractorWithoutValidation(),
        htmlConverterProvider = htmlConverterProvider,
        permalinkParser = FakePermalinkParser(result = { PermalinkData.FallbackLink(Uri.parse(it)) }),
        textPillificator = FakeTextPillificator(),
        htmlMessageParser = htmlMessageParser,
        featureFlagService = FakeFeatureFlagService(),
    )

    /** As in the SDK, [content] is the displayed content and [eventContent] is the content of the latest event JSON. */
    private fun aMessage(content: JsonObject, eventContent: JsonObject = content): EventTimelineItem {
        val event = buildJsonObject {
            put("type", "m.room.message")
            put("content", eventContent)
        }.toString()
        val body = content.string("body")
        val formatted = content["formatted_body"]?.let { FormattedBody(MessageFormat.HTML, it.jsonPrimitive.content) }
        return anEventTimelineItem(
            eventId = AN_EVENT_ID,
            isRemote = true,
            sender = source.sender,
            senderProfile = aProfileDetails(),
            content = MessageContent(
                body = body,
                inReplyTo = null,
                isEdited = eventContent != content,
                threadInfo = null,
                type = TextMessageType(body = body, formatted = formatted),
            ),
        ).copy(latestJsonProvider = LatestJsonProvider { event })
    }

    private fun anEdit(newContent: JsonObject): JsonObject = buildJsonObject {
        put("msgtype", "m.text")
        put("body", "* Edited")
        put("m.new_content", newContent)
        put(
            "m.relates_to",
            buildJsonObject {
                put("rel_type", "m.replace")
                put("event_id", AN_EVENT_ID.value)
            }
        )
    }

    private fun content(name: String): JsonObject = cases.first { it.string("name") == name }.getValue("content").jsonObject

    private fun JsonObject.string(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.with(key: String, value: String): JsonObject = JsonObject(this + (key to JsonPrimitive(value)))

    private fun JsonObject.withCard(key: String, value: JsonElement): JsonObject {
        return JsonObject(this + (CARD_KEY to JsonObject(getValue(CARD_KEY).jsonObject + (key to value))))
    }

    private companion object {
        const val CARD_KEY = "global.gua.card"
    }
}
