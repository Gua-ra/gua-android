/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.features.servicecards.api.LiveCardState
import io.element.android.features.servicecards.api.OpenedPaymentApps
import io.element.android.features.servicecards.api.ServiceAnswer
import io.element.android.features.servicecards.api.card.ServiceCardSource
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.payment.PaymentCodeAnswer
import io.element.android.features.servicecards.impl.net.ApiResult
import io.element.android.features.servicecards.impl.net.CardAnswer
import io.element.android.features.servicecards.impl.net.FakeServiceCardApi
import io.element.android.features.servicecards.impl.payment.FakePaymentCodeClipboard
import io.element.android.features.servicecards.impl.payment.aPaymentSheet
import io.element.android.features.servicecards.impl.store.InMemoryServiceConnectionStore
import io.element.android.features.servicecards.impl.store.StoredAnswer
import io.element.android.features.servicecards.test.A_CARD_REF
import io.element.android.features.servicecards.test.FakeServiceCardApprovals
import io.element.android.features.servicecards.test.aServiceCardSource
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.room.CurrentUserMembership
import io.element.android.libraries.matrix.api.room.RoomMembershipObserver
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.room.aRoomInfo
import io.element.android.services.appnavstate.test.FakeAppForegroundStateService
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.util.Locale
import java.util.Optional
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultServiceCardServiceTest {
    private val source = aServiceCardSource()
    private val otherRoom = source.copy(roomId = RoomId("!other:example.org"))
    private val approvals = FakeServiceCardApprovals(source, otherRoom)
    private val api = FakeServiceCardApi()
    private val store = InMemoryServiceConnectionStore()
    private val clock = FakeSystemClock(epochMillisResult = 1_000_000)
    private val foreground = FakeAppForegroundStateService()
    private val paymentCodeClipboard = FakePaymentCodeClipboard()
    private val roomMembershipObserver = RoomMembershipObserver()
    private val matrixClient = FakeMatrixClient(roomMembershipObserver = roomMembershipObserver)

    @Test
    fun `without a connection nothing is asked and the card keeps its own values`() = runTest {
        val states = show(createService())

        assertThat(states).containsExactly(LiveCardState.NotConnected)
        assertThat(api.cardRequests).isEmpty()
    }

    @Test
    fun `a card of a source that is not approved asks nothing, even when the service is connected`() = runTest {
        store.save(A_SESSION_ID, aStoredConnection())
        approvals.approved = emptySet()
        val service = createService()

        assertThat(show(service)).containsExactly(LiveCardState.NotConnected)
        service.refresh(source, A_CARD_REF)
        assertThat(service.paymentOffer(source, A_CARD_REF)).isEqualTo(ServiceAnswer.NotConnected)
        assertThat(service.paymentSheet(source)).isEqualTo(ServiceAnswer.NotConnected)
        assertThat(service.paymentCode(source, A_CARD_REF, "adults", 100)).isEqualTo(ServiceAnswer.NotConnected)
        assertThat(api.cardRequests).isEmpty()
    }

    @Test
    fun `a connected card is read when it appears, and the answer is saved`() = runTest {
        store.save(A_SESSION_ID, aStoredConnection())
        val answer = CompletableDeferred<ApiResult<CardAnswer>>()
        api.cardResult = { token, _ ->
            assertThat(token).isEqualTo(A_TOKEN)
            answer.await()
        }
        val states = show(createService())
        assertThat(states.last()).isEqualTo(LiveCardState.Connected(card = null, isReading = true, hasFailed = false))

        answer.complete(aCardAnswer("Pottery"))
        runCurrent()

        assertThat(states.last()).isEqualTo(connected("Pottery"))
        assertThat(store.current(A_SESSION_ID).single().answers).containsExactly(A_CARD_REF, StoredAnswer(1_000_000, aCardJson("Pottery")))
    }

    @Test
    fun `a saved answer is shown at once and only read again when it is old`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000 - 59_999)
        api.cardResult = { _, _ -> aCardAnswer("New") }
        val service = createService()

        assertThat(show(service)).containsExactly(connected("Saved"))
        assertThat(api.cardRequests).isEmpty()

        clock.epochMillisResult += 1
        assertThat(show(service).last()).isEqualTo(connected("New"))
        assertThat(api.cardRequests).hasSize(1)
    }

    @Test
    fun `a saved answer is not parsed by whoever shows the card`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        val waiting = ArrayDeque<Runnable>()
        val parsing = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                waiting += block
            }
        }
        val states = show(createService(testCoroutineDispatchers(useUnconfinedTestDispatcher = true).copy(computation = parsing)))
        assertThat(states).isEmpty()
        while (waiting.isNotEmpty()) waiting.removeFirst().run()
        runCurrent()
        assertThat(states).containsExactly(connected("Saved"))
    }

    @Test
    fun `an answer from the future is old, as after the clock was set back`() = runTest {
        connectWithAnswer("Saved", receivedAt = 2_000_000)
        api.cardResult = { _, _ -> aCardAnswer("New") }
        assertThat(show(createService()).last()).isEqualTo(connected("New"))
    }

    @Test
    fun `two copies of a card share one request`() = runTest {
        store.save(A_SESSION_ID, aStoredConnection())
        val answer = CompletableDeferred<ApiResult<CardAnswer>>()
        api.cardResult = { _, _ -> answer.await() }
        val service = createService()
        val first = show(service)
        val second = show(service)
        val refresh = launch { service.refresh(source, A_CARD_REF) }
        runCurrent()

        answer.complete(aCardAnswer())
        refresh.join()
        runCurrent()

        assertThat(api.cardRequests).hasSize(1)
        assertThat(first.last()).isEqualTo(connected("Pottery"))
        assertThat(second.last()).isEqualTo(connected("Pottery"))
    }

    @Test
    fun `a card that scrolled away is known by its last state until its connection ends`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        val service = createService()
        service.start()
        assertThat(service.lastLiveCard(source, A_CARD_REF)).isEqualTo(LiveCardState.NotConnected)
        val jobs = mutableListOf<Job>()
        show(service, jobs)
        jobs.single().cancel()
        assertThat(service.lastLiveCard(source, A_CARD_REF)).isEqualTo(connected("Saved"))
        assertThat(service.lastLiveCard(source, "drawing")).isEqualTo(LiveCardState.NotConnected)
        assertThat(service.lastLiveCard(source.copy(sender = UserId("@other:example.org")), A_CARD_REF)).isEqualTo(LiveCardState.NotConnected)

        store.remove(A_SESSION_ID, source.service, A_TOKEN)
        runCurrent()
        assertThat(service.lastLiveCard(source, A_CARD_REF)).isEqualTo(LiveCardState.NotConnected)
    }

    @Test
    fun `a request goes on when its card scrolls away`() = runTest {
        store.save(A_SESSION_ID, aStoredConnection())
        val answer = CompletableDeferred<ApiResult<CardAnswer>>()
        api.cardResult = { _, _ -> answer.await() }
        val jobs = mutableListOf<Job>()
        show(createService(), jobs)
        jobs.single().cancel()
        runCurrent()

        answer.complete(aCardAnswer())
        runCurrent()

        assertThat(store.current(A_SESSION_ID).single().answers).containsKey(A_CARD_REF)
    }

    @Test
    fun `a failure keeps the last answer and is not repeated at once`() = runTest {
        connectWithAnswer("Saved", receivedAt = 0)
        api.cardResult = { _, _ -> ApiResult.Failed() }
        val service = createService()

        assertThat(show(service).last()).isEqualTo(connected("Saved", hasFailed = true))
        show(service)
        assertThat(api.cardRequests).hasSize(1)

        clock.epochMillisResult += 10_000
        api.cardResult = { _, _ -> aCardAnswer("New") }
        assertThat(show(service).last()).isEqualTo(connected("New"))
        assertThat(api.cardRequests).hasSize(2)
    }

    @Test
    fun `too many requests pause every read of the service`() = runTest {
        connectWithAnswer("Saved", receivedAt = 0)
        api.cardResult = { _, _ -> ApiResult.Failed(retryAfter = 2.minutes) }
        val service = createService()
        show(service)
        clock.epochMillisResult += 30_000

        service.refresh(source, A_CARD_REF)
        service.refresh(source, "drawing")
        assertThat(service.paymentOffer(source, A_CARD_REF)).isEqualTo(ServiceAnswer.Failed(retryAfter = 90.seconds))
        assertThat(api.cardRequests).hasSize(1)

        clock.epochMillisResult += 90_000
        api.cardResult = { _, _ -> aCardAnswer("New") }
        service.refresh(source, A_CARD_REF)
        assertThat(api.cardRequests).hasSize(2)
    }

    @Test
    fun `a limit on codes does not pause the reads`() = runTest {
        store.save(A_SESSION_ID, aStoredConnection())
        api.cardResult = { _, _ -> aCardAnswer() }
        api.paymentCodeResult = { _, _ -> ApiResult.Failed(retryAfter = 2.minutes) }
        val service = createService()

        assertThat(service.paymentCode(source, A_CARD_REF, "adults", 100)).isEqualTo(ServiceAnswer.Failed(retryAfter = 2.minutes))
        service.refresh(source, A_CARD_REF)
        assertThat(api.cardRequests).hasSize(1)
    }

    @Test
    fun `an ended connection deletes the token and every saved value`() = runTest {
        connectWithAnswer("Saved", receivedAt = 0)
        api.cardResult = { _, _ -> ApiResult.Unauthorized }

        assertThat(show(createService()).last()).isEqualTo(LiveCardState.NotConnected)

        assertThat(store.current(A_SESSION_ID)).isEmpty()
        // The service has already ended it.
        assertThat(api.disconnected).isEmpty()
    }

    @Test
    fun `every call ends the connection on a 401`() = runTest {
        val service = createService()
        api.paymentOfferResult = { ApiResult.Unauthorized }
        api.paymentCodeResult = { _, _ -> ApiResult.Unauthorized }
        api.paymentSheetResult = { ApiResult.Unauthorized }
        listOf(
            suspend { service.paymentOffer(source, A_CARD_REF) },
            suspend { service.paymentCode(source, A_CARD_REF, "adults", 100) },
            suspend { service.paymentSheet(source) },
        ).forEach { ask ->
            store.save(A_SESSION_ID, aStoredConnection())
            assertThat(ask()).isEqualTo(ServiceAnswer.NotConnected)
            assertThat(store.current(A_SESSION_ID)).isEmpty()
        }
    }

    /** A sheet in another language is never refused: the card's approval decides how its amounts and times read. */
    @Test
    fun `the payment sheet is written in the language of the card's approval`() = runTest {
        store.save(A_SESSION_ID, aStoredConnection())
        api.paymentSheetResult = { ApiResult.Success(aPaymentSheet().copy(locale = Locale.US)) }
        val service = createService()

        assertThat((service.paymentSheet(source) as ServiceAnswer.Success).value.locale).isEqualTo(Locale.US)
        approvals.locales = mapOf(source to ServiceLocale.BrazilianPortuguese)
        val sheet = (service.paymentSheet(source) as ServiceAnswer.Success).value
        assertThat(sheet.locale).isEqualTo(Locale.forLanguageTag("pt-BR"))
        assertThat(sheet.texts).isEqualTo(aPaymentSheet().texts)
    }

    @Test
    fun `a card that is gone loses its saved values and says so`() = runTest {
        connectWithAnswer("Saved", receivedAt = 0)
        store.update(A_SESSION_ID, source.service, A_TOKEN) { it.copy(answers = it.answers + ("drawing" to it.answers.getValue(A_CARD_REF))) }
        api.cardResult = { _, _ -> ApiResult.NotFound }

        assertThat(show(createService()).last()).isEqualTo(LiveCardState.NotAvailable)

        assertThat(store.current(A_SESSION_ID).single().answers.keys).containsExactly("drawing")
    }

    @Test
    fun `a card that comes back is shown again`() = runTest {
        connectWithAnswer("Saved", receivedAt = 0)
        api.paymentOfferResult = { ApiResult.NotFound }
        api.cardResult = { _, _ -> aCardAnswer("New") }
        val service = createService()
        val states = show(service)

        assertThat(service.paymentOffer(source, A_CARD_REF)).isEqualTo(ServiceAnswer.NotAvailable)
        runCurrent()
        assertThat(states.last()).isEqualTo(LiveCardState.NotAvailable)

        service.refresh(source, A_CARD_REF)
        runCurrent()
        assertThat(states.last()).isEqualTo(connected("New"))
    }

    /** The date comes from this phone's clock, which can be wrong; only the service ends a connection. */
    @Test
    fun `a connection past its date on this phone is still used`() = runTest {
        store.save(A_SESSION_ID, aStoredConnection(expiresAt = 1_000_000))
        api.cardResult = { _, _ -> aCardAnswer("Pottery") }

        assertThat(show(createService()).last()).isEqualTo(connected("Pottery"))
        assertThat(api.cardRequests).isNotEmpty()
        assertThat(store.current(A_SESSION_ID)).hasSize(1)
    }

    @Test
    fun `an answer that arrives after the sign-out is dropped`() = runTest {
        store.save(A_SESSION_ID, aStoredConnection())
        val card = CompletableDeferred<ApiResult<CardAnswer>>()
        val code = CompletableDeferred<ApiResult<PaymentCodeAnswer>>()
        api.cardResult = { _, _ -> card.await() }
        api.paymentCodeResult = { _, _ -> code.await() }
        val service = createService()
        val states = show(service)
        val answers = mutableListOf<ServiceAnswer<PaymentCodeAnswer>>()
        backgroundScope.launch { answers += service.paymentCode(source, A_CARD_REF, "adults", 100) }
        runCurrent()

        store.retainAccounts(emptySet())
        card.complete(aCardAnswer())
        code.complete(ApiResult.Success(aCode()))
        runCurrent()

        assertThat(states.last()).isEqualTo(LiveCardState.NotConnected)
        assertThat(store.current(A_SESSION_ID)).isEmpty()
        assertThat(answers).containsExactly(ServiceAnswer.NotConnected)
    }

    @Test
    fun `a new connection reads the cards on screen, whatever the old one was doing`() = runTest {
        store.save(A_SESSION_ID, aStoredConnection(token = A_TOKEN))
        val old = CompletableDeferred<ApiResult<CardAnswer>>()
        api.cardResult = { token, _ -> if (token == A_TOKEN) old.await() else aCardAnswer("New") }
        val service = createService()
        service.start()
        val states = show(service)

        store.save(A_SESSION_ID, aStoredConnection(token = ANOTHER_TOKEN))
        runCurrent()
        assertThat(states.last()).isEqualTo(connected("New"))

        old.complete(ApiResult.NotFound)
        runCurrent()
        assertThat(states.last()).isEqualTo(connected("New"))
        assertThat(store.current(A_SESSION_ID).single().token).isEqualTo(ANOTHER_TOKEN)
    }

    @Test
    fun `coming back to the app reads the cards on screen, and only those`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        api.cardResult = { _, ref -> aCardAnswer("New $ref") }
        val service = createService()
        service.start()
        val jobs = mutableListOf<Job>()
        val states = show(service)
        show(service, jobs, ref = "drawing")
        runCurrent()
        jobs.single().cancel()
        api.cardRequests.clear()

        foreground.givenIsInForeground(false)
        runCurrent()
        assertThat(api.cardRequests).isEmpty()
        foreground.givenIsInForeground(true)
        runCurrent()

        assertThat(api.cardRequests).containsExactly(A_CARD_REF)
        assertThat(states.last()).isEqualTo(connected("New $A_CARD_REF"))
    }

    @Test
    fun `a newer card reads the card on screen again, once`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        api.cardResult = { _, _ -> aCardAnswer("New") }
        val service = createService()
        val states = show(service)
        assertThat(api.cardRequests).isEmpty()

        service.cardSeen(source, sentAt = ANSWERED_AT + 60_000)
        runCurrent()
        service.cardSeen(source, sentAt = ANSWERED_AT + 60_000)
        runCurrent()

        assertThat(api.cardRequests).containsExactly(A_CARD_REF)
        assertThat(states.last()).isEqualTo(connected("New"))
    }

    @Test
    fun `a card sent before the answer reads nothing`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        val service = createService()
        show(service)

        service.cardSeen(source, sentAt = ANSWERED_AT - 3_600_000)
        runCurrent()

        assertThat(api.cardRequests).isEmpty()
    }

    @Test
    fun `a service clock behind the homeserver still reads`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        api.cardResult = { _, _ -> aCardAnswer("New") }
        val service = createService()
        show(service)

        service.cardSeen(source, sentAt = ANSWERED_AT - 10_000)
        runCurrent()

        assertThat(api.cardRequests).containsExactly(A_CARD_REF)
    }

    @Test
    fun `answers off screen are read when their card appears, however fresh they are`() = runTest {
        val saved = StoredAnswer(receivedAt = 1_000_000, json = aCardJson("Saved"))
        store.save(A_SESSION_ID, aStoredConnection(answers = listOf(A_CARD_REF, "drawing", "weaving").associateWith { saved }))
        api.cardResult = { _, _ -> aCardAnswer("New") }
        val service = createService()

        service.cardSeen(source, sentAt = ANSWERED_AT + 60_000)
        runCurrent()
        assertThat(api.cardRequests).isEmpty()

        assertThat(show(service, ref = "drawing").last()).isEqualTo(connected("New"))
        assertThat(api.cardRequests).containsExactly("drawing")
    }

    @Test
    fun `a newer card is not forgotten when its read fails`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        api.cardResult = { _, _ -> ApiResult.Failed() }
        val service = createService()
        show(service)
        service.cardSeen(source, sentAt = ANSWERED_AT + 60_000)
        runCurrent()
        assertThat(show(service).last()).isEqualTo(connected("Saved", hasFailed = true))
        assertThat(api.cardRequests).hasSize(1)

        clock.epochMillisResult += 10_000
        api.cardResult = { _, _ -> aCardAnswer("New") }

        assertThat(show(service).last()).isEqualTo(connected("New"))
        assertThat(api.cardRequests).hasSize(2)
    }

    @Test
    fun `an answer asked for before a newer card and received after it is read again`() = runTest {
        connectWithAnswer("Saved", receivedAt = 0)
        val late = CompletableDeferred<ApiResult<CardAnswer>>()
        api.cardResult = { _, _ -> if (api.cardRequests.size == 1) late.await() else aCardAnswer("New") }
        val service = createService()
        val states = show(service)
        assertThat(api.cardRequests).hasSize(1)

        service.cardSeen(source, sentAt = ANSWERED_AT + 60_000)
        runCurrent()
        assertThat(api.cardRequests).hasSize(1)
        late.complete(aCardAnswer("Late"))
        runCurrent()

        assertThat(api.cardRequests).hasSize(2)
        assertThat(states.last()).isEqualTo(connected("New"))
    }

    @Test
    fun `a card dated far ahead does not hide the ones after it`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        api.cardResult = { _, _ -> aCardAnswer("New") }
        val service = createService()
        show(service)

        service.cardSeen(source, sentAt = Long.MAX_VALUE / 2)
        runCurrent()
        assertThat(api.cardRequests).hasSize(1)
        service.cardSeen(source, sentAt = ANSWERED_AT + 60_000)
        runCurrent()

        assertThat(api.cardRequests).hasSize(2)
    }

    @Test
    fun `a newer card of a source that is not approved reads nothing`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        val service = createService()
        show(service)

        service.cardSeen(source.copy(sender = UserId("@someone:example.org")), sentAt = ANSWERED_AT + 60_000)
        runCurrent()

        assertThat(api.cardRequests).isEmpty()
    }

    @Test
    fun `leaving the room ends the connection and tells the service`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        val service = createService()
        service.start()
        val states = show(service)

        roomMembershipObserver.notifyUserLeftRoom(source.roomId, isSpace = false, membershipBeforeLeft = CurrentUserMembership.JOINED)
        runCurrent()

        assertThat(states.last()).isEqualTo(LiveCardState.NotConnected)
        assertThat(store.current(A_SESSION_ID)).isEmpty()
        assertThat(api.disconnected).containsExactly(A_TOKEN)
    }

    @Test
    fun `being removed from the room ends the connection`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        val info = MutableStateFlow(Optional.of(aRoomInfo(id = source.roomId, currentUserMembership = CurrentUserMembership.JOINED)))
        matrixClient.getRoomInfoFlowLambda = { info }
        createService().start()
        runCurrent()
        assertThat(store.current(A_SESSION_ID)).hasSize(1)

        info.value = Optional.of(aRoomInfo(id = source.roomId, currentUserMembership = CurrentUserMembership.BANNED))
        runCurrent()

        assertThat(store.current(A_SESSION_ID)).isEmpty()
    }

    @Test
    fun `a room that was left while the app was closed is noticed at the start`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        matrixClient.getRoomInfoLambda = { Result.success(aRoomInfo(id = it, currentUserMembership = CurrentUserMembership.LEFT)) }
        createService().start()
        runCurrent()
        assertThat(store.current(A_SESSION_ID)).isEmpty()
    }

    @Test
    fun `the connection stays while another room still uses it`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        val service = createService()
        service.start()
        show(service, cardSource = otherRoom)

        roomMembershipObserver.notifyUserLeftRoom(source.roomId, isSpace = false, membershipBeforeLeft = CurrentUserMembership.JOINED)
        runCurrent()
        assertThat(store.current(A_SESSION_ID)).hasSize(1)

        roomMembershipObserver.notifyUserLeftRoom(otherRoom.roomId, isSpace = false, membershipBeforeLeft = CurrentUserMembership.JOINED)
        runCurrent()
        assertThat(store.current(A_SESSION_ID)).isEmpty()
    }

    @Test
    fun `a connection whose approval is gone is removed at the start`() = runTest {
        connectWithAnswer("Saved", receivedAt = 1_000_000)
        approvals.approved = setOf(otherRoom)
        createService().start()
        runCurrent()

        assertThat(store.current(A_SESSION_ID)).isEmpty()
        assertThat(api.disconnected).containsExactly(A_TOKEN)
    }

    @Test
    fun `the payment apps that were opened are kept with the connection`() = runTest {
        val service = createService()
        service.setPaymentAppOpened(source, appId = "app1", chosenTargetId = "app1a")
        assertThat(service.openedPaymentApps(source)).isEqualTo(OpenedPaymentApps())

        store.save(A_SESSION_ID, aStoredConnection())
        service.setPaymentAppOpened(source, appId = "app1", chosenTargetId = "app1a")
        service.setPaymentAppOpened(source, appId = "app2", chosenTargetId = null)
        assertThat(service.openedPaymentApps(source)).isEqualTo(OpenedPaymentApps(lastAppId = "app2", chosenTargetIds = mapOf("app1" to "app1a")))
    }

    @Test
    fun `a code is passed on with the option and the amount the person saw`() = runTest {
        store.save(A_SESSION_ID, aStoredConnection())
        val asked = mutableListOf<Pair<String, Long>>()
        api.paymentCodeResult = { optionId, minor ->
            asked += optionId to minor
            ApiResult.Success(aCode())
        }
        assertThat(createService().paymentCode(source, A_CARD_REF, "adults", 84_000)).isEqualTo(ServiceAnswer.Success(aCode()))
        assertThat(asked).containsExactly("adults" to 84_000L)
        // A code is never saved.
        assertThat(store.current(A_SESSION_ID)).containsExactly(aStoredConnection())
    }

    private suspend fun connectWithAnswer(title: String, receivedAt: Long) {
        store.save(A_SESSION_ID, aStoredConnection(answers = mapOf(A_CARD_REF to StoredAnswer(receivedAt, aCardJson(title)))))
    }

    @Test
    fun `expired payment codes leave the clipboard from the start, unless nothing is approved`() = runTest {
        val service = createService()
        approvals.approved = emptySet()
        service.start()
        runCurrent()
        assertThat(paymentCodeClipboard.isFollowingExpiry).isFalse()

        approvals.approved = setOf(source)
        createService().start()
        runCurrent()
        assertThat(paymentCodeClipboard.isFollowingExpiry).isTrue()
    }

    /** Collects the states of a card for as long as it is on screen, which is until the test ends or its job is cancelled. */
    private fun TestScope.show(
        service: DefaultServiceCardService,
        jobs: MutableList<Job> = mutableListOf(),
        ref: String = A_CARD_REF,
        cardSource: ServiceCardSource = source,
    ): List<LiveCardState> {
        val states = mutableListOf<LiveCardState>()
        jobs += backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { service.liveCard(cardSource, ref).toList(states) }
        runCurrent()
        return states
    }

    private fun connected(title: String, hasFailed: Boolean = false): LiveCardState {
        return LiveCardState.Connected(card = aCardAnswer(title).value.card, isReading = false, hasFailed = hasFailed)
    }

    private fun aCode() = PaymentCodeAnswer.Issued(
        code = "000201EXAMPLE",
        minor = 84_000,
        payeeName = "Craft Studio",
        payeeBank = "Example Bank",
        reference = "pottery",
        balance = null,
        showFor = 10.minutes,
        note = null,
    )

    private fun TestScope.createService(
        dispatchers: CoroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true),
    ) = DefaultServiceCardService(
        matrixClient = matrixClient,
        api = api,
        store = store,
        approvals = approvals,
        leftRooms = LeftRooms(matrixClient),
        paymentCodeClipboard = paymentCodeClipboard,
        appForegroundStateService = foreground,
        clock = clock,
        dispatchers = dispatchers,
        sessionCoroutineScope = backgroundScope,
        appCoroutineScope = backgroundScope,
    )
}

/** The service's time in [aCardJson]. */
private const val ANSWERED_AT = 1_000L
