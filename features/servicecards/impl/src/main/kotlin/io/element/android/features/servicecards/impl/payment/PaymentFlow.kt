/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.element.android.features.servicecards.api.PaymentAppLauncher
import io.element.android.features.servicecards.api.ServiceAnswer
import io.element.android.features.servicecards.api.ServiceCardService
import io.element.android.features.servicecards.api.payment.OptionAmount
import io.element.android.features.servicecards.api.payment.PaymentApp
import io.element.android.features.servicecards.api.payment.PaymentCodeAnswer
import io.element.android.features.servicecards.api.payment.PaymentOffer
import io.element.android.features.servicecards.api.payment.PaymentOption
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.features.servicecards.api.payment.PaymentStanding
import io.element.android.features.servicecards.api.payment.PaymentTarget
import io.element.android.features.servicecards.api.sheet.ConnectReason
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetTarget
import io.element.android.features.servicecards.impl.sheet.ServiceCardSheetNavigator
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/** The steps of one opening of the payment sheet. Everything it holds is gone when the sheet closes, except the copied code. */
internal class PaymentFlow(
    target: ServiceCardSheetTarget,
    private val navigator: ServiceCardSheetNavigator,
    private val service: ServiceCardService,
    private val launcher: PaymentAppLauncher,
    private val clipboard: PaymentCodeClipboard,
    private val clock: SystemClock,
    private val scope: CoroutineScope,
    private val sessionCoroutineScope: CoroutineScope,
) {
    var state by mutableStateOf(initialPaymentState(title = target.title, eventSink = ::handleEvent))
        private set

    private val source = target.source
    private val firstRef = target.ref

    /** Changes when the person goes on to another card. */
    private var target = target
    private var request: Job? = null
    private var expiry: Job? = null
    private var codeExpiresAt: Long? = null

    /** By the button, or possibly by hand. */
    private var lastCopy: CopiedAmount? = null
    private var copiedAt: Long? = null
    private var leftAt: Long? = null

    fun start() {
        scope.launch {
            val opened = service.openedPaymentApps(source)
            state = state.copy(lastAppId = opened.lastAppId, chosenTargetIds = opened.chosenTargetIds.toImmutableMap())
        }
        refreshCard(firstRef)
        load()
    }

    /** The copied code stays in the clipboard, because the person may be on the way to pay. */
    fun stop() {
        dropCode()
        setOf(firstRef, target.ref).forEach(::refreshCard)
    }

    fun onLeave() {
        leftAt = clock.epochMillis()
    }

    fun onReturn() {
        val absence = leftAt?.let { clock.epochMillis() - it } ?: 0
        leftAt = null
        expireIfOver()
        if (absence > LONG_ABSENCE_MILLIS && state.canHavePaid) {
            state = state.copy(step = PaymentStep.Return, targetQuestion = null)
        }
    }

    private fun handleEvent(event: PaymentEvent) {
        expireIfOver()
        when (event) {
            is PaymentEvent.SelectOption -> select(event.option)
            is PaymentEvent.ChangeAmount -> state = state.copy(amountText = event.text.take(MAX_AMOUNT_LENGTH))
            PaymentEvent.ConfirmAmount -> if (state.step == PaymentStep.Amount) requestCode()
            PaymentEvent.PayFirstCard -> payFirstCard()
            PaymentEvent.CopyCode -> copyCode()
            PaymentEvent.ToggleCode -> toggleCode()
            is PaymentEvent.OpenApp -> openApp(event.app)
            is PaymentEvent.ChooseTarget -> chooseTarget(event.target)
            is PaymentEvent.ChangeTarget -> changeTarget(event.app)
            PaymentEvent.DismissTargetQuestion -> state = state.copy(targetQuestion = null)
            PaymentEvent.OpenStore -> state.appFailure?.storeTarget?.let(launcher::openStore)
            PaymentEvent.PayWithOtherDevice -> payWithOtherDevice()
            PaymentEvent.NotPaid -> if (state.step == PaymentStep.Return) state = state.copy(step = PaymentStep.Pay)
            PaymentEvent.RequestNewCode -> if (state.step == PaymentStep.Expired) requestCode()
            PaymentEvent.SendReceipt -> navigator.sendReceipt()
            PaymentEvent.OpenPortal -> navigator.leaveTo(target.detailsUrl ?: target.payUrl)
            PaymentEvent.Retry -> retry()
            PaymentEvent.Back -> goBack()
        }
    }

    private fun refreshCard(ref: String) {
        sessionCoroutineScope.launch { service.refresh(source, ref) }
    }

    private fun load() {
        state = state.copy(step = PaymentStep.Loading, changeMessage = null, option = null)
        startRequest {
            coroutineScope {
                val offer = async { awaitAnswer { service.paymentOffer(source, target.ref) } }
                if (state.sheet == null) {
                    val sheet = readSheet()
                    if (sheet == null) {
                        offer.cancel()
                        return@coroutineScope
                    }
                    state = state.copy(sheet = sheet)
                }
                when (val answer = offer.await()) {
                    is ServiceAnswer.Success -> show(answer.value)
                    else -> onNoAnswer(answer)
                }
            }
        }
    }

    /** Null when there are no texts to go on with. */
    private suspend fun readSheet(): PaymentSheet? {
        when (val answer = awaitAnswer { service.paymentSheet(source) }) {
            is ServiceAnswer.Success -> return answer.value
            ServiceAnswer.NotAvailable -> navigator.leaveTo(target.payUrl)
            else -> onNoAnswer(answer)
        }
        return null
    }

    private fun onNoAnswer(answer: ServiceAnswer<*>) {
        when (answer) {
            ServiceAnswer.NotConnected -> navigator.askToConnect(target, ConnectReason.Pay)
            // The card already says that it is no longer there.
            ServiceAnswer.NotAvailable -> navigator.close()
            is ServiceAnswer.Failed,
            is ServiceAnswer.Success -> state = state.copy(step = PaymentStep.Unavailable)
        }
    }

    private fun retry() {
        if (state.step != PaymentStep.Unavailable) return
        if (state.minor == null) load() else requestCode()
    }

    /** The service takes one payment request per card at a time, so the one before has to end first. */
    private fun startRequest(block: suspend () -> Unit) {
        val previous = request
        request = scope.launch {
            previous?.cancelAndJoin()
            block()
        }
    }

    /** A layer below may catch the cancellation and still answer a request that was given up. */
    private suspend fun <T> awaitAnswer(request: suspend () -> ServiceAnswer<T>): ServiceAnswer<T> {
        val answer = request()
        currentCoroutineContext().ensureActive()
        return answer
    }

    private fun show(offer: PaymentOffer, changeMessage: String? = null) {
        state = state.copy(
            step = if (offer.standing == PaymentStanding.Open) PaymentStep.Choose else PaymentStep.Settled,
            offer = offer,
            updatedTime = state.sheet?.formatTime(clock.epochMillis()).orEmpty(),
            changeMessage = changeMessage,
            option = null,
        )
    }

    private fun payFirstCard() {
        val payFirst = state.offer?.payFirst?.takeIf { state.step == PaymentStep.Choose } ?: return
        target = target.copy(ref = payFirst.ref)
        state = state.copy(title = null, offer = null)
        load()
    }

    private fun select(option: PaymentOption) {
        if (state.step != PaymentStep.Choose) return
        state = state.copy(option = option, amountText = "")
        when (option.amount) {
            is OptionAmount.Fixed -> requestCode()
            is OptionAmount.Chosen -> state = state.copy(step = PaymentStep.Amount)
        }
    }

    private fun requestCode() {
        val ref = target.ref
        val optionId = state.option?.id ?: return
        val minor = state.minor ?: return
        dropCode()
        clipboard.clear()
        state = state.copy(step = PaymentStep.Pay, details = null)
        startRequest {
            when (val answer = awaitAnswer { service.paymentCode(source, ref, optionId, minor) }) {
                is ServiceAnswer.Success -> when (val result = answer.value) {
                    is PaymentCodeAnswer.Issued -> show(result)
                    is PaymentCodeAnswer.Changed -> {
                        lastCopy = lastCopy?.copy(isOutdated = true)
                        show(result.offer, changeMessage = result.message)
                    }
                }
                else -> onNoAnswer(answer)
            }
        }
    }

    private fun show(issued: PaymentCodeAnswer.Issued) {
        state = state.copy(
            details = issued.details(),
            code = PaymentCode(issued.code),
            amountNotice = lastCopy?.noticeFor(issued.minor),
        )
        codeExpiresAt = clock.epochMillis() + issued.showFor.inWholeMilliseconds
        expiry = scope.launch {
            delay(issued.showFor)
            expire()
        }
    }

    private fun copyCode() {
        val code = state.code?.takeIf { state.step == PaymentStep.Pay } ?: return
        val expiresAt = codeExpiresAt ?: return
        copiedAt = clock.epochMillis()
        state = if (clipboard.copy(code.value, expiresAt)) {
            state.copy(copy = CodeCopy.Copied, isCopyFirstShown = false, isCodeShown = false, amountNotice = null)
        } else {
            state.copy(copy = CodeCopy.Failed, isCopyFirstShown = false)
        }
        rememberCopy()
    }

    private fun toggleCode() {
        if (state.code == null) return
        val isShown = !state.isCodeShown
        state = state.copy(isCodeShown = isShown, wasCodeShown = state.wasCodeShown || isShown)
        rememberCopy()
    }

    private fun rememberCopy() {
        if (state.hasCodeToPaste) lastCopy = CopiedAmount(minor = state.details?.minor ?: return)
    }

    private fun payWithOtherDevice() {
        if (state.step != PaymentStep.Pay || state.code == null) return
        state = state.copy(step = PaymentStep.OtherDevice, isCodeShown = false, isCopyFirstShown = false, appFailure = null)
    }

    /** The timer stands still while the phone sleeps, so a return or a tap may come before it. */
    private fun expireIfOver() {
        if (codeExpiresAt?.let { it <= clock.epochMillis() } == true) expire()
    }

    private fun expire() {
        if (state.code == null) return
        dropCode()
        state = state.copy(step = PaymentStep.Expired)
    }

    private fun dropCode() {
        expiry?.cancel()
        codeExpiresAt = null
        state = state.copy(
            code = null,
            copy = CodeCopy.NotCopied,
            isCodeShown = false,
            wasCodeShown = false,
            amountNotice = null,
            isCopyFirstShown = false,
            appFailure = null,
            targetQuestion = null,
        )
    }

    private fun openApp(app: PaymentApp) {
        if (!canOpenApps()) return
        state = state.copy(appFailure = null)
        val installed = installedTargets(app)
        val chosen = state.chosenTarget(app)?.takeIf { it in installed }
        when {
            installed.isEmpty() -> showFailure(
                PaymentAppFailure(app.missingText, isMissing = true, storeTarget = app.targets.find { it.playStoreId != null })
            )
            chosen != null -> open(app, chosen)
            installed.size == 1 -> open(app, installed.single())
            else -> askForTarget(app, installed)
        }
    }

    private fun changeTarget(app: PaymentApp) {
        val installed = installedTargets(app)
        // Without a second app to change to, the button does what the app's own does.
        if (installed.size < 2) return openApp(app)
        if (canOpenApps()) askForTarget(app, installed)
    }

    private fun canOpenApps(): Boolean {
        if (state.step != PaymentStep.Pay || state.code == null) return false
        // The second half of a double tap on the copy button must not open an app.
        if (copiedAt?.let { clock.epochMillis() - it in 0 until COPY_PAUSE_MILLIS } == true) return false
        if (state.copy == CodeCopy.Copied) return true
        state = state.copy(isCopyFirstShown = true, appFailure = null, noticeCount = state.noticeCount + 1)
        return false
    }

    private fun installedTargets(app: PaymentApp): List<PaymentTarget> = app.targets.filter(launcher::isInstalled)

    private fun askForTarget(app: PaymentApp, targets: List<PaymentTarget>) {
        state = state.copy(targetQuestion = PaymentTargetQuestion(app, targets.toImmutableList()))
        scope.launch {
            val icons = targets.mapNotNull { target -> launcher.icon(target)?.let { target.id to it } }.toMap().toImmutableMap()
            val question = state.targetQuestion?.takeIf { it.app == app } ?: return@launch
            state = state.copy(targetQuestion = question.copy(icons = icons))
        }
    }

    private fun chooseTarget(target: PaymentTarget) {
        val app = state.targetQuestion?.app ?: return
        state = state.copy(targetQuestion = null, chosenTargetIds = (state.chosenTargetIds + (app.id to target.id)).toImmutableMap())
        open(app, target)
    }

    private fun open(app: PaymentApp, target: PaymentTarget) {
        if (!launcher.open(target)) {
            showFailure(PaymentAppFailure(app.failedText, isMissing = false, storeTarget = target.takeIf { it.playStoreId != null }))
            return
        }
        state = state.copy(step = PaymentStep.Return, lastAppId = app.id)
        // The sheet may close before this is written.
        sessionCoroutineScope.launch { service.setPaymentAppOpened(source, app.id, chosenTargetId = state.chosenTargetIds[app.id]) }
    }

    private fun showFailure(failure: PaymentAppFailure) {
        state = state.copy(appFailure = failure, noticeCount = state.noticeCount + 1)
    }

    private fun goBack() {
        when (state.step) {
            PaymentStep.Amount -> state = state.copy(step = PaymentStep.Choose, option = null)
            PaymentStep.Pay -> {
                request?.cancel()
                dropCode()
                state = if (state.option?.amount is OptionAmount.Chosen) {
                    state.copy(step = PaymentStep.Amount)
                } else {
                    state.copy(step = PaymentStep.Choose, option = null)
                }
            }
            PaymentStep.OtherDevice -> state = state.copy(step = PaymentStep.Pay, isCodeShown = false)
            else -> Unit
        }
    }

    /** Outdated once the service has answered that the amounts changed. */
    private data class CopiedAmount(val minor: Long, val isOutdated: Boolean = false) {
        fun noticeFor(newMinor: Long): AmountNotice? = when {
            newMinor == minor -> null
            isOutdated -> AmountNotice.Changed(earlierMinor = minor)
            else -> AmountNotice.SelectedOther
        }
    }

    private companion object {
        val LONG_ABSENCE_MILLIS = 60.seconds.inWholeMilliseconds
        val COPY_PAUSE_MILLIS = 1.seconds.inWholeMilliseconds
        const val MAX_AMOUNT_LENGTH = 15
    }
}
