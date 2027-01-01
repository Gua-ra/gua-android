/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.servicecards

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.features.messages.impl.attachments.preview.AttachmentsPreviewStatePreviewParam
import io.element.android.features.messages.impl.attachments.preview.AttachmentsPreviewView
import io.element.android.features.messages.impl.attachments.preview.SampleMediaRenderer
import io.element.android.features.messages.impl.messagecomposer.AttachmentsBottomSheet
import io.element.android.features.messages.impl.messagecomposer.ComposerReceipt
import io.element.android.features.messages.impl.messagecomposer.aMessageComposerState
import io.element.android.features.messages.impl.timeline.actions.MessageAction
import io.element.android.features.messages.impl.timeline.components.event.TimelineItemServiceCardView
import io.element.android.features.servicecards.api.card.CardContent
import io.element.android.features.servicecards.api.card.CardEyebrow
import io.element.android.features.servicecards.api.card.CardIcon
import io.element.android.features.servicecards.api.card.CardReplaces
import io.element.android.features.servicecards.api.card.CardRow
import io.element.android.features.servicecards.api.card.CardStatus
import io.element.android.features.servicecards.api.card.CardTone
import io.element.android.features.servicecards.api.card.CardValue
import io.element.android.features.servicecards.api.card.ServiceCard
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.card.ServiceOrigin
import io.element.android.features.servicecards.api.sheet.LocalServiceCardSheetSink
import io.element.android.features.servicecards.api.ui.CardAge
import io.element.android.features.servicecards.api.ui.CardFreshness
import io.element.android.features.servicecards.api.ui.CardPayAction
import io.element.android.features.servicecards.api.ui.ProvideServiceLocale
import io.element.android.features.servicecards.api.ui.aServiceCardViewState
import io.element.android.tests.testutils.AppLanguageCheck
import io.element.android.tests.testutils.DrawnLanguageReport
import io.element.android.tests.testutils.drawnTexts
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import kotlinx.collections.immutable.persistentListOf
import org.junit.Test
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
class CardLanguageOnAnEnglishPhoneTest : RobolectricTest() {
    @Test
    @Config(qualifiers = "+en")
    fun `service cards and receipt screens use the approved service locale when the app is in English`() = runAndroidComposeUiTest<ComponentActivity> {
        var draw: @Composable () -> Unit by mutableStateOf<@Composable () -> Unit>({})
        setSafeContent(clearAndroidUiDispatcher = true) { draw() }
        val report = DrawnLanguageReport(AppLanguageCheck.brazilianPortuguese)
        for ((case, content) in cardCases() + receiptCases()) {
            draw = content
            waitForIdle()
            report.add(case, drawnTexts())
        }
        report.assertNoEnglish()
    }

    private fun cardCases(): List<Pair<String, @Composable () -> Unit>> {
        val notConnected = CardFreshness.NotConnected(CardAge.MessageDate("1º de dezembro"))
        val connected = CardFreshness.Connected(CardAge.Today("14:32"), isReading = false, hasFailed = false)
        return listOf(
            Triple("announced, not connected", aCard(announced()), notConnected) to CardPayAction.OpenSheet,
            Triple("announced, sign-in first", aCard(announced()), notConnected) to CardPayAction.Connect,
            Triple("announced, own page", aCard(announced()), notConnected) to CardPayAction.OpenUrl,
            Triple("asks for attention, connected today", aCard(announced(CardTone.Attention)), connected) to CardPayAction.OpenSheet,
            Triple("partly paid, read yesterday", aCard(partlyPaid()), connected.copy(age = CardAge.Yesterday("09:05"))) to CardPayAction.OpenSheet,
            Triple("adults paid, read earlier", aCard(adultsPaid()), connected.copy(age = CardAge.Earlier("28 de fevereiro"))) to CardPayAction.OpenSheet,
            Triple("paid", aCard(paid()), connected) to CardPayAction.None,
            Triple("being checked", aCard(beingChecked()), connected) to CardPayAction.None,
            Triple("reading", aCard(partlyPaid()), connected.copy(isReading = true)) to CardPayAction.OpenSheet,
            Triple("reading failed", aCard(partlyPaid()), connected.copy(hasFailed = true)) to CardPayAction.OpenSheet,
            Triple("not available", aCard(announced()), CardFreshness.NotAvailable(CardAge.MessageDate("1º de dezembro"))) to CardPayAction.None,
            Triple("confirmation, paid", aCard(confirmation("Os ingressos estão pagos", null, CardTone.Positive, CardIcon.Check), CardReplaces.Quote), null) to
                CardPayAction.None,
            Triple(
                "confirmation, still open",
                aCard(
                    confirmation(
                        "Falta pagar: R$\u00A03.240,00",
                        "Adultos",
                        CardTone.Progress,
                        CardIcon.Info,
                    ).copy(note = "O comprovante será conferido à mão."),
                    CardReplaces.Quote,
                ),
                null,
            ) to CardPayAction.None,
        ).map { (card, payAction) ->
            val (case, serviceCard, freshness) = card
            val message = checkNotNull(aContentWithServiceCard(card = serviceCard, actions = ACTIONS).serviceCard)
                .copy(locale = ServiceLocale.BrazilianPortuguese, senderDisplayName = "Ateliê")
            val draw: @Composable () -> Unit = {
                CompositionLocalProvider(LocalServiceCardSheetSink provides {}) {
                    TimelineItemServiceCardView(
                        state = aServiceCardViewState(card = serviceCard, freshness = freshness, payAction = payAction),
                        message = message,
                        actions = ACTIONS,
                        onLinkClick = {},
                        onLinkLongClick = {},
                        onLongClick = {},
                    )
                }
            }
            "card, $case" to draw
        }
    }

