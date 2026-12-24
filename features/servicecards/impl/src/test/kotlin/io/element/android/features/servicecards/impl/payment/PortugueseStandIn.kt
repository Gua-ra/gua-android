/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import io.element.android.features.servicecards.api.payment.CardToPayFirst
import io.element.android.features.servicecards.api.payment.PaymentApp
import io.element.android.features.servicecards.api.payment.PaymentAppChoice
import io.element.android.features.servicecards.api.payment.PaymentOffer
import io.element.android.features.servicecards.api.payment.PaymentOption
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.features.servicecards.api.payment.PaymentSheetText
import io.element.android.features.servicecards.api.payment.PaymentSheetTexts
import io.element.android.features.servicecards.api.payment.PaymentTarget
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap

/**
 * The preview states with what the service sends in Portuguese, as a service approved in Portuguese does. Fails on a text it has no
 * Portuguese for, so that no English from the service can pass for the app's own.
 */
internal fun PaymentState.inPortuguese(): PaymentState = copy(
    title = title?.let(::pt),
    sheet = sheet?.inPortuguese(),
    offer = offer?.inPortuguese(),
    changeMessage = changeMessage?.let(::pt),
    option = option?.inPortuguese(),
    details = details?.let { it.copy(payeeName = pt(it.payeeName), payeeBank = pt(it.payeeBank), reference = pt(it.reference), note = it.note?.let(::pt)) },
    appFailure = appFailure?.let { it.copy(text = pt(it.text), storeTarget = it.storeTarget?.inPortuguese()) },
    targetQuestion = targetQuestion?.let { question ->
        question.copy(app = question.app.inPortuguese(), targets = question.targets.map { it.inPortuguese() }.toImmutableList())
    },
)

private fun PaymentSheet.inPortuguese() = copy(
    texts = PaymentSheetTexts(
        values = PaymentSheetText.entries.associateWith { SHEET_TEXTS.getValue(it) }.toImmutableMap(),
        selectedOther = texts.selectedOther?.let(::pt),
    ),
    apps = apps.map { it.inPortuguese() }.toImmutableList(),
)

private fun PaymentOffer.inPortuguese() = copy(
    title = pt(title),
    message = message?.let(::pt),
    detail = detail?.let(::pt),
    notice = notice?.let { it.copy(text = pt(it.text)) },
    warning = warning?.let { it.copy(text = pt(it.text), action = it.action?.let(::pt)) },
    options = options.map { it.inPortuguese() }.toImmutableList(),
    payFirst = payFirst?.let { CardToPayFirst(ref = it.ref, text = pt(it.text), action = pt(it.action)) },
)

private fun PaymentOption.inPortuguese() = copy(label = pt(label), detail = detail?.let(::pt), note = note?.let(::pt))

private fun PaymentApp.inPortuguese() = copy(
    name = pt(name),
    failedText = pt(failedText),
    missingText = pt(missingText),
    choice = choice?.let { PaymentAppChoice(title = pt(it.title), message = pt(it.message), switchText = pt(it.switchText)) },
    targets = targets.map { it.inPortuguese() }.toImmutableList(),
)

private fun PaymentTarget.inPortuguese() = copy(name = pt(name), detail = detail?.let(::pt))

private fun pt(text: String): String {
    TEXTS[text]?.let { return it }
    for ((english, portuguese) in TEXT_PATTERNS) {
        english.matchEntire(text)?.let { match -> return portuguese(pt(match.groupValues[1])) }
    }
    error("No Portuguese stand-in for \"$text\"")
}

private val TEXTS = mapOf(
    "Pottery class" to "Aula de cerâmica",
    "Pottery class · child tickets" to "Aula de cerâmica · crianças",
    "Child tickets" to "Ingressos de crianças",
    "Ages 6 to 12" to "De 6 a 12 anos",
    "Adult tickets" to "Ingressos de adultos",
    "All tickets" to "Todos os ingressos",
    "Adults and children" to "Adultos e crianças",
    "Another amount" to "Outro valor",
    "You choose how much to pay now" to "Você escolhe quanto pagar agora",
    "You chose another amount. Copy the new code before you open the bank." to
        "Você escolheu outro valor. Copie o código novo antes de abrir o banco.",
    "The receipt will be checked by hand." to "O comprovante será conferido à mão.",
    "This receipt will be checked by hand." to "Este comprovante será conferido à mão.",
    "Craft Studio" to "Ateliê Exemplo",
    "Example Bank" to "Banco Exemplo",
    "Other Bank" to "Banco Dois",
    "Third Bank" to "Banco Três",
    "Fourth Bank" to "Banco Quatro",
    "Both are on this phone." to "Os dois estão neste celular.",
    "The amounts changed while you were choosing. Look at them again." to "Os valores mudaram enquanto você escolhia. Confira de novo.",
    "You already sent a receipt. It is being checked. Send another one only if you made another payment." to
        "Você já enviou um comprovante, que está sendo conferido. Envie outro só se fez outro pagamento.",
    "Send a receipt" to "Enviar um comprovante",
    "Drawing class fills up first. Pay for it before this one." to
        "A aula de desenho lota primeiro. Pague essa antes desta.",
    "Open Drawing class" to "Abrir aula de desenho",
    "Your tickets are held until tomorrow." to "Seus ingressos ficam reservados até amanhã.",
    "This class is booked" to "Esta aula está reservada",
    "Nothing else to pay." to "Nada mais a pagar.",
    "Ask before you pay" to "Pergunte antes de pagar",
    "One booking is being checked, so the places may change." to "Uma reserva está sendo conferida, e as vagas podem mudar.",
)

