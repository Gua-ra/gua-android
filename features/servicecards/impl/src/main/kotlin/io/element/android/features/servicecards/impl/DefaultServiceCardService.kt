/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl

import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.features.servicecards.api.LiveCardState
import io.element.android.features.servicecards.api.OpenedPaymentApps
import io.element.android.features.servicecards.api.ServiceAnswer
import io.element.android.features.servicecards.api.ServiceCardApprovals
import io.element.android.features.servicecards.api.ServiceCardService
import io.element.android.features.servicecards.api.card.LiveCard
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.card.ServiceOrigin
import io.element.android.features.servicecards.api.payment.PaymentCodeAnswer
import io.element.android.features.servicecards.api.payment.PaymentOffer
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.features.servicecards.impl.net.ApiResult
import io.element.android.features.servicecards.impl.net.ServiceCardApi
import io.element.android.features.servicecards.impl.payment.PaymentCodeClipboard
import io.element.android.features.servicecards.impl.store.ServiceConnectionStore
import io.element.android.features.servicecards.impl.store.StoredAnswer
import io.element.android.features.servicecards.impl.store.StoredConnection
import io.element.android.features.servicecards.impl.store.card
import io.element.android.features.servicecards.impl.store.cardSources
import io.element.android.features.servicecards.impl.store.origin
import io.element.android.features.servicecards.impl.store.stored
import io.element.android.features.servicecards.impl.store.withAnswer
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.services.appnavstate.api.AppForegroundStateService
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

