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
    /** Service card title, displayed until [offer] is loaded. Null after switching to the card that must be paid first. */
    val title: String?,
    val step: PaymentStep,
    /** Null until loaded. Required by every step except [PaymentStep.Loading] and [PaymentStep.Unavailable]. */
    val sheet: PaymentSheet?,
    val offer: PaymentOffer?,
    val updatedTime: String,
    val changeMessage: String?,
    val option: PaymentOption?,
    val amountText: String,
    val details: PaymentDetails?,
    /** Null while the code is requested and after it expires. */
    val code: PaymentCode?,
    val copy: CodeCopy,
    val isCodeShown: Boolean,
    /** Stays true after the code is hidden again. */
    val wasCodeShown: Boolean,
    val amountNotice: AmountNotice?,
    val isCopyFirstShown: Boolean,
    val appFailure: PaymentAppFailure?,
    /** Incremented each time the copy reminder or an app failure is displayed, which scrolls it into view again. */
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

    val minor: Long? get() = when (val amount = option?.amount) {
        is OptionAmount.Fixed -> amount.minor
        is OptionAmount.Chosen -> typedMinor?.takeIf { it in amount.min..amount.max }
        null -> null
    }

    val leavesBalance: Boolean get() = if (details == null) chosenAmount != null && minor != maxMinor else details.balance != null

    /** After a failed copy, requires that the code was displayed for manual copying. */
    val hasCodeToPaste: Boolean get() = copy == CodeCopy.Copied || copy == CodeCopy.Failed && wasCodeShown

    val canHavePaid: Boolean get() = when (step) {
        PaymentStep.Pay -> copy == CodeCopy.Copied || wasCodeShown
        PaymentStep.OtherDevice -> true
        else -> false
    }

    fun chosenTarget(app: PaymentApp): PaymentTarget? {
        if (app.choice == null) return null
        return app.targets.find { it.id == chosenTargetIds[app.id] }
    }
}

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

    /** The card is paid or under review. */
    Settled,
    Choose,
    Amount,
    Pay,
    OtherDevice,

    /** The app cannot verify the payment and must not present it as confirmed. */
    Return,
    Expired,
}

enum class CodeCopy { NotCopied, Copied, Failed }

@Immutable
sealed interface AmountNotice {
    data class Changed(val earlierMinor: Long) : AmountNotice

    data object SelectedOther : AmountNotice
}

/** Must not be persisted or logged. */
@JvmInline
value class PaymentCode(val value: String) {
    override fun toString(): String = "PaymentCode(redacted)"
}

/** Retained after the code expires because the expired step displays them. */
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
    val isMissing: Boolean,
    val storeTarget: PaymentTarget?,
)

@Immutable
data class PaymentTargetQuestion(
    val app: PaymentApp,
    val targets: ImmutableList<PaymentTarget>,
    /** Launcher icons keyed by target ID. */
    val icons: ImmutableMap<String, ImageBitmap> = persistentMapOf(),
)
