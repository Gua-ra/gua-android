/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.features.servicecards.api.card.CardIcon
import io.element.android.features.servicecards.api.payment.CardToPayFirst
import io.element.android.features.servicecards.api.payment.OptionAmount
import io.element.android.features.servicecards.api.payment.PaymentApp
import io.element.android.features.servicecards.api.payment.PaymentAppChoice
import io.element.android.features.servicecards.api.payment.PaymentBalance
import io.element.android.features.servicecards.api.payment.PaymentCodeAnswer
import io.element.android.features.servicecards.api.payment.PaymentNotice
import io.element.android.features.servicecards.api.payment.PaymentOffer
import io.element.android.features.servicecards.api.payment.PaymentOption
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.features.servicecards.api.payment.PaymentSheetText
import io.element.android.features.servicecards.api.payment.PaymentSheetTexts
import io.element.android.features.servicecards.api.payment.PaymentStanding
import io.element.android.features.servicecards.api.payment.PaymentTarget
import io.element.android.features.servicecards.api.payment.PaymentWarning
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import java.util.Currency
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

private const val AN_AMOUNT = 159_000L
private const val EVERYTHING = 435_000L

internal class PaymentStatePreviewParam : PreviewParameterProvider<PaymentState> {
    override val values: Sequence<PaymentState>
        get() = sequenceOf(
            // Choose
            aPaymentState(step = PaymentStep.Choose),
            aPaymentState(
                step = PaymentStep.Choose,
                offer = aPaymentOffer(
                    warning = PaymentWarning(
                        text = "You already sent a receipt. It is being checked. Send another one only if you made another payment.",
                        action = "Send a receipt",
                    ),
                    payFirst = CardToPayFirst("drawing", "Drawing class fills up first. Pay for it before this one.", "Open Drawing class"),
                ),
            ),
            aPaymentState(
                step = PaymentStep.Choose,
                offer = aPaymentOffer(notice = PaymentNotice(CardIcon.Info, "Your tickets are held until tomorrow.")),
                changeMessage = "The amounts changed while you were choosing. Look at them again.",
            ),
            // Another amount
            aPaymentState(step = PaymentStep.Amount, option = AN_OPTION_TO_TYPE),
            aPaymentState(step = PaymentStep.Amount, option = AN_OPTION_TO_TYPE, amountText = "1.000,00"),
            aPaymentState(step = PaymentStep.Amount, option = AN_OPTION_TO_TYPE, amountText = "4.000,00"),
            // Pay
            aPaymentState(step = PaymentStep.Pay, option = aChildTicket()),
            aPaymentStateToPay(),
            aPaymentStateToPay().copy(copy = CodeCopy.Copied),
            aPaymentStateToPay().copy(copy = CodeCopy.Copied, lastAppId = "app2", chosenTargetIds = persistentMapOf("app1" to "app1b")),
            aPaymentStateToPay().copy(amountNotice = AmountNotice.Changed(earlierMinor = EVERYTHING)),
            aPaymentStateToPay(note = "This receipt will be checked by hand.").copy(isCopyFirstShown = true),
            aPaymentStateToPay().copy(copy = CodeCopy.Failed),
            aPaymentStateToPay().copy(copy = CodeCopy.Failed, isCodeShown = true, wasCodeShown = true),
            aPaymentStateToPay().withAppFailure(isMissing = false),
            aPaymentStateToPay().withAppFailure(isMissing = true),
            // Another device
            aPaymentStateToPay().copy(step = PaymentStep.OtherDevice),
            // Return
            aPaymentStateToPay().copy(step = PaymentStep.Return),
            aPaymentStateToPay(note = "This receipt will be checked by hand.").copy(step = PaymentStep.Return),
            aPaymentStateToPay().copy(step = PaymentStep.Expired, code = null),
            // Nothing to choose
            aPaymentState(step = PaymentStep.Loading),
            aPaymentState(step = PaymentStep.Loading, sheet = null, offer = null),
            aPaymentState(step = PaymentStep.Unavailable),
            aPaymentState(step = PaymentStep.Unavailable, sheet = null, offer = null),
            aPaymentState(
                step = PaymentStep.Settled,
                offer = aPaymentOffer(standing = PaymentStanding.Paid, message = "This class is booked", detail = "Nothing else to pay."),
            ),
            aPaymentState(
                step = PaymentStep.Settled,
                offer = aPaymentOffer(
                    standing = PaymentStanding.Review,
                    message = "Ask before you pay",
                    detail = "One booking is being checked, so the places may change.",
                ),
            ),
            // Less than what is open
            aSmallerPaymentState(details = null),
            aSmallerPaymentState(),
            aSmallerPaymentState().copy(step = PaymentStep.OtherDevice),
            aSmallerPaymentState().copy(amountNotice = AmountNotice.SelectedOther, lastAppId = "app4"),
        )
}