@SingleIn(SessionScope::class)
@ContributesBinding(SessionScope::class)
class DefaultServiceCardService(
    matrixClient: MatrixClient,
    private val api: ServiceCardApi,
    private val store: ServiceConnectionStore,
    private val approvals: ServiceCardApprovals,
    private val leftRooms: LeftRooms,
    private val paymentCodeClipboard: PaymentCodeClipboard,
    private val appForegroundStateService: AppForegroundStateService,
    private val clock: SystemClock,
    private val dispatchers: CoroutineDispatchers,
    @SessionCoroutineScope private val sessionCoroutineScope: CoroutineScope,
    @AppCoroutineScope private val appCoroutineScope: CoroutineScope,
) : ServiceCardService {
    private val sessionId = matrixClient.sessionId
    private val isStarted = AtomicBoolean()

    /** How many copies of each card are on screen, as a screen that slides over another may show the same one. */
    private val visibleCards = MutableStateFlow(emptyMap<CardKey, Int>())
    private val readings = MutableStateFlow(emptyMap<CardKey, Reading>())

    /** In memory only, and no longer than the connection they come from. */
    private val lastStates: MutableMap<CardKey, LiveCardState> = ConcurrentHashMap()
    private val runningReads = HashMap<CardRead, Job>()
    private val runningReadsLock = Mutex()

    /** Until when a service asked not to be read again. */
    private val pauses = ConcurrentHashMap<ServiceOrigin, Long>()

    /** When the cards of each service were sent, on the homeserver's clock, in the order they were first seen. */
    private val seenCards = ConcurrentHashMap<ServiceOrigin, List<Long>>()

    /** How many of its service's [seenCards] there were when the read that gave each saved answer started. */
    private val seenCardsAtRead = ConcurrentHashMap<CardKey, Int>()

    override fun start() {
        if (!isStarted.compareAndSet(false, true)) return
        sessionCoroutineScope.launch { removeUnapprovedConnections() }
        sessionCoroutineScope.launch {
            leftRooms.follow(store.connections(sessionId).map { connections -> connections.roomIds() }).collect(::onRoomLeft)
        }
        sessionCoroutineScope.launch { followTokens() }
        sessionCoroutineScope.launch { followForeground() }
        // From the start, as the code may have been copied before the app was closed.
        if (!approvals.isEmpty) sessionCoroutineScope.launch { paymentCodeClipboard.followExpiry() }
    }

    override fun liveCard(source: ServiceCardSource, ref: String): Flow<LiveCardState> {
        if (!approvals.isApproved(source)) return flowOf(LiveCardState.NotConnected)
        val key = CardKey(source.service, ref)
        val saved = store.connections(sessionId)
            .map { connections -> connections.usable(source.service)?.let { SavedCard(it.answers[ref]?.card()) } }
            .distinctUntilChanged()
            // Reading a saved answer parses it, which is not for the thread that draws the card.
            .flowOn(dispatchers.computation)
        return combine(saved, readings) { savedCard, currentReadings -> liveCardState(savedCard, currentReadings[key]) }
            .distinctUntilChanged()
            .onEach { state -> lastStates[key] = state }
            .onStart {
                visibleCards.update { cards -> cards + (key to (cards[key] ?: 0) + 1) }
                sessionCoroutineScope.launch { onCardShown(source, key) }
            }
            .onCompletion {
                visibleCards.update { cards -> (cards[key] ?: 0).let { count -> if (count > 1) cards + (key to count - 1) else cards - key } }
            }
    }

    override fun lastLiveCard(source: ServiceCardSource, ref: String): LiveCardState {
        return lastStates[CardKey(source.service, ref)]?.takeIf { approvals.isApproved(source) } ?: LiveCardState.NotConnected
    }

    override suspend fun refresh(source: ServiceCardSource, ref: String) {
        if (approvals.isApproved(source)) read(CardKey(source.service, ref))
    }

    override fun cardSeen(source: ServiceCardSource, sentAt: Long) {
        if (!approvals.isApproved(source)) return
        if (sentAt in seenCards[source.service].orEmpty()) return
        seenCards.compute(source.service) { _, seen -> seen.orEmpty() + sentAt }
        visibleCards.value.keys.filter { it.service == source.service }.forEach { key -> sessionCoroutineScope.launch { readIfOld(key) } }
    }

    override suspend fun paymentOffer(source: ServiceCardSource, ref: String): ServiceAnswer<PaymentOffer> {
        return askToRead(source, ref) { token -> api.paymentOffer(source.service, token, ref) }
    }

    override suspend fun paymentCode(
        source: ServiceCardSource,
        ref: String,
        optionId: String,
        minor: Long,
    ): ServiceAnswer<PaymentCodeAnswer> {
        return ask(source, ref) { token -> api.paymentCode(source.service, token, ref, optionId, minor) }
    }

    /**
     * The language of the card's approval wins over the sheet's own for amounts and times, so that they match the app's texts around
     * them. A different one is only logged: a label must never keep anyone from paying.
     */
    override suspend fun paymentSheet(source: ServiceCardSource): ServiceAnswer<PaymentSheet> {
        val answer = askToRead(source, ref = null) { token -> api.paymentSheet(source.service, token) }
        val locale = approvals.locale(source)
        if (answer !is ServiceAnswer.Success || locale == null) return answer
        if (ServiceLocale.parse(answer.value.locale.toLanguageTag()) != locale) {
            Timber.i("The payment sheet names another language than its card's approval, whose language is used")
        }
        return ServiceAnswer.Success(answer.value.formattedIn(locale))
    }

    override suspend fun openedPaymentApps(source: ServiceCardSource): OpenedPaymentApps {
        val connection = connection(source.service) ?: return OpenedPaymentApps()
        return OpenedPaymentApps(lastAppId = connection.lastAppId, chosenTargetIds = connection.chosenTargetIds)
    }

    override suspend fun setPaymentAppOpened(source: ServiceCardSource, appId: String, chosenTargetId: String?) {
        val connection = connection(source.service) ?: return
        store.update(sessionId, source.service, connection.token) {
            it.copy(
                lastAppId = appId,
                chosenTargetIds = if (chosenTargetId == null) it.chosenTargetIds else it.chosenTargetIds + (appId to chosenTargetId),
            )
        }
    }

    private fun liveCardState(saved: SavedCard?, reading: Reading?): LiveCardState = when {
        saved == null -> LiveCardState.NotConnected
        reading?.isNotAvailable == true -> LiveCardState.NotAvailable
        else -> LiveCardState.Connected(card = saved.card, isReading = reading?.isRunning == true, hasFailed = reading?.hasFailed == true)
    }

    private suspend fun onCardShown(source: ServiceCardSource, key: CardKey) {
        val connection = connection(key.service) ?: return
        val storedSource = source.stored()
        if (storedSource !in connection.sources) {
            store.update(sessionId, key.service, connection.token) { it.copy(sources = it.sources + storedSource) }
        }
        readIfOld(key)
    }

    private suspend fun readIfOld(key: CardKey) {
        val answer = (connection(key.service) ?: return).answers[key.ref]
        if (isOld(key, answer, readings.value[key])) read(key)
    }

    private fun isOld(key: CardKey, answer: StoredAnswer?, reading: Reading?): Boolean {
        val now = clock.epochMillis()
        val hasJustEnded = reading?.endedAt?.isWithin(MIN_READ_INTERVAL_MILLIS, now) == true
        // A failed read is not repeated each time its card scrolls back into view.
        if (hasJustEnded && reading.hasFailed) return false
        val card = answer?.card()
        return when {
            card != null && missesNewerCard(key, card) -> true
            hasJustEnded -> false
            else -> card == null || !answer.receivedAt.isWithin(card.refreshAfter.inWholeMilliseconds, now)
        }
    }

    /** Whether a card seen since the answer was asked for may report a change. Server times only, as a phone's clock can be off. */
    private fun missesNewerCard(key: CardKey, card: LiveCard): Boolean {
        return seenCards[key.service].orEmpty()
            .drop(seenCardsAtRead[key] ?: 0)
            .any { sentAt -> card.asOf < sentAt + SERVICE_CLOCK_MARGIN_MILLIS }
    }

    /** One read per card at a time: a second caller waits for the read that is running. */
    private suspend fun read(key: CardKey) {
        val read = CardRead(key, token = connection(key.service)?.token ?: return)
        val job = runningReadsLock.withLock {
            runningReads.values.retainAll { it.isActive }
            runningReads.getOrPut(read) {
                sessionCoroutineScope.launch {
                    do {
                        val card = readNow(key, read.token)
                    } while (card != null && missesNewerCard(key, card))
                }
            }
        }
        job.join()
    }

    /** The new values, or null when there are none. */
    private suspend fun readNow(key: CardKey, token: String): LiveCard? {
        if (remainingPause(key.service) != null) {
            setReading(key) { it.copy(hasFailed = true) }
            return null
        }
        val seenBefore = seenCards[key.service].orEmpty().size
        setReading(key) { it.copy(isRunning = true) }
        val result = api.card(key.service, token, key.ref)
        // The connection may have ended or been replaced while the service was answering.
        if (connection(key.service)?.token != token) return null
        return when (result) {
            is ApiResult.Success -> {
                val answer = StoredAnswer(receivedAt = clock.epochMillis(), json = result.value.json)
                store.update(sessionId, key.service, token) { it.withAnswer(key.ref, answer) }
                seenCardsAtRead[key] = seenBefore
                setReading(key) { Reading(endedAt = answer.receivedAt) }
                result.value.card
            }
            ApiResult.Unauthorized -> {
                onUnauthorized(key.service, token)
                null
            }
            ApiResult.NotFound -> {
                onNotFound(key, token)
                null
            }
            is ApiResult.Failed -> {
                pause(key.service, result.retryAfter)
                setReading(key) { it.copy(isRunning = false, hasFailed = true, endedAt = clock.epochMillis()) }
                null
            }
        }
    }

    /** Codes have their own limit, so only reads wait for a pause and start one. */
    private suspend fun <T> askToRead(source: ServiceCardSource, ref: String?, request: suspend (String) -> ApiResult<T>): ServiceAnswer<T> {
        val wait = remainingPause(source.service)
        if (wait != null) return ServiceAnswer.Failed(retryAfter = wait)
        return ask(source, ref, request).also { answer -> if (answer is ServiceAnswer.Failed) pause(source.service, answer.retryAfter) }
    }

    private suspend fun <T> ask(source: ServiceCardSource, ref: String?, request: suspend (String) -> ApiResult<T>): ServiceAnswer<T> {
        if (!approvals.isApproved(source)) return ServiceAnswer.NotConnected
        val connection = connection(source.service) ?: return ServiceAnswer.NotConnected
        val result = request(connection.token)
        // The account may have signed out, or the connection may have ended, while the service was answering.
        if (connection(source.service)?.token != connection.token) return ServiceAnswer.NotConnected
        return when (result) {
            is ApiResult.Success -> ServiceAnswer.Success(result.value)
            ApiResult.Unauthorized -> {
                onUnauthorized(source.service, connection.token)
                ServiceAnswer.NotConnected
            }
            ApiResult.NotFound -> {
                if (ref != null) onNotFound(CardKey(source.service, ref), connection.token)
                ServiceAnswer.NotAvailable
            }
            is ApiResult.Failed -> ServiceAnswer.Failed(result.retryAfter)
        }
    }

    private suspend fun onUnauthorized(service: ServiceOrigin, token: String) {
        store.remove(sessionId, service, token)
        readings.update { current -> current.filterKeys { it.service != service } }
    }

    private suspend fun onNotFound(key: CardKey, token: String) {
        store.update(sessionId, key.service, token) { it.copy(answers = it.answers - key.ref) }
        setReading(key) { Reading(isNotAvailable = true, endedAt = clock.epochMillis()) }
    }

    /** The expiry date is not checked: it was computed on this phone's clock, which can be set ahead. The service's refusal ends a connection. */
    private suspend fun connection(service: ServiceOrigin): StoredConnection? = store.connection(sessionId, service)

    private fun List<StoredConnection>.usable(service: ServiceOrigin): StoredConnection? = find { it.service == service.value }

    private fun pause(service: ServiceOrigin, retryAfter: Duration?) {
        if (retryAfter != null) pauses[service] = clock.epochMillis() + retryAfter.inWholeMilliseconds
    }

    private fun remainingPause(service: ServiceOrigin): Duration? {
        return pauses[service]?.let { it - clock.epochMillis() }?.takeIf { it > 0 }?.milliseconds
    }

    private fun setReading(key: CardKey, change: (Reading) -> Reading) {
        readings.update { current -> current + (key to change(current[key] ?: Reading())) }
    }

    /** A new connection starts afresh: the cards on screen are read with its token, whatever happened with the previous one. */
    private suspend fun followTokens() {
        var known: Map<String, String>? = null
        store.connections(sessionId).map { connections -> connections.associate { it.service to it.token } }.collect { tokens ->
            // The first set is what was saved before, which cards read by its age when they appear.
            val changed = tokens.filter { (service, token) -> known?.get(service) != token }.keys.takeIf { known != null }.orEmpty()
            val ended = known.orEmpty().keys - tokens.keys
            known = tokens
            readings.update { current -> current.filterKeys { it.service.value !in changed } }
            lastStates.keys.removeAll { it.service.value in changed || it.service.value in ended }
            visibleCards.value.keys.filter { it.service.value in changed }.forEach { key -> sessionCoroutineScope.launch { read(key) } }
        }
    }

    private suspend fun followForeground() {
        // The first value is where the app already was.
        appForegroundStateService.isInForeground.drop(1).filter { it }.collect {
            visibleCards.value.keys.forEach { key -> sessionCoroutineScope.launch { read(key) } }
        }
    }

    private suspend fun removeUnapprovedConnections() {
        val connections = store.connections(sessionId).first()
        connections.forEach { connection -> keepSources(connection) { approvals.isApproved(it) } }
    }

    private suspend fun onRoomLeft(roomId: RoomId) {
        val connections = store.connections(sessionId).first()
        connections.forEach { connection -> keepSources(connection) { it.roomId != roomId } }
    }

    /** Ends the connection when none of its sources is left. */
    private suspend fun keepSources(connection: StoredConnection, predicate: (ServiceCardSource) -> Boolean) {
        val service = connection.origin() ?: return
        val kept = connection.cardSources().filter(predicate).map { it.stored() }.toSet()
        when {
            kept.isEmpty() -> if (store.remove(sessionId, service, connection.token)) {
                // Outside the session, which may be ending.
                appCoroutineScope.launch { api.disconnect(service, connection.token) }
            }
            kept.size < connection.sources.size -> store.update(sessionId, service, connection.token) { it.copy(sources = kept) }
        }
    }

    private fun List<StoredConnection>.roomIds(): Set<RoomId> = buildSet {
        this@roomIds.forEach { connection -> connection.sources.forEach { add(RoomId(it.roomId)) } }
    }

    private data class CardKey(val service: ServiceOrigin, val ref: String)

    /** A replaced connection may still have a read running, which the new one must not wait for. */
    private data class CardRead(val key: CardKey, val token: String) {
        override fun toString(): String = "CardRead(redacted)"
    }

    private data class SavedCard(val card: LiveCard?)

    private data class Reading(
        val isRunning: Boolean = false,
        val hasFailed: Boolean = false,
        val isNotAvailable: Boolean = false,
        val endedAt: Long? = null,
    )

    private companion object {
        const val MIN_READ_INTERVAL_MILLIS = 10_000L

        /** A service's clock may run this far behind its homeserver's. */
        const val SERVICE_CLOCK_MARGIN_MILLIS = 30_000L
    }
}

/** False for a time in the future, as after the clock was set back. */
private fun Long.isWithin(millis: Long, now: Long): Boolean = now - this in 0 until millis
