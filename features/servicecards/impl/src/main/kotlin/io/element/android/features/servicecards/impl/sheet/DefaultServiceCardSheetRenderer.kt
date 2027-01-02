/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.sheet

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.zacsweers.metro.ContributesBinding
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.servicecards.api.card.ServiceLocale
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetRenderer
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetState
import io.element.android.libraries.androidutils.browser.openUrlInChromeCustomTab
import io.element.android.libraries.di.RoomScope

@ContributesBinding(RoomScope::class)
class DefaultServiceCardSheetRenderer : ServiceCardSheetRenderer {
    @Composable
    override fun Render(
        state: ServiceCardSheetState,
        onOpenUrl: (String) -> Unit,
        onSendReceipt: ((ServiceLocale?) -> Unit)?,
        modifier: Modifier,
    ) {
        if (state !is InternalServiceCardSheetState) return
        val activity = LocalActivity.current
        val isDark = !ElementTheme.isLightTheme
        ServiceCardSheetView(
            state = state,
            onOpenUrl = onOpenUrl,
            // Do not use an ephemeral tab. A regular tab shares the browser's cookies, which keeps the user signed in to the service.
            onOpenConnectPage = { url, language ->
                activity?.openUrlInChromeCustomTab(session = null, darkTheme = isDark, url = url, language = language)
            },
            onSendReceipt = onSendReceipt,
            modifier = modifier,
        )
    }
}
