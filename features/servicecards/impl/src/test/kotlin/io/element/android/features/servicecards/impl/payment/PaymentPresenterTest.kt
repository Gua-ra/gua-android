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

    private var installedTargetIds = setOf("app3a", "app2a")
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
    private val appWithTwoTargets = somePaymentApps()[2]
    private val secondApp = somePaymentApps()[1]

    private val lateAnswers = listOf<ServiceAnswer<PaymentCodeAnswer>>(
        ServiceAnswer.Success(anIssuedCode(code = "A late code")),
        ServiceAnswer.Success(PaymentCodeAnswer.Changed("The amounts changed", aPaymentOffer(options = listOf(adultTickets)))),
        ServiceAnswer.Failed(retryAfter = null),
        ServiceAnswer.NotConnected,
        ServiceAnswer.NotAvailable,
    )

    @Test
    fun `the sheet and offer are loaded without selecting an option`() = runTest {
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
    fun `the card is refreshed when the sheet opens and closes`() = runTest {
        val payment = open()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Choose)
        assertThat(refreshedRefs).containsExactly(A_CARD_REF)

        payment.close()
        assertThat(refreshedRefs).containsExactly(A_CARD_REF, A_CARD_REF)
    }

    @Test
    fun `a paid card displays the settled step with a link to its details`() = runTest {
        offers = { ServiceAnswer.Success(aPaymentOffer(standing = PaymentStanding.Paid, message = "Paid", options = emptyList())) }
        val payment = open()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Settled)

        payment.send(PaymentEvent.OpenPortal)
        assertThat(navigator.steps).containsExactly(Step.LeaveTo(A_DETAILS_URL))
    }

    @Test
    fun `selecting an option requests a code for its amount without copying it`() = runTest {
        val answer = CompletableDeferred<ServiceAnswer<PaymentCodeAnswer>>()
        codes = { answer.await() }
        val payment = open()
        payment.send(PaymentEvent.SelectOption(childTickets))
        payment.send(PaymentEvent.SelectOption(adultTickets))

        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(payment.state.code).isNull()
        assertThat(payment.state.minor).isEqualTo(168_000)
        assertThat(codeRequests).containsExactly(CodeRequest(A_CARD_REF, "child", 168_000))

        answer.complete(ServiceAnswer.Success(anIssuedCode(code = "A code")))
        assertThat(payment.state.code).isEqualTo(PaymentCode("A code"))
        assertThat(payment.state.details?.payeeName).isEqualTo("Craft Studio")
        assertThat(payment.state.copy).isEqualTo(CodeCopy.NotCopied)
        assertThat(payment.state.amountNotice).isNull()
        assertThat(clipboard.code).isNull()
    }

    @Test
    fun `the string representation of the state redacts the code`() = runTest {
        codes = { ServiceAnswer.Success(anIssuedCode(code = "A secret code")) }
        val payment = openToPay()
        assertThat(payment.state.code?.value).isEqualTo("A secret code")
        assertThat(payment.state.toString()).doesNotContain("A secret code")
    }

    @Test
    fun `a custom amount must be within the option limits`() = runTest {
        val payment = open()
        payment.send(PaymentEvent.SelectOption(AN_OPTION_TO_TYPE))
        assertThat(payment.state.step).isEqualTo(PaymentStep.Amount)
        assertThat(payment.state.maxMinor).isEqualTo(168_000)
        for (text in listOf("", "0", "1.680,01", "1.2.3", "a")) {
            payment.send(PaymentEvent.ChangeAmount(text))
            assertThat(payment.state.minor).isNull()
            assertThat(payment.state.isAmountTooHigh).isEqualTo(text == "1.680,01")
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
    fun `a partial payment leaves a balance while its code is requested and after it is issued`() = runTest {
        val balance = PaymentBalance(open = 168_000, after = 118_000)
        for ((text, expectedBalance) in listOf("500,00" to balance, "1.680,00" to null)) {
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
    fun `the balance is displayed only when the service provides it`() = runTest {
        codes = { ServiceAnswer.Success(anIssuedCode(minor = it.minor)) }
        val payment = open()
        payment.send(PaymentEvent.SelectOption(AN_OPTION_TO_TYPE))
        payment.send(PaymentEvent.ChangeAmount("500,00"))
        payment.send(PaymentEvent.ConfirmAmount)
        assertThat(payment.state.details?.minor).isEqualTo(50_000)
        assertThat(payment.state.leavesBalance).isFalse()
    }

    @Test
    fun `a code is marked as copied only when the clipboard accepts it`() = runTest {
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
    fun `a failed copy prevents opening an app even after the code is displayed`() = runTest {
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
    fun `a failed second copy prevents opening an app but retains the first copied amount`() = runTest {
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
    fun `a long absence after a failed copy opens the return step only if the code was displayed`() = runTest {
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
    fun `opening an app before copying the code displays a notice instead`() = runTest {
        val payment = openToPay()
        payment.send(PaymentEvent.OpenApp(secondApp))
        assertThat(payment.state.isCopyFirstShown).isTrue()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(openedTargetIds).isEmpty()

        payment.send(PaymentEvent.CopyCode)
        assertThat(payment.state.isCopyFirstShown).isFalse()
    }

    @Test
    fun `each copy reminder and app failure increments the notice count`() = runTest {
        val payment = openToPay()
        assertThat(payment.state.noticeCount).isEqualTo(0)
        repeat(2) { payment.send(PaymentEvent.OpenApp(secondApp)) }
        assertThat(payment.state.noticeCount).isEqualTo(2)

        payment.send(PaymentEvent.CopyCode)
        assertThat(payment.state.noticeCount).isEqualTo(2)
        payment.pass(1.seconds)
        payment.send(PaymentEvent.OpenApp(somePaymentApps()[0]))
        opensApps = false
        payment.send(PaymentEvent.OpenApp(secondApp))
        assertThat(payment.state.noticeCount).isEqualTo(4)

        payment.send(PaymentEvent.PayWithOtherDevice)
        payment.send(PaymentEvent.Back)
        assertThat(payment.state.appFailure).isNull()
    }

    @Test
    fun `app taps are ignored for one second after a copy`() = runTest {
        val payment = openToPay()
        payment.send(PaymentEvent.CopyCode)
        payment.pass(999.milliseconds)
        payment.send(PaymentEvent.OpenApp(secondApp))
        payment.send(PaymentEvent.ChangeTarget(appWithTwoTargets))
        assertThat(openedTargetIds).isEmpty()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(payment.state.isCopyFirstShown).isFalse()
        assertThat(payment.state.targetQuestion).isNull()

        payment.pass(1.milliseconds)
        payment.send(PaymentEvent.OpenApp(secondApp))
        assertThat(openedTargetIds).containsExactly("app2a")
    }

    @Test
    fun `opening an app stores it as the last opened app and displays the return step`() = runTest {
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
    fun `a missing app or failed launch displays an error on the payment step`() = runTest {
        val payment = openWithCopiedCode()
        val missingApp = somePaymentApps()[0]
        payment.send(PaymentEvent.OpenApp(missingApp))
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(payment.state.appFailure).isEqualTo(PaymentAppFailure(missingApp.missingText, isMissing = true, storeTarget = missingApp.targets.first()))
        assertThat(openedTargetIds).isEmpty()
        assertThat(openedStoreIds).isEmpty()

        payment.send(PaymentEvent.OpenStore)
        assertThat(openedStoreIds).containsExactly("org.example.app1a")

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
    fun `the choice between two installed targets is retained and can be changed`() = runTest {
        installedTargetIds = setOf("app3a", "app3b")
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.OpenApp(appWithTwoTargets))
        assertThat(openedTargetIds).isEmpty()
        assertThat(payment.state.targetQuestion?.targets).isEqualTo(appWithTwoTargets.targets)
        payment.send(PaymentEvent.DismissTargetQuestion)
        assertThat(payment.state.targetQuestion).isNull()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)

        payment.send(PaymentEvent.OpenApp(appWithTwoTargets))
        payment.send(PaymentEvent.ChooseTarget(appWithTwoTargets.targets[1]))
        assertThat(openedTargetIds).containsExactly("app3b")
        assertThat(payment.state.targetQuestion).isNull()
        assertThat(payment.state.chosenTarget(appWithTwoTargets)).isEqualTo(appWithTwoTargets.targets[1])
        assertThat(service.openedPaymentApps).isEqualTo(OpenedPaymentApps(lastAppId = "app3", chosenTargetIds = mapOf("app3" to "app3b")))

        payment.send(PaymentEvent.NotPaid)
        payment.send(PaymentEvent.OpenApp(appWithTwoTargets))
        assertThat(openedTargetIds).containsExactly("app3b", "app3b")

        payment.send(PaymentEvent.NotPaid)
        payment.send(PaymentEvent.ChangeTarget(appWithTwoTargets))
        payment.send(PaymentEvent.ChooseTarget(appWithTwoTargets.targets[0]))
        assertThat(openedTargetIds).containsExactly("app3b", "app3b", "app3a").inOrder()
    }

    @Test
    fun `the stored target is opened unless it has been uninstalled`() = runTest {
        installedTargetIds = setOf("app3a", "app3b")
        service.openedPaymentApps = OpenedPaymentApps(lastAppId = "app3", chosenTargetIds = mapOf("app3" to "app3b"))
        val payment = openWithCopiedCode()
        assertThat(payment.state.lastAppId).isEqualTo("app3")
        payment.send(PaymentEvent.OpenApp(appWithTwoTargets))
        assertThat(openedTargetIds).containsExactly("app3b")

        installedTargetIds = setOf("app3a")
        payment.send(PaymentEvent.NotPaid)
        payment.send(PaymentEvent.OpenApp(appWithTwoTargets))
        assertThat(openedTargetIds).containsExactly("app3b", "app3a").inOrder()
    }

    @Test
    fun `changing the target opens the only installed one without a dialog`() = runTest {
        installedTargetIds = setOf("app3a")
        service.openedPaymentApps = OpenedPaymentApps(lastAppId = "app3", chosenTargetIds = mapOf("app3" to "app3b"))
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.ChangeTarget(appWithTwoTargets))
        assertThat(payment.state.targetQuestion).isNull()
        assertThat(openedTargetIds).containsExactly("app3a")
    }

    @Test
    fun `a long absence dismisses the target selection dialog`() = runTest {
        installedTargetIds = setOf("app3a", "app3b")
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.OpenApp(appWithTwoTargets))
        assertThat(payment.state.targetQuestion).isNotNull()
        payment.leaveFor(2.minutes)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Return)
        payment.send(PaymentEvent.NotPaid)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        assertThat(payment.state.targetQuestion).isNull()
    }

    @Test
    fun `a changed offer returns to the option list and clears the copied code`() = runTest {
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
    fun `after a change response, selecting a different amount displays a warning until the new code is copied`() = runTest {
        val payment = openWithCopiedCode()
        payment.meetChangedAmounts()
        payment.send(PaymentEvent.SelectOption(adultTickets))
        assertThat(payment.state.amountNotice).isEqualTo(AmountNotice.Changed(earlierMinor = 168_000))

        payment.send(PaymentEvent.CopyCode)
        assertThat(payment.state.amountNotice).isNull()

        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(childTickets))
        assertThat(payment.state.amountNotice).isEqualTo(AmountNotice.SelectedOther)
    }

    @Test
    fun `after a change response, selecting the same amount displays no warning until a different amount is selected`() = runTest {
        val payment = openWithCopiedCode()
        payment.meetChangedAmounts()
        payment.send(PaymentEvent.SelectOption(childTickets))
        assertThat(payment.state.code).isNotNull()
        assertThat(payment.state.amountNotice).isNull()

        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(adultTickets))
        assertThat(payment.state.amountNotice).isEqualTo(AmountNotice.Changed(earlierMinor = 168_000))
    }

    @Test
    fun `selecting another amount after a copy displays a notice until the new code is copied`() = runTest {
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
    fun `selecting the same amount again displays no notice regardless of the option`() = runTest {
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(childTickets))
        assertThat(payment.state.code).isNotNull()
        assertThat(payment.state.amountNotice).isNull()

        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(AN_OPTION_TO_TYPE))
        payment.send(PaymentEvent.ChangeAmount("1.680,00"))
        payment.send(PaymentEvent.ConfirmAmount)
        assertThat(payment.state.code).isNotNull()
        assertThat(payment.state.amountNotice).isNull()
    }

    @Test
    fun `a code displayed after a failed copy counts as copied for the amount notice`() = runTest {
        clipboard.canCopy = false
        val payment = openToPay()
        payment.send(PaymentEvent.CopyCode)
        payment.send(PaymentEvent.ToggleCode)
        payment.send(PaymentEvent.Back)
        payment.send(PaymentEvent.SelectOption(adultTickets))
        assertThat(payment.state.amountNotice).isEqualTo(AmountNotice.SelectedOther)
    }

    @Test
    fun `no notice is displayed for a previous code that was not copied`() = runTest {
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
    fun `the copied code remains in the clipboard until the next code request`() = runTest {
        val payment = openWithCopiedCode()
        payment.send(PaymentEvent.Back)
        assertThat(clipboard.code).isEqualTo("child")

        codes = { awaitCancellation() }
        payment.send(PaymentEvent.SelectOption(childTickets))
        assertThat(clipboard.code).isNull()
        assertThat(payment.state.copy).isEqualTo(CodeCopy.NotCopied)
    }

    @Test
    fun `a code request clears a code copied in an earlier sheet`() = runTest {
        openWithCopiedCode().close()
        assertThat(clipboard.code).isEqualTo("child")
        val payment = open()
        assertThat(clipboard.code).isEqualTo("child")
        payment.send(PaymentEvent.SelectOption(adultTickets))
        assertThat(clipboard.code).isNull()
    }

    @Test
    fun `going back cancels a pending code request`() = runTest {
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
    fun `a late response after going back is ignored`() = runTest {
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
    fun `a late change response after going back does not mark the copied amount as outdated`() = runTest {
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
    fun `a late response does not affect an option selected later`() = runTest {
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
    fun `a late response after closing the sheet does not navigate`() = runTest {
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
    fun `an expired code is removed and can be requested again`() = runTest {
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
    fun `a code that expired while the device slept is removed on return`() = runTest {
        val payment = openWithCopiedCode()
        payment.leaveFor(15.minutes)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Expired)
        assertThat(payment.state.code).isNull()
    }

    @Test
    fun `an expired code cannot be used even if the expiry timer has not fired`() = runTest {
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
    fun `an absence longer than one minute after copying displays the return step`() = runTest {
        val payment = openWithCopiedCode()
        payment.leaveFor(1.minutes)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
        payment.leaveFor(1.minutes + 1.milliseconds)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Return)
        assertThat(payment.state.code).isNotNull()
    }

    @Test
    fun `a long absence before copying the code retains the payment step`() = runTest {
        val payment = openToPay()
        payment.leaveFor(5.minutes)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Pay)
    }

    @Test
    fun `paying with another device displays the code without copying it`() = runTest {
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
    fun `a missing connection opens the connect prompt`() = runTest {
        offers = { ServiceAnswer.NotConnected }
        open().state
        assertThat(navigator.steps).containsExactly(Step.AskToConnect(target, ConnectReason.Pay))
    }

    @Test
    fun `an unavailable card closes the sheet`() = runTest {
        codes = { ServiceAnswer.NotAvailable }
        openToPay()
        assertThat(navigator.steps).containsExactly(Step.Close)
    }

    @Test
    fun `an unsupported payment sheet opens the payment page`() = runTest {
        sheets = { ServiceAnswer.NotAvailable }
        open().state
        assertThat(navigator.steps).containsExactly(Step.LeaveTo(A_PAY_URL))
    }

    @Test
    fun `a failed payment sheet request can be retried`() = runTest {
        sheets = { ServiceAnswer.Failed(retryAfter = null) }
        val payment = open()
        assertThat(payment.state.step).isEqualTo(PaymentStep.Unavailable)
        assertThat(payment.state.sheet).isNull()

        sheets = { ServiceAnswer.Success(aPaymentSheet()) }
        payment.send(PaymentEvent.Retry)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Choose)
    }

    @Test
    fun `failed offer and code requests can be retried`() = runTest {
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
        assertThat(codeRequests).containsExactly(CodeRequest(A_CARD_REF, "child", 168_000), CodeRequest(A_CARD_REF, "child", 168_000))
    }

    @Test
    fun `the card to pay first replaces the current card`() = runTest {
        offerCardToPayFirst()
        val payment = open()
        payment.send(PaymentEvent.PayFirstCard)
        assertThat(payment.state.step).isEqualTo(PaymentStep.Choose)
        assertThat(payment.state.offer?.payFirst).isNull()

        payment.send(PaymentEvent.SelectOption(childTickets))
        assertThat(codeRequests).containsExactly(CodeRequest("drawing", "child", 168_000))
        payment.close()
        // The payment can change the amounts of both cards.
        assertThat(refreshedRefs).containsExactly(A_CARD_REF, A_CARD_REF, "drawing").inOrder()
    }

    @Test
    fun `switching to the card to pay first retains the copied amount and clears the clipboard on the next code request`() = runTest {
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
    fun `closing the sheet retains the copied code in the clipboard`() = runTest {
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

    /** Advances the clock past the delay after a copy, during which app taps are ignored. */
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

    private fun OpenPayment.meetChangedAmounts() {
        val codesBefore = codes
        codes = { ServiceAnswer.Success(PaymentCodeAnswer.Changed("The amounts changed", aPaymentOffer())) }
        send(PaymentEvent.Back)
        send(PaymentEvent.SelectOption(childTickets))
        assertThat(state.step).isEqualTo(PaymentStep.Choose)
        codes = codesBefore
    }

    /** Simulates a layer that catches the cancellation and still returns a result. */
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

        /** Simulates device sleep. The clock advances but coroutine timers do not. */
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
