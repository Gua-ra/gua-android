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

    /** Number of visible instances per card. Two screens can display the same card during a transition. */
    private val visibleCards = MutableStateFlow(emptyMap<CardKey, Int>())
    private val readings = MutableStateFlow(emptyMap<CardKey, Reading>())

    /** Clear the entries of a service when its connection ends or is replaced. */
    private val lastStates: MutableMap<CardKey, LiveCardState> = ConcurrentHashMap()
    private val runningReads = HashMap<CardRead, Job>()
    private val runningReadsLock = Mutex()

    /** End of the rate-limit backoff per service, in milliseconds since the epoch. */
    private val pauses = ConcurrentHashMap<ServiceOrigin, Long>()

    /** Homeserver timestamps of the card messages per service. Append-only because [seenCardsAtRead] stores offsets into the list. */
    private val seenCards = ConcurrentHashMap<ServiceOrigin, List<Long>>()

    /** Size of the [seenCards] list at the start of the request that produced the stored response. */
    private val seenCardsAtRead = ConcurrentHashMap<CardKey, Int>()

    override fun start() {
        if (!isStarted.compareAndSet(false, true)) return
        sessionCoroutineScope.launch { removeUnapprovedConnections() }
        sessionCoroutineScope.launch {
            leftRooms.follow(store.connections(sessionId).map { connections -> connections.roomIds() }).collect(::onRoomLeft)
        }
        sessionCoroutineScope.launch { followTokens() }
        sessionCoroutineScope.launch { followForeground() }
        // A payment code copied by a previous app process can still be in the clipboard.
        if (!approvals.isEmpty) sessionCoroutineScope.launch { paymentCodeClipboard.followExpiry() }
    }

    override fun liveCard(source: ServiceCardSource, ref: String): Flow<LiveCardState> {
        if (!approvals.isApproved(source)) return flowOf(LiveCardState.NotConnected)
        val key = CardKey(source.service, ref)
        val saved = store.connections(sessionId)
            .map { connections -> connections.usable(source.service)?.let { SavedCard(it.answers[ref]?.card()) } }
            .distinctUntilChanged()
            // Keeps JSON parsing off the main thread.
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
     * Formats amounts and times in the approved service locale, which also applies to the surrounding app strings. A sheet in a
     * different language is accepted because rejecting it would block the payment.
     */
    override suspend fun paymentSheet(source: ServiceCardSource): ServiceAnswer<PaymentSheet> {
        val answer = askToRead(source, ref = null) { token -> api.paymentSheet(source.service, token) }
        val locale = approvals.locale(source)
        if (answer !is ServiceAnswer.Success || locale == null) return answer
        if (ServiceLocale.parse(answer.value.locale.toLanguageTag()) != locale) {
            Timber.i("The payment sheet locale differs from the approved service locale; using the approved locale")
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
        // Prevents a retry each time a card with a failed read scrolls back into view.
        if (hasJustEnded && reading.hasFailed) return false
        val card = answer?.card()
        return when {
            card != null && missesNewerCard(key, card) -> true
            hasJustEnded -> false
            else -> card == null || !answer.receivedAt.isWithin(card.refreshAfter.inWholeMilliseconds, now)
        }
    }

    /** Compares server timestamps only. The device clock is not trusted. */
    private fun missesNewerCard(key: CardKey, card: LiveCard): Boolean {
        return seenCards[key.service].orEmpty()
            .drop(seenCardsAtRead[key] ?: 0)
            .any { sentAt -> card.asOf < sentAt + SERVICE_CLOCK_MARGIN_MILLIS }
    }

    /** Concurrent calls for the same card share one read. */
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

    private suspend fun readNow(key: CardKey, token: String): LiveCard? {
        if (remainingPause(key.service) != null) {
            setReading(key) { it.copy(hasFailed = true) }
            return null
        }
        val seenBefore = seenCards[key.service].orEmpty().size
        setReading(key) { it.copy(isRunning = true) }
        val result = api.card(key.service, token, key.ref)
        // The connection can end or be replaced during the request.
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

    /** Applies the rate-limit backoff shared by all reads. Payment codes have a separate rate limit and use [ask] directly. */
    private suspend fun <T> askToRead(source: ServiceCardSource, ref: String?, request: suspend (String) -> ApiResult<T>): ServiceAnswer<T> {
        val wait = remainingPause(source.service)
        if (wait != null) return ServiceAnswer.Failed(retryAfter = wait)
        return ask(source, ref, request).also { answer -> if (answer is ServiceAnswer.Failed) pause(source.service, answer.retryAfter) }
    }

    private suspend fun <T> ask(source: ServiceCardSource, ref: String?, request: suspend (String) -> ApiResult<T>): ServiceAnswer<T> {
        if (!approvals.isApproved(source)) return ServiceAnswer.NotConnected
        val connection = connection(source.service) ?: return ServiceAnswer.NotConnected
        val result = request(connection.token)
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

    /** Does not check [StoredConnection.expiresAt], which depends on the untrusted device clock. The service rejects expired tokens with a 401. */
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

    private suspend fun followTokens() {
        var known: Map<String, String>? = null
        store.connections(sessionId).map { connections -> connections.associate { it.service to it.token } }.collect { tokens ->
            // The first value contains stored connections. Their cards are refreshed when displayed if the stored response is stale.
            val changed = tokens.filter { (service, token) -> known?.get(service) != token }.keys.takeIf { known != null }.orEmpty()
            val ended = known.orEmpty().keys - tokens.keys
            known = tokens
            readings.update { current -> current.filterKeys { it.service.value !in changed } }
            lastStates.keys.removeAll { it.service.value in changed || it.service.value in ended }
            visibleCards.value.keys.filter { it.service.value in changed }.forEach { key -> sessionCoroutineScope.launch { read(key) } }
        }
    }

    private suspend fun followForeground() {
        // The first value is the current state, not a return to the foreground.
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

    private suspend fun keepSources(connection: StoredConnection, predicate: (ServiceCardSource) -> Boolean) {
        val service = connection.origin() ?: return
        val kept = connection.cardSources().filter(predicate).map { it.stored() }.toSet()
        when {
            kept.isEmpty() -> if (store.remove(sessionId, service, connection.token)) {
                // The session scope can be cancelled before this request completes.
                appCoroutineScope.launch { api.disconnect(service, connection.token) }
            }
            kept.size < connection.sources.size -> store.update(sessionId, service, connection.token) { it.copy(sources = kept) }
        }
    }

    private fun List<StoredConnection>.roomIds(): Set<RoomId> = buildSet {
        this@roomIds.forEach { connection -> connection.sources.forEach { add(RoomId(it.roomId)) } }
    }

    private data class CardKey(val service: ServiceOrigin, val ref: String)

    /** Includes the token to prevent a read for a new connection from joining one started with the previous token. */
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

        /** Maximum tolerated clock skew of a service ahead of its homeserver. */
        const val SERVICE_CLOCK_MARGIN_MILLIS = 30_000L
    }
}

/** Returns false for a timestamp in the future, which can occur after the device clock is set back. */
private fun Long.isWithin(millis: Long, now: Long): Boolean = now - this in 0 until millis
