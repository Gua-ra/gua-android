/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.sheet

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.element.android.features.servicecards.api.card.ServiceLocale

interface ServiceCardSheetRenderer {
    /**
     * [onSendReceipt] opens the attachment picker of the conversation in the language of the card the receipt is for, and is null
     * where nothing can be sent.
     */
    @Composable
    fun Render(
        state: ServiceCardSheetState,
        onOpenUrl: (String) -> Unit,
        onSendReceipt: ((ServiceLocale?) -> Unit)?,
        modifier: Modifier,
    )
}
