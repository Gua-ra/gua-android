/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import io.element.android.features.servicecards.api.payment.OptionAmount
import io.element.android.features.servicecards.api.payment.PaymentApp
import io.element.android.features.servicecards.api.payment.PaymentBalance
import io.element.android.features.servicecards.api.payment.PaymentCodeAnswer
import io.element.android.features.servicecards.api.payment.PaymentOffer
import io.element.android.features.servicecards.api.payment.PaymentOption
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.features.servicecards.api.payment.PaymentTarget
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf

data class PaymentState(
    /** The title of the card, shown until the offer has its own. Null when another card is being read. */
    val title: String?,
    val step: PaymentStep,
    /** Null until the texts arrive. Every step but [PaymentStep.Loading] and [PaymentStep.Unavailable] has them. */
    val sheet: PaymentSheet?,
    val offer: PaymentOffer?,
    /** When the offer was read. */
    val updatedTime: String,
    /** What the service changed while the person was choosing. */
    val changeMessage: String?,
    val option: PaymentOption?,
    val amountText: String,
    val details: PaymentDetails?,
    /** Null while it is requested, and gone as soon as it may no longer be used. */
    val code: PaymentCode?,
    val copy: CodeCopy,
    val isCodeShown: Boolean,
    /** Stays true after the code was hidden again. */
    val wasCodeShown: Boolean,
    val amountNotice: AmountNotice?,
    val isCopyFirstShown: Boolean,
    val appFailure: PaymentAppFailure?,
    /** Goes up with each tap on an app that a notice answers, as the notice may be out of view. */
    val noticeCount: Int,
    val targetQuestion: PaymentTargetQuestion?,
    val lastAppId: String?,
    val chosenTargetIds: ImmutableMap<String, String>,
    val eventSink: (PaymentEvent) -> Unit,
) {
    val canGoBack: Boolean get() = step == PaymentStep.Amount || step == PaymentStep.Pay || step == PaymentStep.OtherDevice

    private val chosenAmount: OptionAmount.Chosen? get() = option?.amount as? OptionAmount.Chosen

    val maxMinor: Long get() = chosenAmount?.max ?: 0

    private val typedMinor: Long? get() = sheet?.parse(amountText)

    val isAmountTooHigh: Boolean get() = typedMinor?.let { it > maxMinor } == true

    /** The amount to request a code for, or null while there is none. */
    val minor: Long? get() = when (val amount = option?.amount) {
        is OptionAmount.Fixed -> amount.minor
        is OptionAmount.Chosen -> typedMinor?.takeIf { it in amount.min..amount.max }
        null -> null
    }

    /** Whether something stays open after this payment. A typed amount tells before the service has answered how much. */
    val leavesBalance: Boolean get() = if (details == null) chosenAmount != null && minor != maxMinor else details.balance != null

    /** After a failed copy the code can only be taken by hand, so it must have been on screen. */
    val hasCodeToPaste: Boolean get() = copy == CodeCopy.Copied || copy == CodeCopy.Failed && wasCodeShown

    /** Whether the person took the code that is on screen now. */
    val canHavePaid: Boolean get() = when (step) {
        PaymentStep.Pay -> copy == CodeCopy.Copied || wasCodeShown
        PaymentStep.OtherDevice -> true
        else -> false
    }

    /** The app the person chose where one name stands for two, or null. */
    fun chosenTarget(app: PaymentApp): PaymentTarget? {
        if (app.choice == null) return null
        return app.targets.find { it.id == chosenTargetIds[app.id] }
    }
}

/** Before anything is known but the title of the card. */
internal fun initialPaymentState(title: String?, eventSink: (PaymentEvent) -> Unit) = PaymentState(
    title = title,
    step = PaymentStep.Loading,
    sheet = null,
    offer = null,
    updatedTime = "",
    changeMessage = null,
    option = null,
    amountText = "",
    details = null,
    code = null,
    copy = CodeCopy.NotCopied,
    isCodeShown = false,
    wasCodeShown = false,
    amountNotice = null,
    isCopyFirstShown = false,
    appFailure = null,
    noticeCount = 0,
    targetQuestion = null,
    lastAppId = null,
    chosenTargetIds = persistentMapOf(),
    eventSink = eventSink,
)

enum class PaymentStep {
    Loading,
    Unavailable,

    /** Nothing to pay now, because it is paid or being checked. */
    Settled,
    Choose,
    Amount,
    Pay,
    OtherDevice,

    /** Asks whether the person paid. Nothing here says that a payment arrived. */
    Return,
    Expired,
}

enum class CodeCopy { NotCopied, Copied, Failed }

/** Why the code pays another amount than the last one the person copied. */
@Immutable
sealed interface AmountNotice {
    data class Changed(val earlierMinor: Long) : AmountNotice

    data object SelectedOther : AmountNotice
}

/** Kept in memory only, and its printed form hides it. */
@JvmInline
value class PaymentCode(val value: String) {
    override fun toString(): String = "PaymentCode(redacted)"
}

/** What a code pays. It stays on screen after the code itself is gone. */
@Immutable
data class PaymentDetails(
    val minor: Long,
    val payeeName: String,
    val payeeBank: String,
    val reference: String,
    val balance: PaymentBalance?,
    val note: String?,
)

fun PaymentCodeAnswer.Issued.details() = PaymentDetails(
    minor = minor,
    payeeName = payeeName,
    payeeBank = payeeBank,
    reference = reference,
    balance = balance,
    note = note,
)

@Immutable
data class PaymentAppFailure(
    val text: String,
    /** Whether none of its apps is on this phone. An installed one may also refuse to open. */
    val isMissing: Boolean,
    /** What the store can show, or null. */
    val storeTarget: PaymentTarget?,
)

/** One name stands for two installed apps, and only the person knows which one they use. */
@Immutable
data class PaymentTargetQuestion(
    val app: PaymentApp,
    val targets: ImmutableList<PaymentTarget>,
    /** The icons this phone shows for them, by the id of the target. */
    val icons: ImmutableMap<String, ImageBitmap> = persistentMapOf(),
)
