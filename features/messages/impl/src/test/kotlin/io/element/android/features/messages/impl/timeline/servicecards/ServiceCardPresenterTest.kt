/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.servicecards

import androidx.compose.runtime.mutableStateOf
import com.google.common.truth.Truth.assertThat
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextContent
import io.element.android.features.servicecards.api.LiveCardState
import io.element.android.features.servicecards.api.ServiceCardService
import io.element.android.features.servicecards.api.card.PayMode
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.ui.CardAge
import io.element.android.features.servicecards.api.ui.CardFreshness
import io.element.android.features.servicecards.api.ui.CardPayAction
import io.element.android.features.servicecards.api.ui.ServiceCardViewEvent
import io.element.android.features.servicecards.test.A_CARD_REF
import io.element.android.features.servicecards.test.FakeServiceCardService
import io.element.android.features.servicecards.test.aCardContent
import io.element.android.features.servicecards.test.aLiveCard
import io.element.android.features.servicecards.test.aServiceCard
import io.element.android.features.servicecards.test.aServiceCardSource
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.dateformatter.api.DateFormatterMode
import io.element.android.libraries.dateformatter.test.FakeDateFormatter
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.test
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class ServiceCardPresenterTest : RobolectricTest() {
    private val initialLocale = Locale.getDefault()
    private val refreshes = mutableListOf<Pair<ServiceCardSource, String>>()
    private val service = FakeServiceCardService(refreshResult = { source, ref -> refreshes += source to ref })
    private val clock = FakeSystemClock(epochMillisResult = millis(2026, 12, 20, hour = 12))
    private val sentAt = millis(2026, 12, 1)
    private val content = aContentWithServiceCard(sentAt = sentAt)

    @After
    fun tearDown() = Locale.setDefault(initialLocale)

    @Test
    fun `a card that is not connected shows the values and the date of its message`() = runTest {
        createPresenter().test {
            val state = awaitItem()
            assertThat(state.card).isEqualTo(content.serviceCard?.card)
            assertThat(state.content).isEqualTo(content.serviceCard?.card?.content)
            assertThat(state.freshness).isEqualTo(CardFreshness.NotConnected(CardAge.MessageDate("December 1")))
            assertThat(state.payAction).isEqualTo(CardPayAction.Connect)
        }
    }

    @Test
    fun `the answer of the service replaces the values, and the text around them stays`() = runTest {
        createPresenter().test {
            awaitItem()
            val asOf = millis(2026, 12, 20, hour = 9)
            service.liveCards.value = LiveCardState.Connected(aLiveCard(asOf = asOf, content = aCardContent("Current")), isReading = false, hasFailed = false)
            val state = awaitItem()
            assertThat(state.content.title).isEqualTo("Current")
            assertThat(state.card).isEqualTo(content.serviceCard?.card)
            assertThat(state.freshness).isEqualTo(CardFreshness.Connected(CardAge.Today("time of $asOf"), isReading = false, hasFailed = false))
            assertThat(state.payAction).isEqualTo(CardPayAction.OpenSheet)
        }
    }

    @Test
    fun `a failed read keeps the last answer, and can be tried again`() = runTest {
        service.liveCards.value = LiveCardState.Connected(aLiveCard(asOf = millis(2026, 12, 19, hour = 23)), isReading = false, hasFailed = true)
        createPresenter().test {
            skipItems(1)
            val state = awaitItem()
            val freshness = state.freshness as CardFreshness.Connected
            assertThat(freshness.hasFailed).isTrue()
            assertThat(freshness.age).isInstanceOf(CardAge.Yesterday::class.java)
            assertThat(refreshes).isEmpty()
            state.eventSink(ServiceCardViewEvent.TryAgain)
            testScheduler.runCurrent()
            assertThat(refreshes).containsExactly(aServiceCardSource() to A_CARD_REF)
        }
    }

    @Test
    fun `before the first answer the values are still the ones of the message`() = runTest {
        service.liveCards.value = LiveCardState.Connected(card = null, isReading = true, hasFailed = false)
        createPresenter().test {
            skipItems(1)
            val state = awaitItem()
            assertThat(state.content).isEqualTo(content.serviceCard?.card?.content)
            assertThat(state.freshness).isEqualTo(CardFreshness.Connected(CardAge.MessageDate("December 1"), isReading = true, hasFailed = false))
            assertThat(state.payAction).isEqualTo(CardPayAction.OpenUrl)
        }
    }

    @Test
    fun `an older answer has its date, with the year when it is another one`() = runTest {
        for ((asOf, date) in mapOf(millis(2026, 12, 18) to "December 18", millis(2025, 12, 20) to "December 20, 2025")) {
            service.liveCards.value = LiveCardState.Connected(aLiveCard(asOf = asOf), isReading = false, hasFailed = false)
            createPresenter().test {
                skipItems(1)
                assertThat(awaitItem().freshness?.age).isEqualTo(CardAge.Earlier(date))
            }
        }
    }

    @Test
    fun `the date is written the way it stands in a sentence`() = runTest {
        for ((language, date) in mapOf("pt-BR" to "1º de dezembro", "fr" to "1er décembre", "es" to "1 de diciembre")) {
            Locale.setDefault(Locale.forLanguageTag(language))
            createPresenter().test {
                assertThat(awaitItem().freshness?.age).isEqualTo(CardAge.MessageDate(date))
            }
        }
    }

    @Test
    fun `the dates follow the language of the card's approval, not the phone's`() = runTest {
        Locale.setDefault(Locale.US)
        val portuguese = content.copy(serviceCard = content.serviceCard?.copy(locale = ServiceLocale.BrazilianPortuguese))
        createPresenter(portuguese).test {
            assertThat(awaitItem().freshness?.age).isEqualTo(CardAge.MessageDate("1º de dezembro"))
            service.liveCards.value = LiveCardState.Connected(aLiveCard(asOf = millis(2026, 12, 20, hour = 9)), isReading = false, hasFailed = false)
            assertThat(awaitItem().freshness?.age).isEqualTo(CardAge.Today("09:00"))
        }
    }

    @Test
    fun `a card that is gone shows its message and cannot be paid`() = runTest {
        service.liveCards.value = LiveCardState.NotAvailable
        createPresenter().test {
            skipItems(1)
            val state = awaitItem()
            assertThat(state.freshness).isEqualTo(CardFreshness.NotAvailable(CardAge.MessageDate("December 1")))
            assertThat(state.payAction).isEqualTo(CardPayAction.None)
        }
    }

    @Test
    fun `the service says what the pay button does`() = runTest {
        val expectedActions = mapOf(
            PayMode.Sheet to CardPayAction.OpenSheet,
            PayMode.Portal to CardPayAction.OpenUrl,
            PayMode.None to CardPayAction.None,
        )
        for ((payMode, action) in expectedActions) {
            service.liveCards.value = LiveCardState.Connected(aLiveCard(payMode = payMode), isReading = false, hasFailed = false)
            createPresenter().test {
                skipItems(1)
                assertThat(awaitItem().payAction).isEqualTo(action)
            }
        }
    }

    @Test
    fun `a card without a reference never asks the service`() = runTest {
        service.liveCards.value = LiveCardState.Connected(aLiveCard(content = aCardContent("Current")), isReading = false, hasFailed = false)
        createPresenter(aContentWithServiceCard(card = aServiceCard(ref = null, payUrl = A_PAY_ACTION.url))).test {
            val state = awaitItem()
            assertThat(state.content.title).isEqualTo("Pottery")
            assertThat(state.freshness).isNull()
            assertThat(state.payAction).isEqualTo(CardPayAction.OpenUrl)
            expectNoEvents()
        }
    }

    @Test
    fun `a card without a pay button has nothing to open`() = runTest {
        createPresenter(aContentWithServiceCard(card = aServiceCard(payUrl = null))).test {
            assertThat(awaitItem().payAction).isEqualTo(CardPayAction.None)
        }
    }

    @Test
    fun `a card that scrolls back starts with its last values, even when its message was built again`() = runTest {
        service.liveCards.value = LiveCardState.Connected(aLiveCard(content = aCardContent("Current")), isReading = false, hasFailed = false)
        createPresenter().test {
            skipItems(1)
            assertThat(awaitItem().content.title).isEqualTo("Current")
        }
        createPresenter().test {
            assertThat(awaitItem().content.title).isEqualTo("Current")
        }
    }

    @Test
    fun `an edit that names another card leaves nothing of the earlier one`() = runTest {
        val cards = mapOf(
            A_CARD_REF to LiveCardState.Connected(aLiveCard(content = aCardContent("Current")), isReading = false, hasFailed = false),
            "drawing" to LiveCardState.NotConnected,
        )
        val service = FakeServiceCardService(liveCardResult = { _, ref -> flowOf(cards.getValue(ref)) })
        val drawing = aServiceCard(ref = "drawing", content = aCardContent("Drawing"), payUrl = A_PAY_ACTION.url)
        val shown = mutableStateOf(createPresenter(service = service))
        Presenter { shown.value.present() }.test {
            consumeItemsUntilPredicate { it.content.title == "Current" }
            shown.value = createPresenter(aContentWithServiceCard(card = drawing), service)
            val edited = consumeItemsUntilPredicate { it.card == drawing }.last()
            assertThat(edited.content.title).isEqualTo("Drawing")
            assertThat(edited.payAction).isEqualTo(CardPayAction.Connect)
        }
    }

    @Test
    fun `a card without a ref is seen too, as it can report a change to another one`() = runTest {
        val seen = mutableListOf<Pair<ServiceCardSource, Long>>()
        val service = FakeServiceCardService(cardSeenResult = { source, sentAt -> seen += source to sentAt })
        val confirmation = aContentWithServiceCard(card = aServiceCard(ref = null), sentAt = sentAt)

        createPresenter(confirmation, service).test {
            awaitItem()
            assertThat(seen).containsExactly(confirmation.serviceCard!!.source to sentAt)
        }
    }

    private fun createPresenter(
        content: TimelineItemTextContent = this.content,
        service: ServiceCardService = this.service,
    ) = ServiceCardPresenter(
        content = content,
        service = service,
        dateFormatter = FakeDateFormatter { timestamp, mode, _ ->
            assertThat(mode).isEqualTo(DateFormatterMode.TimeOnly)
            "time of $timestamp"
        },
        clock = clock,
    )

    private fun millis(year: Int, month: Int, day: Int, hour: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
