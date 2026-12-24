/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import app.cash.molecule.RecompositionMode
import app.cash.molecule.launchMolecule
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.features.servicecards.api.OpenedPaymentApps
import io.element.android.features.servicecards.api.ServiceAnswer
import io.element.android.features.servicecards.api.payment.CardToPayFirst
import io.element.android.features.servicecards.api.payment.PaymentBalance
import io.element.android.features.servicecards.api.payment.PaymentCodeAnswer
import io.element.android.features.servicecards.api.payment.PaymentOffer
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.features.servicecards.api.payment.PaymentStanding
import io.element.android.features.servicecards.api.sheet.ConnectReason
import io.element.android.features.servicecards.impl.sheet.A_DETAILS_URL
import io.element.android.features.servicecards.impl.sheet.A_PAY_URL
import io.element.android.features.servicecards.impl.sheet.FakeServiceCardSheetNavigator
import io.element.android.features.servicecards.impl.sheet.FakeServiceCardSheetNavigator.Step
import io.element.android.features.servicecards.impl.sheet.aServiceCardSheetTarget
import io.element.android.features.servicecards.test.A_CARD_REF
import io.element.android.features.servicecards.test.FakePaymentAppLauncher
import io.element.android.features.servicecards.test.FakeServiceCardService
import io.element.android.services.appnavstate.test.FakeAppForegroundStateService
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class PaymentPresenterTest {
    private val target = aServiceCardSheetTarget()
    private val navigator = FakeServiceCardSheetNavigator()
    private val clipboard = FakePaymentCodeClipboard()
    private val clock = FakeSystemClock(epochMillisResult = 1_000_000)
    private val foreground = FakeAppForegroundStateService()

    private var offers: suspend (String) -> ServiceAnswer<PaymentOffer> = { ServiceAnswer.Success(aPaymentOffer()) }
    private var sheets: suspend () -> ServiceAnswer<PaymentSheet> = { ServiceAnswer.Success(aPaymentSheet()) }
    private var codes: suspend (CodeRequest) -> ServiceAnswer<PaymentCodeAnswer> = { ServiceAnswer.Success(anIssuedCode(code = it.optionId, minor = it.minor)) }
    private val refreshedRefs = mutableListOf<String>()
    private val codeRequests = mutableListOf<CodeRequest>()
    private val service = FakeServiceCardService(
        refreshResult = { _, ref -> refreshedRefs += ref },
        paymentOfferResult = { _, ref -> offers(ref) },
        paymentSheetResult = { sheets() },
        paymentCodeResult = { _, ref, optionId, minor ->
            val request = CodeRequest(ref, optionId, minor)
            codeRequests += request
            codes(request)
        },
    )

    private var installedTargetIds = setOf("app1a", "app2a")
    private var opensApps = true
    private val openedTargetIds = mutableListOf<String>()
    private val openedStoreIds = mutableListOf<String?>()
    private val launcher = FakePaymentAppLauncher(
        isInstalledResult = { it.id in installedTargetIds },
        openResult = { appTarget ->
            openedTargetIds += appTarget.id
            opensApps
        },
        openStoreResult = { appTarget -> openedStoreIds.add(appTarget.playStoreId) },
    )

    private val childTickets = aChildTicket()
    private val adultTickets = aPaymentOffer().options[1]
    private val firstApp = somePaymentApps()[0]
    private val secondApp = somePaymentApps()[1]

    private val lateAnswers = listOf<ServiceAnswer<PaymentCodeAnswer>>(
        ServiceAnswer.Success(anIssuedCode(code = "A late code")),
        ServiceAnswer.Success(PaymentCodeAnswer.Changed("The amounts changed", aPaymentOffer(options = listOf(adultTickets)))),
        ServiceAnswer.Failed(retryAfter = null),
        ServiceAnswer.NotConnected,
        ServiceAnswer.NotAvailable,
    )

    @Test
    fun `the sheet reads the texts and the amounts, and selects nothing`() = runTest {
        val offer = CompletableDeferred<ServiceAnswer<PaymentOffer>>()
        val sheet = CompletableDeferred<ServiceAnswer<PaymentSheet>>()
        offers = { offer.await() }
        sheets = { sheet.await() }
        val payment = open()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Loading)
        assertThat(payment.state.title).isEqualTo("Pottery class")

        sheet.complete(ServiceAnswer.Success(aPaymentSheet()))
        assertThat(payment.state.sheet).isEqualTo(aPaymentSheet())
        assertThat(payment.state.step).isEqualTo(PaymentStep.Loading)

        offer.complete(ServiceAnswer.Success(aPaymentOffer()))
        assertThat(payment.state.step).isEqualTo(PaymentStep.Choose)
        assertThat(payment.state.offer).isEqualTo(aPaymentOffer())
        assertThat(payment.state.option).isNull()
        assertThat(payment.state.canGoBack).isFalse()
        assertThat(codeRequests).isEmpty()
    }

    @Test
    fun `the card is read again when the sheet opens and when it closes`() = runTest {
        val payment = open()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Choose)
        assertThat(refreshedRefs).containsExactly(A_CARD_REF)

        payment.close()
        assertThat(refreshedRefs).containsExactly(A_CARD_REF, A_CARD_REF)
    }

    @Test
    fun `a card with nothing to pay says so and leads to its details`() = runTest {
        offers = { ServiceAnswer.Success(aPaymentOffer(standing = PaymentStanding.Paid, message = "Paid", options = emptyList())) }
        val payment = open()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Settled)

        payment.send(PaymentEvent.OpenPortal)
        assertThat(navigator.steps).containsExactly(Step.LeaveTo(A_DETAILS_URL))
    }

    @Test
    fun `an option asks for a code of the amount on its row, and copies nothing by itself`() = runTest {
        val answer = CompletableDeferred<ServiceAnswer<PaymentCodeAnswer>>()
        codes = { answer.await() }
        val payment = open()
        payment.send(PaymentEvent.SelectOption(childTickets))
        payment.send(PaymentEvent.SelectOption(adultTickets))

        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(payment.state.code).isNull()
        assertThat(payment.state.minor).isEqualTo(159_000)
        assertThat(codeRequests).containsExactly(CodeRequest(A_CARD_REF, "child", 159_000))

        answer.complete(ServiceAnswer.Success(anIssuedCode(code = "A code")))
        assertThat(payment.state.code).isEqualTo(PaymentCode("A code"))
        assertThat(payment.state.details?.payeeName).isEqualTo("Craft Studio")
        assertThat(payment.state.copy).isEqualTo(CodeCopy.NotCopied)
        assertThat(payment.state.amountNotice).isNull()
        assertThat(clipboard.code).isNull()
    }

    @Test
    fun `the printed state hides the code`() = runTest {
        codes = { ServiceAnswer.Success(anIssuedCode(code = "A secret code")) }
        val payment = openToPay()
        assertThat(payment.state.code?.value).isEqualTo("A secret code")
        assertThat(payment.state.toString()).doesNotContain("A secret code")
    }

    @Test
    fun `a typed amount has to be within the limits`() = runTest {
        val payment = open()
        payment.send(PaymentEvent.SelectOption(AN_OPTION_TO_TYPE))
        assertThat(payment.state.step).isEqualTo(PaymentStep.Amount)
        assertThat(payment.state.maxMinor).isEqualTo(159_000)
        for (text in listOf("", "0", "1.590,01", "1.2.3", "a")) {
            payment.send(PaymentEvent.ChangeAmount(text))
            assertThat(payment.state.minor).isNull()
            assertThat(payment.state.isAmountTooHigh).isEqualTo(text == "1.590,01")
            payment.send(PaymentEvent.ConfirmAmount)
            assertThat(payment.state.step).isEqualTo(PaymentStep.Amount)
        }
        assertThat(codeRequests).isEmpty()

        payment.send(PaymentEvent.ChangeAmount("1.000,50"))
        payment.send(PaymentEvent.ConfirmAmount)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(codeRequests).containsExactly(CodeRequest(A_CARD_REF, "other", 100_050))

        payment.send(PaymentEvent.Back)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Amount)
        assertThat(payment.state.amountText).isEqualTo("1.000,50")
        payment.send(PaymentEvent.Back)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Choose)
        assertThat(payment.state.option).isNull()
    }

    @Test
    fun `a smaller payment leaves a balance, also while its code is requested`() = runTest {
        val balance = PaymentBalance(open = 159_000, after = 109_000)
        for ((text, expectedBalance) in listOf("500,00" to balance, "1.590,00" to null)) {
            val answer = CompletableDeferred<ServiceAnswer<PaymentCodeAnswer>>()
            codes = { answer.await() }
            val payment = open()
            payment.send(PaymentEvent.SelectOption(AN_OPTION_TO_TYPE))
            payment.send(PaymentEvent.ChangeAmount(text))
            payment.send(PaymentEvent.ConfirmAmount)
            assertThat(payment.state.details).isNull()
            assertThat(payment.state.leavesBalance).isEqualTo(expectedBalance != null)

            answer.complete(ServiceAnswer.Success(anIssuedCode(minor = codeRequests.last().minor, balance = expectedBalance)))
            assertThat(payment.state.details?.balance).isEqualTo(expectedBalance)
            assertThat(payment.state.leavesBalance).isEqualTo(expectedBalance != null)
            payment.close()
        }
    }

    @Test
    fun `the balance is only the one that the service gives`() = runTest {
        codes = { ServiceAnswer.Success(anIssuedCode(minor = it.minor)) }
        val payment = open()
        payment.send(PaymentEvent.SelectOption(AN_OPTION_TO_TYPE))
        payment.send(PaymentEvent.ChangeAmount("500,00"))
        payment.send(PaymentEvent.ConfirmAmount)
        assertThat(payment.state.details?.minor).isEqualTo(50_000)
        assertThat(payment.state.leavesBalance).isFalse()
    }

    @Test
    fun `the code only counts as copied when the phone accepted it`() = runTest {
        clipboard.canCopy = false
        val payment = openToPay()
        payment.send(PaymentEvent.CopyCode)
        assertThat(payment.state.copy).isEqualTo(CodeCopy.Failed)
        assertThat(payment.state.hasCodeToPaste).isFalse()

        clipboard.canCopy = true
        payment.send(PaymentEvent.CopyCode)
        assertThat(payment.state.copy).isEqualTo(CodeCopy.Copied)
        assertThat(clipboard.code).isEqualTo("child")
        assertThat(clipboard.expiresAt).isEqualTo(clock.epochMillisResult + 15.minutes.inWholeMilliseconds)
    }

    @Test
    fun `after a failed copy no app opens, even once the code was on screen`() = runTest {
        clipboard.canCopy = false
        val payment = openToPay()
        payment.send(PaymentEvent.CopyCode)
        payment.pass(1.seconds)
        payment.send(PaymentEvent.ToggleCode)
        assertThat(payment.state.isCodeShown).isTrue()
        payment.send(PaymentEvent.OpenApp(secondApp))
        assertThat(payment.state.isCopyFirstShown).isTrue()
        assertThat(openedTargetIds).isEmpty()

        clipboard.canCopy = true
        payment.send(PaymentEvent.CopyCode)
        payment.pass(1.seconds)
        payment.send(PaymentEvent.OpenApp(secondApp))
        assertThat(openedTargetIds).containsExactly("app2a")
    }

    @Test
    fun `a second copy that fails closes the apps again, and the first one still counts`() = runTest {
        val payment = openWithCopiedCode()
        clipboard.canCopy = false
        payment.send(PaymentEvent.CopyCode)
        payment.pass(1.seconds)
        payment.send(PaymentEvent.OpenApp(secondApp))
        assertThat(openedTargetIds).isEmpty()

        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(adultTickets))
        assertThat(payment.state.amountNotice).isEqualTo(AmountNotice.SelectedOther)
    }

    @Test
    fun `after a failed copy a long absence asks whether the person paid, once the code was on screen`() = runTest {
        clipboard.canCopy = false
        val payment = openToPay()
        payment.send(PaymentEvent.CopyCode)
        payment.leaveFor(2.minutes)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)

        repeat(2) { payment.send(PaymentEvent.ToggleCode) }
        assertThat(payment.state.isCodeShown).isFalse()
        payment.leaveFor(2.minutes)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Return)
    }

    @Test
    fun `an app tapped before the copy opens nothing and says what comes first`() = runTest {
        val payment = openToPay()
        payment.send(PaymentEvent.OpenApp(secondApp))
        assertThat(payment.state.isCopyFirstShown).isTrue()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(openedTargetIds).isEmpty()

        payment.send(PaymentEvent.CopyCode)
        assertThat(payment.state.isCopyFirstShown).isFalse()
    }

    @Test
    fun `each tap that a notice answers is counted, so that the notice comes into view again`() = runTest {
        val payment = openToPay()
        assertThat(payment.state.noticeCount).isEqualTo(0)
        repeat(2) { payment.send(PaymentEvent.OpenApp(secondApp)) }
        assertThat(payment.state.noticeCount).isEqualTo(2)

        payment.send(PaymentEvent.CopyCode)
        assertThat(payment.state.noticeCount).isEqualTo(2)
        payment.pass(1.seconds)
        payment.send(PaymentEvent.OpenApp(somePaymentApps()[2]))
        opensApps = false
        payment.send(PaymentEvent.OpenApp(secondApp))
        assertThat(payment.state.noticeCount).isEqualTo(4)

        payment.send(PaymentEvent.PayWithOtherDevice)
        payment.send(PaymentEvent.Back)
        assertThat(payment.state.appFailure).isNull()
    }

    @Test
    fun `the apps ignore taps for one second after a copy`() = runTest {
        val payment = openToPay()
        payment.send(PaymentEvent.CopyCode)
        payment.pass(999.milliseconds)
        payment.send(PaymentEvent.OpenApp(secondApp))
        payment.send(PaymentEvent.ChangeTarget(firstApp))
        assertThat(openedTargetIds).isEmpty()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(payment.state.isCopyFirstShown).isFalse()
        assertThat(payment.state.targetQuestion).isNull()

        payment.pass(1.milliseconds)
        payment.send(PaymentEvent.OpenApp(secondApp))
        assertThat(openedTargetIds).containsExactly("app2a")
    }

    @Test
    fun `an app that opened is remembered, and the sheet asks whether the person paid`() = runTest {
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.OpenApp(secondApp))
        assertThat(payment.state.step).isEqualTo(PaymentStep.Return)
        assertThat(payment.state.lastAppId).isEqualTo("app2")
        assertThat(service.openedPaymentApps).isEqualTo(OpenedPaymentApps(lastAppId = "app2"))

        payment.send(PaymentEvent.NotPaid)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(payment.state.copy).isEqualTo(CodeCopy.Copied)
        assertThat(payment.state.code).isNotNull()

        payment.send(PaymentEvent.SendReceipt)
        assertThat(navigator.steps).containsExactly(Step.SendReceipt)
    }

    @Test
    fun `a missing app and an app that does not open keep the person on the same step`() = runTest {
        val payment = openWithCopiedCode()
        val missingApp = somePaymentApps()[2]
        payment.send(PaymentEvent.OpenApp(missingApp))
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(payment.state.appFailure).isEqualTo(PaymentAppFailure(missingApp.missingText, isMissing = true, storeTarget = missingApp.targets.first()))
        assertThat(openedTargetIds).isEmpty()
        assertThat(openedStoreIds).isEmpty()

        payment.send(PaymentEvent.OpenStore)
        assertThat(openedStoreIds).containsExactly("org.example.app3a")

        opensApps = false
        payment.send(PaymentEvent.OpenApp(secondApp))
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(payment.state.appFailure).isEqualTo(PaymentAppFailure(secondApp.failedText, isMissing = false, storeTarget = secondApp.targets.first()))
        assertThat(service.openedPaymentApps).isEqualTo(OpenedPaymentApps())

        opensApps = true
        payment.send(PaymentEvent.OpenApp(secondApp))
        assertThat(payment.state.appFailure).isNull()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Return)
    }

    @Test
    fun `with two installed apps the person chooses once, and can change it`() = runTest {
        installedTargetIds = setOf("app1a", "app1b")
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.OpenApp(firstApp))
        assertThat(openedTargetIds).isEmpty()
        assertThat(payment.state.targetQuestion?.targets).isEqualTo(firstApp.targets)
        payment.send(PaymentEvent.DismissTargetQuestion)
        assertThat(payment.state.targetQuestion).isNull()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)

        payment.send(PaymentEvent.OpenApp(firstApp))
        payment.send(PaymentEvent.ChooseTarget(firstApp.targets[1]))
        assertThat(openedTargetIds).containsExactly("app1b")
        assertThat(payment.state.targetQuestion).isNull()
        assertThat(payment.state.chosenTarget(firstApp)).isEqualTo(firstApp.targets[1])
        assertThat(service.openedPaymentApps).isEqualTo(OpenedPaymentApps(lastAppId = "app1", chosenTargetIds = mapOf("app1" to "app1b")))

        payment.send(PaymentEvent.NotPaid)
        payment.send(PaymentEvent.OpenApp(firstApp))
        assertThat(openedTargetIds).containsExactly("app1b", "app1b")

        payment.send(PaymentEvent.NotPaid)
        payment.send(PaymentEvent.ChangeTarget(firstApp))
        payment.send(PaymentEvent.ChooseTarget(firstApp.targets[0]))
        assertThat(openedTargetIds).containsExactly("app1b", "app1b", "app1a").inOrder()
    }

    @Test
    fun `the choice of an earlier payment opens its app, unless it is gone`() = runTest {
        installedTargetIds = setOf("app1a", "app1b")
        service.openedPaymentApps = OpenedPaymentApps(lastAppId = "app1", chosenTargetIds = mapOf("app1" to "app1b"))
        val payment = openWithCopiedCode()
        assertThat(payment.state.lastAppId).isEqualTo("app1")
        payment.send(PaymentEvent.OpenApp(firstApp))
        assertThat(openedTargetIds).containsExactly("app1b")

        installedTargetIds = setOf("app1a")
        payment.send(PaymentEvent.NotPaid)
        payment.send(PaymentEvent.OpenApp(firstApp))
        assertThat(openedTargetIds).containsExactly("app1b", "app1a").inOrder()
    }

    @Test
    fun `there is nothing to change while only one of the two apps is installed`() = runTest {
        installedTargetIds = setOf("app1a")
        service.openedPaymentApps = OpenedPaymentApps(lastAppId = "app1", chosenTargetIds = mapOf("app1" to "app1b"))
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.ChangeTarget(firstApp))
        assertThat(payment.state.targetQuestion).isNull()
        assertThat(openedTargetIds).containsExactly("app1a")
    }

    @Test
    fun `a question about two apps does not outlast a long absence`() = runTest {
        installedTargetIds = setOf("app1a", "app1b")
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.OpenApp(firstApp))
        assertThat(payment.state.targetQuestion).isNotNull()
        payment.leaveFor(2.minutes)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Return)
        payment.send(PaymentEvent.NotPaid)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(payment.state.targetQuestion).isNull()
    }

    @Test
    fun `amounts that changed meanwhile take the person back to choose, without the earlier code`() = runTest {
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.Back)
        val newOffer = aPaymentOffer(options = listOf(aChildTicket(minor = 50_000)))
        codes = { ServiceAnswer.Success(PaymentCodeAnswer.Changed("The amounts changed", newOffer)) }
        payment.send(PaymentEvent.SelectOption(childTickets))

        assertThat(payment.state.step).isEqualTo(PaymentStep.Choose)
        assertThat(payment.state.changeMessage).isEqualTo("The amounts changed")
        assertThat(payment.state.offer).isEqualTo(newOffer)
        assertThat(payment.state.option).isNull()
        assertThat(payment.state.code).isNull()
        assertThat(clipboard.code).isNull()
    }

    @Test
    fun `another amount after a change warns about the copied code, until the new one is copied`() = runTest {
        val payment = openWithCopiedCode()
        payment.meetChangedAmounts()
        payment.send(PaymentEvent.SelectOption(adultTickets))
        assertThat(payment.state.amountNotice).isEqualTo(AmountNotice.Changed(earlierMinor = 159_000))

        payment.send(PaymentEvent.CopyCode)
        assertThat(payment.state.amountNotice).isNull()

        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(childTickets))
        assertThat(payment.state.amountNotice).isEqualTo(AmountNotice.SelectedOther)
    }

    @Test
    fun `after a change a code for the same amount says nothing, and the next one for another amount still warns`() = runTest {
        val payment = openWithCopiedCode()
        payment.meetChangedAmounts()
        payment.send(PaymentEvent.SelectOption(childTickets))
        assertThat(payment.state.code).isNotNull()
        assertThat(payment.state.amountNotice).isNull()

        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(adultTickets))
        assertThat(payment.state.amountNotice).isEqualTo(AmountNotice.Changed(earlierMinor = 159_000))
    }

    @Test
    fun `another amount that the person chose after a copy is no warning, and is mentioned until the new code is copied`() = runTest {
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(adultTickets))
        assertThat(payment.state.amountNotice).isEqualTo(AmountNotice.SelectedOther)

        clipboard.canCopy = false
        payment.send(PaymentEvent.CopyCode)
        assertThat(payment.state.amountNotice).isEqualTo(AmountNotice.SelectedOther)

        clipboard.canCopy = true
        payment.send(PaymentEvent.CopyCode)
        assertThat(payment.state.amountNotice).isNull()
        assertThat(clipboard.code).isEqualTo("adults")
    }

    @Test
    fun `the same amount again says nothing, also as another option`() = runTest {
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(childTickets))
        assertThat(payment.state.code).isNotNull()
        assertThat(payment.state.amountNotice).isNull()

        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(AN_OPTION_TO_TYPE))
        payment.send(PaymentEvent.ChangeAmount("1.590,00"))
        payment.send(PaymentEvent.ConfirmAmount)
        assertThat(payment.state.code).isNotNull()
        assertThat(payment.state.amountNotice).isNull()
    }

    @Test
    fun `a code that was on screen after a failed copy counts as copied`() = runTest {
        clipboard.canCopy = false
        val payment = openToPay()
        payment.send(PaymentEvent.CopyCode)
        payment.send(PaymentEvent.ToggleCode)
        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(adultTickets))
        assertThat(payment.state.amountNotice).isEqualTo(AmountNotice.SelectedOther)
    }

    @Test
    fun `a code that was never copied is not mentioned, also when another device could read it`() = runTest {
        clipboard.canCopy = false
        val uses = listOf<List<PaymentEvent>>(
            emptyList(),
            listOf(PaymentEvent.CopyCode),
            listOf(PaymentEvent.PayWithOtherDevice, PaymentEvent.Back),
            listOf(PaymentEvent.PayWithOtherDevice, PaymentEvent.ToggleCode, PaymentEvent.Back),
        )
        for (use in uses) {
            val payment = openToPay()
            use.forEach(payment::send)
            payment.send(PaymentEvent.Back)
            payment.send(PaymentEvent.SelectOption(adultTickets))
            assertThat(payment.state.code).isNotNull()
            assertWithMessage("chosen after $use").that(payment.state.amountNotice).isNull()

            payment.meetChangedAmounts()
            payment.send(PaymentEvent.SelectOption(adultTickets))
            assertThat(payment.state.code).isNotNull()
            assertWithMessage("changed after $use").that(payment.state.amountNotice).isNull()
        }
    }

    @Test
    fun `going back leaves the copied code, and the next request takes it back, also for the same payment`() = runTest {
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.Back)
        assertThat(clipboard.code).isEqualTo("child")

        codes = { awaitCancellation() }
        payment.send(PaymentEvent.SelectOption(childTickets))
        assertThat(clipboard.code).isNull()
        assertThat(payment.state.copy).isEqualTo(CodeCopy.NotCopied)
    }

    @Test
    fun `a code that an earlier sheet copied leaves the clipboard when another one is requested`() = runTest {
        openWithCopiedCode().close()
        assertThat(clipboard.code).isEqualTo("child")
        val payment = open()
        assertThat(clipboard.code).isEqualTo("child")
        payment.send(PaymentEvent.SelectOption(adultTickets))
        assertThat(clipboard.code).isNull()
    }

    @Test
    fun `going back cancels a code that is still being requested`() = runTest {
        var isCancelled = false
        codes = {
            try {
                awaitCancellation()
            } finally {
                isCancelled = true
            }
        }
        val payment = openToPay()
        payment.send(PaymentEvent.Back)
        assertThat(isCancelled).isTrue()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Choose)
    }

    @Test
    fun `a code, a change or a failure that comes after going back changes nothing`() = runTest {
        for (lateAnswer in lateAnswers) {
            val answer = CompletableDeferred<ServiceAnswer<PaymentCodeAnswer>>()
            codes = { answer.awaitDespiteCancellation() }
            val payment = openToPay()
            payment.send(PaymentEvent.Back)
            val stateBefore = payment.state
            assertThat(stateBefore.step).isEqualTo(PaymentStep.Choose)

            answer.complete(lateAnswer)
            assertWithMessage("$lateAnswer").that(payment.state).isEqualTo(stateBefore)
            assertWithMessage("$lateAnswer").that(navigator.steps).isEmpty()
        }
    }

    @Test
    fun `a change that comes after going back does not turn the next choice into a warning`() = runTest {
        val payment = openWithCopiedCode()
        val codesBefore = codes
        val change = CompletableDeferred<ServiceAnswer<PaymentCodeAnswer>>()
        codes = { change.awaitDespiteCancellation() }
        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(childTickets))
        payment.send(PaymentEvent.Back)
        change.complete(ServiceAnswer.Success(PaymentCodeAnswer.Changed("The amounts changed", aPaymentOffer())))

        codes = codesBefore
        payment.send(PaymentEvent.SelectOption(adultTickets))
        assertThat(payment.state.amountNotice).isEqualTo(AmountNotice.SelectedOther)
    }

    @Test
    fun `a code, a change or a failure that comes after another option was chosen does not reach that one`() = runTest {
        for (lateAnswer in lateAnswers) {
            val answer = CompletableDeferred<ServiceAnswer<PaymentCodeAnswer>>()
            codes = { if (it.optionId == childTickets.id) answer.awaitDespiteCancellation() else awaitCancellation() }
            val payment = openToPay()
            payment.send(PaymentEvent.Back)
            payment.send(PaymentEvent.SelectOption(adultTickets))
            val stateBefore = payment.state
            assertThat(stateBefore.step).isEqualTo(PaymentStep.Pay)

            answer.complete(lateAnswer)
            assertWithMessage("$lateAnswer").that(payment.state).isEqualTo(stateBefore)
            assertWithMessage("$lateAnswer").that(navigator.steps).isEmpty()
            assertThat(codeRequests.last().optionId).isEqualTo(adultTickets.id)
        }
    }

    @Test
    fun `an answer that comes after the sheet closed opens nothing`() = runTest {
        val sheet = CompletableDeferred<ServiceAnswer<PaymentSheet>>()
        sheets = { sheet.awaitDespiteCancellation() }
        val loading = open()
        assertThat(loading.state.step).isEqualTo(PaymentStep.Loading)
        loading.close()
        sheet.complete(ServiceAnswer.NotAvailable)
        runCurrent()
        assertThat(navigator.steps).isEmpty()

        sheets = { ServiceAnswer.Success(aPaymentSheet()) }
        for (lateAnswer in lateAnswers) {
            val answer = CompletableDeferred<ServiceAnswer<PaymentCodeAnswer>>()
            codes = { answer.awaitDespiteCancellation() }
            openToPay().close()
            answer.complete(lateAnswer)
            runCurrent()
            assertWithMessage("$lateAnswer").that(navigator.steps).isEmpty()
        }
    }

    @Test
    fun `the code leaves the screen when its time is over`() = runTest {
        codes = { ServiceAnswer.Success(anIssuedCode(code = "A code", showFor = 2.minutes)) }
        val payment = openWithCopiedCode()
        payment.pass(2.minutes - 1.seconds - 1.milliseconds)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)

        payment.pass(1.milliseconds)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Expired)
        assertThat(payment.state.code).isNull()
        assertThat(payment.state.details).isNotNull()

        codes = { ServiceAnswer.Success(anIssuedCode(code = "A new code")) }
        payment.send(PaymentEvent.RequestNewCode)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(payment.state.code).isEqualTo(PaymentCode("A new code"))
        assertThat(payment.state.copy).isEqualTo(CodeCopy.NotCopied)
        assertThat(clipboard.code).isNull()
        assertThat(codeRequests).hasSize(2)
    }

    @Test
    fun `a code whose time ended while the phone slept is gone on the return`() = runTest {
        val payment = openWithCopiedCode()
        payment.leaveFor(15.minutes)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Expired)
        assertThat(payment.state.code).isNull()
    }

    @Test
    fun `a code whose time is over cannot be used, however late its timer is`() = runTest {
        val events = listOf(
            PaymentEvent.CopyCode,
            PaymentEvent.ToggleCode,
            PaymentEvent.PayWithOtherDevice,
            PaymentEvent.OpenApp(secondApp),
        )
        for (event in events) {
            val payment = openWithCopiedCode()
            clipboard.clear()
            clock.epochMillisResult += 15.minutes.inWholeMilliseconds
            payment.send(event)
            assertThat(payment.state.step).isEqualTo(PaymentStep.Expired)
            assertThat(payment.state.code).isNull()
            assertThat(clipboard.code).isNull()
            assertThat(openedTargetIds).isEmpty()
        }
    }

    @Test
    fun `more than a minute away asks whether the person paid`() = runTest {
        val payment = openWithCopiedCode()
        payment.leaveFor(1.minutes)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        payment.leaveFor(1.minutes + 1.milliseconds)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Return)
        assertThat(payment.state.code).isNotNull()
    }

    @Test
    fun `a long absence without the code asks nothing`() = runTest {
        val payment = openToPay()
        payment.leaveFor(5.minutes)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
    }

    @Test
    fun `another device reads the code from this screen`() = runTest {
        val payment = openToPay()
        payment.send(PaymentEvent.PayWithOtherDevice)
        assertThat(payment.state.step).isEqualTo(PaymentStep.OtherDevice)
        assertThat(payment.state.code).isNotNull()
        assertThat(clipboard.code).isNull()

        payment.send(PaymentEvent.Back)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        payment.send(PaymentEvent.PayWithOtherDevice)
        payment.leaveFor(2.minutes)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Return)
    }

    @Test
    fun `a connection that ended asks to connect again`() = runTest {
        offers = { ServiceAnswer.NotConnected }
        open().state
        assertThat(navigator.steps).containsExactly(Step.AskToConnect(target, ConnectReason.Pay))
    }

    @Test
    fun `a card that is gone closes the sheet`() = runTest {
        codes = { ServiceAnswer.NotAvailable }
        openToPay()
        assertThat(navigator.steps).containsExactly(Step.Close)
    }

    @Test
    fun `texts this version cannot show lead to the page of the service`() = runTest {
        sheets = { ServiceAnswer.NotAvailable }
        open().state
        assertThat(navigator.steps).containsExactly(Step.LeaveTo(A_PAY_URL))
    }

    @Test
    fun `texts that cannot be read are asked for again`() = runTest {
        sheets = { ServiceAnswer.Failed(retryAfter = null) }
        val payment = open()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Unavailable)
        assertThat(payment.state.sheet).isNull()

        sheets = { ServiceAnswer.Success(aPaymentSheet()) }
        payment.send(PaymentEvent.Retry)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Choose)
    }

    @Test
    fun `amounts and codes that cannot be read are asked for again`() = runTest {
        offers = { ServiceAnswer.Failed(retryAfter = null) }
        val payment = open()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Unavailable)

        offers = { ServiceAnswer.Success(aPaymentOffer()) }
        payment.send(PaymentEvent.Retry)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Choose)

        codes = { ServiceAnswer.Failed(retryAfter = null) }
        payment.send(PaymentEvent.SelectOption(childTickets))
        assertThat(payment.state.step).isEqualTo(PaymentStep.Unavailable)

        codes = { ServiceAnswer.Success(anIssuedCode()) }
        payment.send(PaymentEvent.Retry)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(codeRequests).containsExactly(CodeRequest(A_CARD_REF, "child", 159_000), CodeRequest(A_CARD_REF, "child", 159_000))
    }

    @Test
    fun `a card that has to be paid first takes the place of this one`() = runTest {
        offerCardToPayFirst()
        val payment = open()
        payment.send(PaymentEvent.PayFirstCard)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Choose)
        assertThat(payment.state.offer?.payFirst).isNull()

        payment.send(PaymentEvent.SelectOption(childTickets))
        assertThat(codeRequests).containsExactly(CodeRequest("drawing", "child", 159_000))
        payment.close()
        // Both changed if the other one was paid.
        assertThat(refreshedRefs).containsExactly(A_CARD_REF, A_CARD_REF, "drawing").inOrder()
    }

    @Test
    fun `a copied code counts by its amount on the card to pay first too, and leaves the clipboard at the request`() = runTest {
        offerCardToPayFirst()
        for ((option, expectedNotice) in listOf(adultTickets to AmountNotice.SelectedOther, childTickets to null)) {
            val payment = openWithCopiedCode()
            payment.send(PaymentEvent.Back)
            payment.send(PaymentEvent.PayFirstCard)
            assertThat(clipboard.code).isEqualTo("child")

            payment.send(PaymentEvent.SelectOption(option))
            assertThat(codeRequests.last().ref).isEqualTo("drawing")
            assertThat(clipboard.code).isNull()
            assertThat(payment.state.code).isNotNull()
            assertWithMessage(option.id).that(payment.state.amountNotice).isEqualTo(expectedNotice)
        }
    }

    @Test
    fun `closing forgets the code but leaves the clipboard to the payment that may follow`() = runTest {
        val payment = openWithCopiedCode()
        payment.close()
        assertThat(clipboard.code).isEqualTo("child")
        assertThat(codeRequests).hasSize(1)
    }

    private fun TestScope.open(): OpenPayment {
        val job = Job(backgroundScope.coroutineContext[Job])
        val presenter = PaymentPresenter(
            target = target,
            navigator = navigator,
            service = service,
            launcher = launcher,
            clipboard = clipboard,
            clock = clock,
            appForegroundStateService = foreground,
            sessionCoroutineScope = backgroundScope,
        )
        return OpenPayment(this, job, (backgroundScope + job).presentIn(presenter))
    }

    private fun CoroutineScope.presentIn(presenter: PaymentPresenter) = launchMolecule(RecompositionMode.Immediate) { presenter.present() }

    private fun TestScope.openToPay(): OpenPayment = open().apply { send(PaymentEvent.SelectOption(childTickets)) }

    /** The pause after the copy is already over. */
    private fun TestScope.openWithCopiedCode(): OpenPayment = openToPay().apply {
        send(PaymentEvent.CopyCode)
        pass(1.seconds)
    }

    private fun offerCardToPayFirst() {
        offers = { ref ->
            val payFirst = CardToPayFirst(ref = "drawing", text = "Drawing class fills up first", action = "Open it").takeIf { ref == A_CARD_REF }
            ServiceAnswer.Success(aPaymentOffer(payFirst = payFirst))
        }
    }

    /** Goes back, and hears on the next request that the amounts changed. */
    private fun OpenPayment.meetChangedAmounts() {
        val codesBefore = codes
        codes = { ServiceAnswer.Success(PaymentCodeAnswer.Changed("The amounts changed", aPaymentOffer())) }
        send(PaymentEvent.Back)
        send(PaymentEvent.SelectOption(childTickets))
        assertThat(state.step).isEqualTo(PaymentStep.Choose)
        codes = codesBefore
    }

    /** What a layer does that catches the cancellation and answers all the same. */
    private suspend fun <T> CompletableDeferred<T>.awaitDespiteCancellation(): T = withContext(NonCancellable) { await() }

    private inner class OpenPayment(
        private val scope: TestScope,
        private val job: Job,
        private val states: StateFlow<PaymentState>,
    ) {
        val state: PaymentState
            get() {
                scope.runCurrent()
                return states.value
            }

        fun send(event: PaymentEvent) {
            state.eventSink(event)
            scope.runCurrent()
        }

        fun pass(duration: Duration) {
            clock.epochMillisResult += duration.inWholeMilliseconds
            scope.advanceTimeBy(duration)
        }

        /** Timers stand still while the phone sleeps, and only the clock goes on. */
        fun leaveFor(duration: Duration) {
            foreground.givenIsInForeground(false)
            scope.runCurrent()
            clock.epochMillisResult += duration.inWholeMilliseconds
            foreground.givenIsInForeground(true)
            scope.runCurrent()
        }

        fun close() {
            job.cancel()
            scope.runCurrent()
        }
    }

    private data class CodeRequest(val ref: String, val optionId: String, val minor: Long)
}
