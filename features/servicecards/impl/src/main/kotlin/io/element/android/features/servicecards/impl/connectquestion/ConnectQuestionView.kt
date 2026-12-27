/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.connectquestion

import android.content.res.Configuration
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.servicecards.api.sheet.ConnectReason
import io.element.android.features.servicecards.api.ui.ServiceCardColors
import io.element.android.features.servicecards.api.ui.ServiceErrorLine
import io.element.android.features.servicecards.api.ui.scaledWithText
import io.element.android.features.servicecards.impl.R
import io.element.android.libraries.designsystem.preview.DAY_MODE_NAME
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.NIGHT_MODE_NAME
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Button
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.OutlinedButton
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextButton
import io.element.android.libraries.ui.strings.CommonStrings

@Composable
fun ConnectQuestionView(
    state: ConnectQuestionState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Text(
            text = state.serviceName?.let { stringResource(R.string.gua_service_connect_title_named, it) } ?: stringResource(
                when (state.reason) {
                    ConnectReason.SeeCurrentValues -> R.string.gua_service_connect_title_values
                    ConnectReason.Pay -> R.string.gua_service_connect_title_pay
                }
            ),
            style = ElementTheme.typography.fontHeadingSmMedium,
            color = ElementTheme.colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(if (state.canPay) R.string.gua_service_connect_message_pay else R.string.gua_service_connect_message),
            style = ElementTheme.typography.fontBodyLgRegular,
            color = ElementTheme.colors.textPrimary,
            modifier = Modifier.padding(top = 13.dp),
        )
        Row(
            modifier = Modifier.padding(top = 10.dp, bottom = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = CompoundIcons.LockSolid(),
                contentDescription = null,
                tint = ServiceCardColors.secondaryText,
                modifier = Modifier.size(16.dp.scaledWithText()),
            )
            Text(
                text = state.address,
                style = ElementTheme.typography.fontBodyMdRegular,
                color = ServiceCardColors.secondaryText,
            )
        }
        if (state.hasFailed) {
            ServiceErrorLine(stringResource(R.string.gua_service_connect_error), Modifier.padding(bottom = 12.dp))
        }
        Buttons(state)
    }
}

@Composable
private fun Buttons(state: ConnectQuestionState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            text = stringResource(R.string.gua_service_connect_sign_in),
            onClick = { state.eventSink(ConnectQuestionEvent.SignIn) },
            showProgress = state.isConnecting,
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.canOpenPortal) {
            OutlinedButton(
                text = stringResource(R.string.gua_service_connect_open_portal),
                onClick = { state.eventSink(ConnectQuestionEvent.OpenPortal) },
                enabled = !state.isConnecting,
                leadingIcon = IconSource.Vector(CompoundIcons.PopOut()),
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ServiceCardColors.trackBorder, CircleShape),
            )
        }
        TextButton(
            text = stringResource(CommonStrings.action_not_now),
            onClick = { state.eventSink(ConnectQuestionEvent.Dismiss) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@PreviewsDayNight
@Composable
internal fun ConnectQuestionViewPreview(
    @PreviewParameter(ConnectQuestionStatePreviewParam::class) state: ConnectQuestionState,
) = ElementPreview {
    ConnectQuestionView(state)
}

@Preview(name = DAY_MODE_NAME, fontScale = 2f)
@Preview(name = NIGHT_MODE_NAME, fontScale = 2f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
internal fun ConnectQuestionViewLargeTextPreview() = ElementPreview {
    ConnectQuestionView(aConnectQuestionState())
}
