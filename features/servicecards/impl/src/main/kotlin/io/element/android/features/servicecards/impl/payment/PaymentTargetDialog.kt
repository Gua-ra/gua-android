/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.features.servicecards.api.payment.PaymentSheetText
import io.element.android.features.servicecards.api.ui.LocalServiceLocale
import io.element.android.features.servicecards.api.ui.ProvideServiceLocale
import io.element.android.features.servicecards.api.ui.ServiceCardColors
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Surface
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextButton

/** One name stands for two installed apps: asks which one the person uses. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PaymentTargetDialog(
    question: PaymentTargetQuestion,
    sheet: PaymentSheet,
    eventSink: (PaymentEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalServiceLocale.current
    BasicAlertDialog(
        onDismissRequest = { eventSink(PaymentEvent.DismissTargetQuestion) },
        // The platform's width would break the title on most phones.
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = modifier.padding(horizontal = 28.dp),
    ) {
        // A dialog is a window of its own, which starts again from the app's language.
        ProvideServiceLocale(locale) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = ElementTheme.colors.bgCanvasDefaultLevel1,
                contentColor = ElementTheme.colors.textPrimary,
            ) {
                PaymentTargetDialogContent(question, sheet, eventSink)
            }
        }
    }
}

@Composable
private fun PaymentTargetDialogContent(question: PaymentTargetQuestion, sheet: PaymentSheet, eventSink: (PaymentEvent) -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 24.dp, bottom = 8.dp),
    ) {
        Column(modifier = Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = question.app.choice?.title ?: question.app.name,
                style = ElementTheme.typography.fontHeadingSmMedium.copy(lineBreak = LineBreak.Heading),
                color = ElementTheme.colors.textPrimary,
                modifier = Modifier.semantics { heading() },
            )
            question.app.choice?.let { choice ->
                Text(
                    text = choice.message,
                    style = ElementTheme.typography.fontBodyLgRegular.copy(lineBreak = LineBreak.Heading),
                    color = ServiceCardColors.secondaryText,
                )
            }
        }
        question.targets.forEach { target ->
            PaymentRowButton(
                label = target.name,
                detail = target.detail,
                labelWeight = FontWeight.SemiBold,
                leadingContent = question.icons[target.id]?.let { icon ->
                    {
                        Image(
                            bitmap = icon,
                            contentDescription = null,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(44.dp),
                        )
                    }
                },
                onClick = { eventSink(PaymentEvent.ChooseTarget(target)) },
            )
        }
        TextButton(
            text = sheet.texts[PaymentSheetText.Cancel],
            onClick = { eventSink(PaymentEvent.DismissTargetQuestion) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@PreviewsDayNight
@Composable
internal fun PaymentTargetDialogPreview() = ElementPreview {
    val state = aPaymentStateWithQuestion()
    PaymentTargetDialog(question = checkNotNull(state.targetQuestion), sheet = checkNotNull(state.sheet), eventSink = {})
}
