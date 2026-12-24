/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.servicecards

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import io.element.android.features.messages.impl.timeline.di.TimelineItemPresenterFactory
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemTextContent
import io.element.android.features.servicecards.api.LiveCardState
import io.element.android.features.servicecards.api.ServiceCardService
import io.element.android.features.servicecards.api.card.PayMode
import io.element.android.features.servicecards.api.ui.CardAge
import io.element.android.features.servicecards.api.ui.CardFreshness
import io.element.android.features.servicecards.api.ui.CardPayAction
import io.element.android.features.servicecards.api.ui.ServiceCardViewEvent
import io.element.android.features.servicecards.api.ui.ServiceCardViewState
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.dateformatter.api.DateFormatter
import io.element.android.libraries.dateformatter.api.DateFormatterMode
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@AssistedInject
class ServiceCardPresenter(
    @Assisted content: TimelineItemTextContent,
    private val service: ServiceCardService,
    private val dateFormatter: DateFormatter,
    private val clock: SystemClock,
) : Presenter<ServiceCardViewState> {
    @AssistedFactory
    fun interface Factory : TimelineItemPresenterFactory<TimelineItemTextContent, ServiceCardViewState> {
        override fun create(content: TimelineItemTextContent): ServiceCardPresenter
    }

    private val message = requireNotNull(content.serviceCard) { "Only a message with a card has this presenter" }
    private val card = message.card

    /** The language of the card's approval, which its dates follow too. Null for the app language. */
    private val locale = message.locale?.locale

    @Composable
    override fun present(): ServiceCardViewState {
        val scope = rememberCoroutineScope()
        val liveCard = card.ref?.let { ref -> liveCard(ref) } ?: LiveCardState.NotConnected
        // Cards without a ref too: a confirmation has none, yet it reports a change.
        LaunchedEffect(message.source, message.sentAt) { service.cardSeen(message.source, message.sentAt) }

        fun handleEvent(event: ServiceCardViewEvent) {
            when (event) {
                ServiceCardViewEvent.TryAgain -> card.ref?.let { ref -> scope.launch { service.refresh(message.source, ref) } }
            }
        }

        return ServiceCardViewState(
            card = card,
            content = (liveCard as? LiveCardState.Connected)?.card?.content ?: card.content,
            freshness = card.ref?.let { freshness(liveCard) },
            payAction = payAction(liveCard),
            eventSink = ::handleEvent,
        )
    }

    /** A message that was built again has a new presenter in the same place: its card goes on, unless an edit made it another one. */
    @Composable
    private fun liveCard(ref: String): LiveCardState = key(message.source, ref) {
        val states = remember { service.liveCard(message.source, ref) }
        val state by states.collectAsState(initial = remember { service.lastLiveCard(message.source, ref) })
        state
    }

    private fun freshness(liveCard: LiveCardState): CardFreshness = when (liveCard) {
        LiveCardState.NotConnected -> CardFreshness.NotConnected(messageAge())
        is LiveCardState.Connected -> CardFreshness.Connected(
            age = liveCard.card?.let { age(it.asOf) } ?: messageAge(),
            isReading = liveCard.isReading,
            hasFailed = liveCard.hasFailed,
        )
        LiveCardState.NotAvailable -> CardFreshness.NotAvailable(messageAge())
    }

    private fun payAction(liveCard: LiveCardState): CardPayAction = when {
        card.payUrl == null -> CardPayAction.None
        // Without a reference there is nothing to ask the service about, so its own page takes the payment.
        card.ref == null -> CardPayAction.OpenUrl
        else -> when (liveCard) {
            LiveCardState.NotConnected -> CardPayAction.Connect
            LiveCardState.NotAvailable -> CardPayAction.None
            is LiveCardState.Connected -> when (liveCard.card?.payMode) {
                PayMode.Sheet -> CardPayAction.OpenSheet
                PayMode.None -> CardPayAction.None
                PayMode.Portal,
                null -> CardPayAction.OpenUrl
            }
        }
    }

    private fun messageAge() = CardAge.MessageDate(formatDay(message.sentAt.toLocalDate()))

    private fun age(epochMillis: Long): CardAge {
        val day = epochMillis.toLocalDate()
        val today = clock.epochMillis().toLocalDate()
        return when (day) {
            today -> CardAge.Today(formatTime(epochMillis))
            today.minusDays(1) -> CardAge.Yesterday(formatTime(epochMillis))
            else -> CardAge.Earlier(formatDay(day))
        }
    }

    private fun formatTime(epochMillis: Long): String = locale?.let {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(it).format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))
    } ?: dateFormatter.format(epochMillis, DateFormatterMode.TimeOnly)

    /** The day inside a sentence. [DateFormatterMode.Day] has the day of the week too, and starts with a capital. */
    private fun formatDay(day: LocalDate): String {
        val locale = locale ?: Locale.getDefault()
        val isThisYear = day.year == clock.epochMillis().toLocalDate().year
        val pattern = DateFormat.getBestDateTimePattern(locale, if (isThisYear) "dMMMM" else "dMMMMy")
        val text = DateTimeFormatter.ofPattern(pattern, locale).format(day)
        // In these languages the first day of a month is an ordinal, which their patterns leave out.
        val firstDay = FIRST_DAY_OF_MONTH[locale.language]
        return if (day.dayOfMonth == 1 && firstDay != null) text.replaceFirst("1", firstDay) else text
    }

    private fun Long.toLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()

    private companion object {
        val FIRST_DAY_OF_MONTH = mapOf("pt" to "1º", "fr" to "1er")
    }
}
