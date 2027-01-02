/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.ui

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.features.servicecards.api.card.CardContent
import io.element.android.features.servicecards.api.card.CardEyebrow
import io.element.android.features.servicecards.api.card.CardIcon
import io.element.android.features.servicecards.api.card.CardReplaces
import io.element.android.features.servicecards.api.card.CardRow
import io.element.android.features.servicecards.api.card.CardStatus
import io.element.android.features.servicecards.api.card.CardTone
import io.element.android.features.servicecards.api.card.CardValue
import io.element.android.features.servicecards.api.card.ServiceCard
import io.element.android.features.servicecards.api.card.ServiceOrigin
import kotlinx.collections.immutable.toImmutableList

class ServiceCardViewStatePreviewParam : PreviewParameterProvider<ServiceCardViewState> {
    override val values: Sequence<ServiceCardViewState>
        get() = sequenceOf(
            aServiceCardViewState(),
            aServiceCardViewState(content = anOpenCardContent(tone = CardTone.Attention), freshness = aConnectedCard()),
            aServiceCardViewState(content = aPartlyPaidCardContent(), freshness = aConnectedCard()),
            aServiceCardViewState(content = aCardContentWithAdultsPaid(), freshness = aConnectedCard()),
            aServiceCardViewState(content = aPaidCardContent(), freshness = aConnectedCard(), payAction = CardPayAction.None),
            aServiceCardViewState(content = anUncertainCardContent(), freshness = aConnectedCard(), payAction = CardPayAction.None),
            aServiceCardViewState(content = aPartlyPaidCardContent(), freshness = aConnectedCard(isReading = true)),
            aServiceCardViewState(content = aPartlyPaidCardContent(), freshness = aConnectedCard(hasFailed = true)),
            aServiceCardViewState(freshness = CardFreshness.NotAvailable(CardAge.MessageDate("December 1")), payAction = CardPayAction.None),
            aConfirmationCardViewState(
                aCardContent(
                    text = "Child tickets are paid",
                    caption = null,
                    tone = CardTone.Positive,
                    icon = CardIcon.Check,
                    paid = "1.680,00",
                    price = "1.680,00",
                ),
            ),
            aConfirmationCardViewState(
                aCardContent(text = "Left to pay: R$\u00A03.240,00", caption = "Adults", tone = CardTone.Progress, icon = CardIcon.Info)
                    .copy(note = "The receipt will be checked by hand."),
            ),
        )
}

fun aServiceCardViewState(
    content: CardContent = anOpenCardContent(),
    replaces: CardReplaces = CardReplaces.Body,
    card: ServiceCard = aPreviewServiceCard(content, replaces),
    freshness: CardFreshness? = CardFreshness.NotConnected(CardAge.MessageDate("December 1")),
    payAction: CardPayAction = CardPayAction.OpenSheet,
    eventSink: (ServiceCardViewEvent) -> Unit = {},
) = ServiceCardViewState(
    card = card,
    content = card.content,
    freshness = freshness,
    payAction = payAction,
    eventSink = eventSink,
)

fun aPreviewServiceCard(content: CardContent = anOpenCardContent(), replaces: CardReplaces = CardReplaces.Body) = ServiceCard(
    service = checkNotNull(ServiceOrigin.parse("https://craft.example.org")),
    ref = "pottery",
    replaces = replaces,
    eyebrow = CardEyebrow(CardIcon.Bell, "From the studio"),
    content = content,
    payUrl = "https://craft.example.org/pottery/pay",
)

fun aConfirmationCardViewState(content: CardContent) = aServiceCardViewState(
    content = content,
    replaces = CardReplaces.Quote,
    freshness = null,
    payAction = CardPayAction.None,
)

fun aConnectedCard(isReading: Boolean = false, hasFailed: Boolean = false) = CardFreshness.Connected(
    age = CardAge.Today("14:32"),
    isReading = isReading,
    hasFailed = hasFailed,
)

private fun anOpenCardContent(tone: CardTone = CardTone.Neutral) = CardContent(
    title = "Pottery class",
    caption = "Starts on March 15",
    value = CardValue(label = "All tickets · Adults and children", prefix = "R$", text = "6.000,00", detail = null),
    status = CardStatus(tone, "To pay", null),
    progress = null,
    progressText = null,
    rows = listOf(aRow("Children", "R$\u00A01.680,00"), aRow("Adults", "R$\u00A04.320,00")).toImmutableList(),
    note = null,
)

private fun aPartlyPaidCardContent() = anOpenCardContent().copy(
    value = CardValue(label = "Left to pay · Adults and children", prefix = "R$", text = "4.920,00", detail = "of R$\u00A06.000,00"),
    status = CardStatus(CardTone.Progress, "Deposit paid", null),
    progress = 18,
    progressText = "18% paid",
    rows = listOf(aRow("Children", "R$\u00A01.680,00"), aRow("Adults", "R$\u00A03.240,00", detail = "of R$\u00A04.320,00")).toImmutableList(),
)

private fun aCardContentWithAdultsPaid() = aPartlyPaidCardContent().copy(
    status = CardStatus(CardTone.Progress, "Partly paid", null),
    value = CardValue(label = "Left to pay · Adults and children", prefix = "R$", text = "1.680,00", detail = "of R$\u00A06.000,00"),
    progress = 72,
    progressText = "72% paid",
    rows = listOf(
        aRow("Children", "R$\u00A01.680,00"),
        aRow("Adults", "Paid", detail = "R$\u00A04.320,00", tone = CardTone.Positive),
    ).toImmutableList(),
)

private fun aPaidCardContent() = anOpenCardContent().copy(
    value = null,
    status = CardStatus(CardTone.Positive, "Places booked", CardIcon.Check),
    note = "You don’t have to pay again.",
    rows = listOf(
        aRow("All tickets", "R$\u00A06.000,00"),
        aRow("Children", "R$\u00A01.680,00"),
        aRow("Adults", "R$\u00A04.320,00"),
    ).toImmutableList(),
)

private fun anUncertainCardContent() = anOpenCardContent().copy(
    value = null,
    status = CardStatus(CardTone.Neutral, "Ask before you pay", CardIcon.Info),
    note = "One booking is being checked, so the places may change.",
    rows = listOf(
        aRow("Children", "R$\u00A01.680,00"),
        aRow("Adults", "R$\u00A03.240,00", detail = "of R$\u00A04.320,00"),
        aRow("Being checked", "R$\u00A03.240,00").copy(isSeparated = true),
    ).toImmutableList(),
)

private fun aCardContent(
    text: String,
    caption: String?,
    tone: CardTone,
    icon: CardIcon,
    paid: String = "1.080,00",
    price: String = "4.320,00",
) = CardContent(
    title = if (caption == null) "Pottery class · Children" else "Pottery class",
    caption = caption,
    value = null,
    status = CardStatus(tone, text, icon),
    progress = null,
    progressText = null,
    rows = listOf(
        aRow("Paid now", "R$\u00A0$paid"),
        aRow("Paid in total", "R$\u00A0$paid"),
        aRow("Price", "R$\u00A0$price"),
    ).toImmutableList(),
    note = null,
)

private fun aRow(label: String, text: String, detail: String? = null, tone: CardTone = CardTone.Neutral) = CardRow(
    label = label,
    text = text,
    detail = detail,
    tone = tone,
    isSeparated = false,
)