private val TEXT_PATTERNS: List<Pair<Regex, (String) -> String>> = listOf(
    Regex("(.+) did not open\\. Open it from the home screen\\.") to { name -> "$name não abriu. Abra pela tela inicial." },
    Regex("(.+) was not found on this phone\\. Choose another one or open your bank’s own app\\.") to
        { name -> "$name não está neste celular. Escolha outro ou abra o app do seu banco." },
    Regex("Which (.+) app do you use\\?") to { name -> "Qual app do $name você usa?" },
    Regex("Use the other (.+) app") to { name -> "Usar o outro app do $name" },
    Regex("(.+) Business") to { name -> "$name Empresas" },
)

private val SHEET_TEXTS = mapOf(
    PaymentSheetText.Title to "Pagar",
    PaymentSheetText.Choose to "O que você quer pagar?",
    PaymentSheetText.ChooseLoading to "Lendo os valores atuais…",
    PaymentSheetText.Updated to "Valores atualizados hoje às {time}.",
    PaymentSheetText.AmountTitle to "Quanto você quer pagar agora?",
    PaymentSheetText.AmountTitleShort to "Quanto você quer pagar?",
    PaymentSheetText.AmountHint to "Até {max}.",
    PaymentSheetText.AmountTooHigh to "O máximo que você pode pagar é {max}.",
    PaymentSheetText.Continue to "Continuar",
    PaymentSheetText.PayLabel to "A pagar",
    PaymentSheetText.PayeeLabel to "Recebedor",
    PaymentSheetText.BalanceLabel to "Saldo atual",
    PaymentSheetText.AfterLabel to "Saldo depois deste pagamento",
    PaymentSheetText.AfterNote to "Este saldo só vale depois que o pagamento for feito e registrado.",
    PaymentSheetText.StepCopy to "Copie o código",
    PaymentSheetText.Copy to "Copiar o código",
    PaymentSheetText.Copying to "Gerando o código…",
    PaymentSheetText.Copied to "Código copiado",
    PaymentSheetText.CopyAgain to "Copiar de novo",
    PaymentSheetText.CopyFailed to "Não deu para copiar. Tente de novo.",
    PaymentSheetText.ShowCode to "Mostrar o código",
    PaymentSheetText.HideCode to "Ocultar o código",
    PaymentSheetText.HoldToCopy to "Toque e segure o código para copiar.",
    PaymentSheetText.Changed to "O valor mudou. Copie o código novo e não use o anterior, de {amount}.",
    PaymentSheetText.CopyFirst to "Copie o código antes de abrir o app.",
    PaymentSheetText.StepOpen to "Abra o app do seu banco",
    PaymentSheetText.Paste to "Escolha a opção de pagar com código e cole.",
    PaymentSheetText.PasteAfterManualCopy to "Depois de copiar o código, abra o app e cole.",
    PaymentSheetText.Check to "Confira o recebedor e o valor antes de confirmar.",
    PaymentSheetText.After to "Depois de pagar, salve o comprovante e volte para enviá-lo.",
    PaymentSheetText.LastOpened to "Aberto da última vez",
    PaymentSheetText.StoreIos to "Ver na App Store",
    PaymentSheetText.StoreAndroid to "Ver na loja",
    PaymentSheetText.StoreHintIos to "Instale o app pela App Store.",
    PaymentSheetText.OtherDevice to "Pagar com outro aparelho",
    PaymentSheetText.OtherDeviceDetail to "Leia o QR code com outro celular",
    PaymentSheetText.Scan to "Abra o app do banco no outro aparelho e leia o QR code.",
    PaymentSheetText.ReturnTitle to "Você pagou?",
    PaymentSheetText.ReturnBar to "Voltar ao pagamento",
    PaymentSheetText.ReturnAmountLabel to "Valor do código",
    PaymentSheetText.ReturnText to "Envie neste chat o comprovante que você salvou. O saldo só muda depois que ele for registrado.",
    PaymentSheetText.ReturnTextManual to "Envie neste chat o comprovante que você salvou. Ele será conferido à mão.",
    PaymentSheetText.SendReceipt to "Enviar o comprovante",
    PaymentSheetText.NotPaid to "Ainda não paguei",
    PaymentSheetText.Expired to "Este código expirou.",
    PaymentSheetText.NewCode to "Gerar outro código",
    PaymentSheetText.UnavailableTitle to "Pagamento indisponível",
    PaymentSheetText.UnavailableText to "Não deu para ler os valores agora. Tente de novo daqui a pouco.",
    PaymentSheetText.Retry to "Tentar de novo",
    PaymentSheetText.OpenPortal to "Abrir o portal",
    PaymentSheetText.Back to "Voltar",
    PaymentSheetText.Close to "Fechar",
    PaymentSheetText.Cancel to "Cancelar",
)