internal class LargeTextPaymentStatePreviewParam : PreviewParameterProvider<PaymentState> {
    override val values: Sequence<PaymentState>
        get() = sequenceOf(
            aPaymentState(step = PaymentStep.Choose),
            aPaymentStateToPay(),
            aPaymentStateToPay().copy(copy = CodeCopy.Copied, lastAppId = "app2", chosenTargetIds = persistentMapOf("app1" to "app1b")),
            aPaymentStateToPay().copy(step = PaymentStep.Return),
            aSmallerPaymentState(),
            aSmallerPaymentState().copy(step = PaymentStep.OtherDevice),
            aSmallerPaymentState().copy(amountNotice = AmountNotice.SelectedOther, lastAppId = "app4"),
        )
}

internal fun aPaymentState(
    step: PaymentStep = PaymentStep.Loading,
    sheet: PaymentSheet? = aPaymentSheet(),
    offer: PaymentOffer? = aPaymentOffer(),
    changeMessage: String? = null,
    option: PaymentOption? = null,
    amountText: String = "",
    details: PaymentDetails? = null,
    code: PaymentCode? = null,
    eventSink: (PaymentEvent) -> Unit = {},
) = initialPaymentState(title = "Pottery class", eventSink = eventSink).copy(
    step = step,
    sheet = sheet,
    offer = offer,
    updatedTime = "14:32",
    changeMessage = changeMessage,
    option = option,
    amountText = amountText,
    details = details,
    code = code,
)

internal fun aPaymentStateToPay(note: String? = null, eventSink: (PaymentEvent) -> Unit = {}): PaymentState {
    val issued = anIssuedCode(note = note)
    return aPaymentState(
        step = PaymentStep.Pay,
        option = aChildTicket(),
        details = issued.details(),
        code = PaymentCode(issued.code),
        eventSink = eventSink,
    )
}

/** Pays 500,00 of the 1.590,00 that are open. The code is requested as long as [details] are null. */
internal fun aSmallerPaymentState(
    details: PaymentDetails? = anIssuedCode(minor = 50_000, balance = PaymentBalance(open = AN_AMOUNT, after = 109_000)).details(),
) = aPaymentState(
    step = PaymentStep.Pay,
    option = AN_OPTION_TO_TYPE,
    amountText = "500,00",
    details = details,
    code = details?.let { PaymentCode(anIssuedCode().code) },
)

private fun PaymentState.withAppFailure(isMissing: Boolean): PaymentState {
    val app = checkNotNull(sheet).apps.last()
    return copy(
        copy = CodeCopy.Copied,
        appFailure = PaymentAppFailure(
            text = if (isMissing) app.missingText else app.failedText,
            isMissing = isMissing,
            storeTarget = app.targets.first(),
        ),
    )
}

internal fun aPaymentStateWithQuestion(): PaymentState {
    val state = aPaymentStateToPay().copy(copy = CodeCopy.Copied)
    val app = checkNotNull(state.sheet).apps.first()
    return state.copy(targetQuestion = PaymentTargetQuestion(app = app, targets = app.targets))
}

internal fun anIssuedCode(
    code: String = "EXAMPLE-0000-1111-2222-3333-4444-5555-6666-7777-8888",
    minor: Long = AN_AMOUNT,
    balance: PaymentBalance? = null,
    showFor: Duration = 15.minutes,
    note: String? = null,
) = PaymentCodeAnswer.Issued(
    code = code,
    minor = minor,
    payeeName = "Craft Studio",
    payeeBank = "Example Bank",
    reference = "Pottery class · child tickets",
    balance = balance,
    showFor = showFor,
    note = note,
)

internal fun aChildTicket(minor: Long = AN_AMOUNT) = PaymentOption(
    id = "child",
    label = "Child tickets",
    detail = "Ages 6 to 12",
    amount = OptionAmount.Fixed(minor),
    note = null,
)

internal val AN_OPTION_TO_TYPE = PaymentOption(
    id = "other",
    label = "Another amount",
    detail = "You choose how much to pay now",
    amount = OptionAmount.Chosen(min = 1, max = AN_AMOUNT),
    note = null,
)

internal fun aPaymentOffer(
    standing: PaymentStanding = PaymentStanding.Open,
    message: String? = null,
    detail: String? = null,
    notice: PaymentNotice? = null,
    warning: PaymentWarning? = null,
    options: List<PaymentOption> = listOf(
        aChildTicket(),
        PaymentOption("adults", "Adult tickets", null, OptionAmount.Fixed(276_000), "The receipt will be checked by hand."),
        PaymentOption("all", "All tickets", "Adults and children", OptionAmount.Fixed(EVERYTHING), null),
        AN_OPTION_TO_TYPE,
    ),
    payFirst: CardToPayFirst? = null,
) = PaymentOffer(
    standing = standing,
    title = "Pottery class",
    message = message,
    detail = detail,
    notice = notice,
    warning = warning,
    options = options.toImmutableList(),
    payFirst = payFirst,
)

internal fun aPaymentSheet(apps: List<PaymentApp> = somePaymentApps()) = PaymentSheet(
    locale = Locale.forLanguageTag("pt-BR"),
    currency = Currency.getInstance("BRL"),
    texts = PaymentSheetTexts(
        values = PaymentSheetText.entries.associateWith { TEXTS[it] ?: it.key }.toImmutableMap(),
        selectedOther = "You chose another amount. Copy the new code before you open the bank.",
    ),
    apps = apps.toImmutableList(),
)