    private fun receiptCases(): List<Pair<String, @Composable () -> Unit>> {
        val choices: @Composable () -> Unit = {
            AttachmentsBottomSheet(
                state = aMessageComposerState(showAttachmentSourcePicker = true, receipt = ComposerReceipt(ServiceLocale.BrazilianPortuguese)),
                onSendLocationClick = {},
                onCreatePollClick = {},
                enableTextFormatting = true,
            )
        }
        val states = AttachmentsPreviewStatePreviewParam().values.toList().let { states ->
            states + states.first().copy(displayImageEditError = true) + states.first().copy(isApplyingImageEdits = true)
        }
        return listOf("receipt, choices" to choices) + states.mapIndexed { index, state ->
            val draw: @Composable () -> Unit = {
                ProvideServiceLocale(ServiceLocale.BrazilianPortuguese) {
                    AttachmentsPreviewView(state = state, localMediaRenderer = SampleMediaRenderer())
                }
            }
            "receipt preview ${index + 1}" to draw
        }
    }

    private companion object {
        val ACTIONS = persistentListOf(
            MessageAction(label = "Pagar", url = A_PAY_ACTION.url),
            MessageAction(label = "Ver detalhes", url = A_DETAILS_ACTION.url),
        )

        fun aCard(content: CardContent, replaces: CardReplaces = CardReplaces.Body) = ServiceCard(
            service = checkNotNull(ServiceOrigin.parse("https://craft.example.org")),
            ref = "pottery",
            replaces = replaces,
            eyebrow = CardEyebrow(CardIcon.Bell, "Do ateliê"),
            content = content,
            payUrl = A_PAY_ACTION.url,
        )

        fun announced(tone: CardTone = CardTone.Neutral) = CardContent(
            title = "Aula de cerâmica",
            caption = "Começa em 15 de março",
            value = CardValue(label = "Todos os ingressos · Adultos e crianças", prefix = "R$", text = "6.000,00", detail = null),
            status = CardStatus(tone, "A pagar", null),
            progress = null,
            progressText = null,
            rows = persistentListOf(aRow("Crianças", "R$\u00A01.680,00"), aRow("Adultos", "R$\u00A04.320,00")),
            note = null,
        )

        fun partlyPaid() = announced().copy(
            value = CardValue(label = "Falta pagar · Adultos e crianças", prefix = "R$", text = "4.920,00", detail = "de R$\u00A06.000,00"),
            status = CardStatus(CardTone.Progress, "Sinal pago", null),
            progress = 18,
            progressText = "18% pago",
            rows = persistentListOf(aRow("Crianças", "R$\u00A01.680,00"), aRow("Adultos", "R$\u00A03.240,00", detail = "de R$\u00A04.320,00")),
        )

        fun adultsPaid() = partlyPaid().copy(
            status = CardStatus(CardTone.Progress, "Pago em parte", null),
            value = CardValue(label = "Falta pagar · Adultos e crianças", prefix = "R$", text = "1.680,00", detail = "de R$\u00A06.000,00"),
            progress = 72,
            progressText = "72% pago",
            rows = persistentListOf(aRow("Crianças", "R$\u00A01.680,00"), aRow("Adultos", "Pago", detail = "R$\u00A04.320,00", tone = CardTone.Positive)),
        )

        fun paid() = announced().copy(
            value = null,
            status = CardStatus(CardTone.Positive, "Vagas reservadas", CardIcon.Check),
            note = "Você não precisa pagar de novo.",
            rows = persistentListOf(aRow("Todos os ingressos", "R$\u00A06.000,00"), aRow("Crianças", "R$\u00A01.680,00"), aRow("Adultos", "R$\u00A04.320,00")),
        )

        fun beingChecked() = announced().copy(
            value = null,
            status = CardStatus(CardTone.Neutral, "Pergunte antes de pagar", CardIcon.Info),
            note = "Uma reserva está sendo conferida, e as vagas podem mudar.",
            rows = persistentListOf(
                aRow("Crianças", "R$\u00A01.680,00"),
                aRow("Adultos", "R$\u00A03.240,00", detail = "de R$\u00A04.320,00"),
                aRow("Em conferência", "R$\u00A03.240,00").copy(isSeparated = true),
            ),
        )

        fun confirmation(text: String, caption: String?, tone: CardTone, icon: CardIcon) = CardContent(
            title = if (caption == null) "Aula de cerâmica · Crianças" else "Aula de cerâmica",
            caption = caption,
            value = null,
            status = CardStatus(tone, text, icon),
            progress = null,
            progressText = null,
            rows = persistentListOf(),
            note = null,
        )

        fun aRow(label: String, text: String, detail: String? = null, tone: CardTone = CardTone.Neutral) = CardRow(
            label = label,
            text = text,
            detail = detail,
            tone = tone,
            isSeparated = false,
        )
    }
}
