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
    fun `every shared case shows a card or none as the services expect`() = runTest {
        assertThat(cases).hasSize(41)
        cases.forEach { case ->
            val name = case.string("name")
            val message = display(aMessage(case.getValue("content").jsonObject))
            assertWithMessage(name).that(message.serviceCard != null).isEqualTo(case.getValue("card").jsonPrimitive.content.toBooleanStrict())
        }
    }

    @Test
    fun `the approval of the shared cases is the one this app computes`() {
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
    fun `a card that stands for the whole text leaves the message as it was`() = runTest {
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
    fun `a card keeps the language of its approval and the name of its sender`() = runTest {
        val approvals = FakeServiceCardApprovals(source).apply { locales = mapOf(source to ServiceLocale.BrazilianPortuguese) }
        val serviceCard = checkNotNull(display(aMessage(places), approvals = approvals).serviceCard)
        assertThat(serviceCard.locale).isEqualTo(ServiceLocale.BrazilianPortuguese)
        assertThat(serviceCard.senderDisplayName).isEqualTo(A_USER_NAME)
        assertThat(checkNotNull(display(aMessage(places)).serviceCard).locale).isNull()
    }

    @Test
    fun `a card that stands for the quote keeps the text above it`() = runTest {
        val message = display(aMessage(confirmation))

        val above = checkNotNull(message.serviceCard?.textAbove)
        assertThat(above.plainText).isEqualTo("@Sam, I recorded the payment of R\$ 1.550,00.")
        assertThat(above.formattedBody.toString()).contains("R\$&nbsp;1.550,00")
        assertThat(above.formattedBody.toString()).doesNotContain("blockquote")
        assertThat(message.plainText).contains("Total paid: R\$ 1.550,00")
        assertThat(message.htmlBody).contains("<blockquote>")
    }

    @Test
    fun `a quote with nothing above it leaves the card alone`() = runTest {
        val html = confirmation.string("formatted_body").substringAfter("1.550,00.")
        val serviceCard = display(aMessage(confirmation.with("formatted_body", html))).serviceCard
        assertThat(serviceCard).isNotNull()
        assertThat(serviceCard?.textAbove).isNull()
    }

    @Test
    fun `only the quote at the end is replaced, and a quote inside a quote is left alone`() = runTest {
        val html = confirmation.string("formatted_body")
        val twoQuotes = html.replace("<blockquote>", "<blockquote>Earlier</blockquote>Then<blockquote>")
        assertThat(display(aMessage(confirmation.with("formatted_body", twoQuotes))).serviceCard?.textAbove?.plainText).contains("Earlier")

        val nested = html.replace("<blockquote>", "<blockquote><blockquote>Earlier</blockquote>")
        assertThat(display(aMessage(confirmation.with("formatted_body", nested))).serviceCard).isNull()
    }

    @Test
    fun `nothing is shown when nothing is approved, and the event is not even read`() = runTest {
        val message = aMessage(places).copy(latestJsonProvider = LatestJsonProvider { error("The event was read") })
        val content = display(aMessage(places))
        assertThat(factory(FakeServiceCardApprovals()).create(message, content)).isNull()
    }

    @Test
    fun `an approval holds for its own sender, service and room only`() = runTest {
        listOf(
            source.copy(sender = UserId("@other:example.org")),
            source.copy(service = aServiceOrigin("https://other.example.org")),
            source.copy(roomId = RoomId("!other:example.org")),
        ).forEach { approved ->
            assertThat(display(aMessage(places), approvals = FakeServiceCardApprovals(approved)).serviceCard).isNull()
        }
    }

    @Test
    fun `the room has to be encrypted`() = runTest {
        assertThat(display(aMessage(places), isEncrypted = false).serviceCard).isNull()
        assertThat(display(aMessage(places), isEncrypted = null).serviceCard).isNull()
    }

    @Test
    fun `own messages and local echoes never show a card`() = runTest {
        assertThat(display(aMessage(places).copy(isOwn = true)).serviceCard).isNull()
        assertThat(display(aMessage(places).copy(isRemote = false)).serviceCard).isNull()
    }

    @Test
    fun `the shield says whether the sender can be trusted`() = runTest {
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
    fun `an edited message is judged by its edited content`() = runTest {
        val edited = places.withCard("title", JsonPrimitive("Corrected"))
        assertThat(display(aMessage(edited, eventContent = anEdit(edited))).serviceCard?.card?.content?.title).isEqualTo("Corrected")

        // The card outside the new content is what other apps fall back to.
        val removed = JsonObject(places - CARD_KEY)
        assertThat(display(aMessage(removed, eventContent = JsonObject(anEdit(removed) + (CARD_KEY to places.getValue(CARD_KEY))))).serviceCard).isNull()
        val refused = places.withCard("title", JsonPrimitive("pay@craft.example"))
        assertThat(display(aMessage(refused, eventContent = anEdit(refused))).serviceCard).isNull()
    }

    @Test
    fun `the amounts are looked for in the text that is displayed`() = runTest {
        val message = aMessage(places.with("body", "Another text"), eventContent = places)
        assertThat(display(message).serviceCard).isNull()
    }

    @Test
    fun `links of the service and mentions of users are the only ones allowed`() = runTest {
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
    fun `a link that is not a web address is refused`() = runTest {
        listOf("mailto:sam@example.org", "tel:123", "/book", "#book", "").forEach { address ->
            val content = places.with("formatted_body", places.string("formatted_body") + "<br><a href=\"$address\">More</a>")
            assertWithMessage(address).that(display(aMessage(content)).serviceCard).isNull()
        }
    }

    @Test
    fun `an address behind another one is judged too`() = runTest {
        val content = places.with("body", places.string("body") + ",https://other.example.org")
        assertThat(display(aMessage(content)).serviceCard).isNull()
    }

    @Test
    fun `every button belongs to the service`() = runTest {
        val event = aMessage(places)
        val content = display(event)
        val foreign = MessageAction(label = "More", url = "https://other.example.org/a")
        assertThat(factory().create(event, content)).isNotNull()
        assertThat(factory().create(event, content.copy(actions = (content.actions + foreign).toImmutableList()))).isNull()
    }

    @Test
    fun `an event of another type shows no card`() = runTest {
        assertThat(display(aMessage(places, eventContent = places.with("msgtype", "m.notice"))).serviceCard).isNull()
    }

    @Test
    fun `a message without a formatted text can show a card without buttons`() = runTest {
        val card = JsonObject(places.getValue(CARD_KEY).jsonObject - "pay")
        val plain = JsonObject(places - "formatted_body" - "format" - "global.gua.actions" + (CARD_KEY to card))
        assertThat(display(aMessage(plain)).serviceCard).isNotNull()
        assertThat(display(aMessage(JsonObject(plain + (CARD_KEY to JsonObject(card + ("replaces" to JsonPrimitive("quote"))))))).serviceCard).isNull()
    }

    @Test
    fun `json that is not an event is ignored`() = runTest {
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
    fun `the timeline shows cards and other places do not`() = runTest {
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

    /** What the timeline shows for [event], through the same steps as in the app. */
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

    /** A message as the SDK gives it: [content] is what it displays and [eventContent] is the content of its latest event. */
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