internal fun somePaymentApps(): List<PaymentApp> = listOf(
    aPaymentApp(id = "app1", name = "Example Bank", targetIds = listOf("app1a", "app1b")),
    aPaymentApp(id = "app2", name = "Other Bank", background = 0xFF1B2A6B.toInt()),
    aPaymentApp(id = "app3", name = "Third Bank", background = 0xFFB3261E.toInt()),
    aPaymentApp(id = "app4", name = "Fourth Bank"),
)

internal fun aPaymentApp(
    id: String,
    name: String = "Example Bank",
    background: Int? = null,
    targetIds: List<String> = listOf("${id}a"),
) = PaymentApp(
    id = id,
    name = name,
    logo = null,
    darkLogo = null,
    background = background,
    failedText = "$name did not open. Open it from the home screen.",
    missingText = "$name was not found on this phone. Choose another one or open your bank’s own app.",
    choice = PaymentAppChoice(title = "Which $name app do you use?", message = "Both are on this phone.", switchText = "Use the other $name app")
        .takeIf { targetIds.size > 1 },
    targets = targetIds.map { targetId ->
        PaymentTarget(
            id = targetId,
            name = if (targetId.endsWith("a")) name else "$name Business",
            detail = null,
            packageNames = persistentListOf("org.example.$targetId"),
            playStoreId = "org.example.$targetId",
        )
    }.toImmutableList(),
)

private val TEXTS = mapOf(
    PaymentSheetText.Title to "Pay",
    PaymentSheetText.Choose to "What do you want to pay?",
    PaymentSheetText.ChooseLoading to "Reading the current amounts…",
    PaymentSheetText.Updated to "Amounts updated today at {time}.",
    PaymentSheetText.AmountTitle to "How much do you want to pay now?",
    PaymentSheetText.AmountTitleShort to "How much do you want to pay?",
    PaymentSheetText.AmountHint to "Up to {max}.",
    PaymentSheetText.AmountTooHigh to "The most you can pay is {max}.",
    PaymentSheetText.Continue to "Continue",
    PaymentSheetText.PayLabel to "To pay",
    PaymentSheetText.PayeeLabel to "Recipient",
    PaymentSheetText.BalanceLabel to "Current balance",
    PaymentSheetText.AfterLabel to "Balance after this payment",
    PaymentSheetText.AfterNote to "This balance only counts once the payment is made and recorded.",
    PaymentSheetText.StepCopy to "Copy the code",
    PaymentSheetText.Copy to "Copy the code",
    PaymentSheetText.Copying to "Getting the code…",
    PaymentSheetText.Copied to "Code copied",
    PaymentSheetText.CopyAgain to "Copy again",
    PaymentSheetText.CopyFailed to "Couldn’t copy. Try again.",
    PaymentSheetText.ShowCode to "Show the code",
    PaymentSheetText.HideCode to "Hide the code",
    PaymentSheetText.HoldToCopy to "Touch and hold the code to copy it.",
    PaymentSheetText.Changed to "The amount changed. Copy the new code. Don’t use the earlier one, of {amount}.",
    PaymentSheetText.CopyFirst to "Copy the code before you open the app.",
    PaymentSheetText.StepOpen to "Open your bank’s app",
    PaymentSheetText.Paste to "Choose the option to pay with a code and paste it.",
    PaymentSheetText.PasteAfterManualCopy to "After you copy the code, open the app and paste it.",
    PaymentSheetText.Check to "Check the recipient and the amount before you confirm.",
    PaymentSheetText.After to "After you pay, save the receipt and come back to send it.",
    PaymentSheetText.LastOpened to "Opened last time",
    PaymentSheetText.StoreAndroid to "See it in the store",
    PaymentSheetText.OtherDevice to "Pay with another device",
    PaymentSheetText.OtherDeviceDetail to "Read the QR code with another phone",
    PaymentSheetText.Scan to "Open the bank’s app on another device and read the QR code.",
    PaymentSheetText.ReturnTitle to "Did you pay?",
    PaymentSheetText.ReturnAmountLabel to "Amount of the code",
    PaymentSheetText.ReturnText to "Send the receipt you saved in this chat. The balance only changes after the receipt is recorded.",
    PaymentSheetText.ReturnTextManual to "Send the receipt you saved in this chat. It will be checked by hand.",
    PaymentSheetText.SendReceipt to "Send the receipt",
    PaymentSheetText.NotPaid to "I haven’t paid yet",
    PaymentSheetText.Expired to "The code is no longer shown here. If you paid, send the receipt. If not, get a new code and don’t use the earlier one.",
    PaymentSheetText.NewCode to "Get a new code",
    PaymentSheetText.UnavailableTitle to "Couldn’t get the current amount",
    PaymentSheetText.UnavailableText to "Try again in a few minutes.",
    PaymentSheetText.Retry to "Try again",
    PaymentSheetText.OpenPortal to "Open the portal",
    PaymentSheetText.Back to "Back",
    PaymentSheetText.Close to "Close",
    PaymentSheetText.Cancel to "Cancel",
)
