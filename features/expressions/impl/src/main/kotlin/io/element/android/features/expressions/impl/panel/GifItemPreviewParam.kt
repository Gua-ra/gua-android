/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.panel

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.features.expressions.api.gif.GifItem

open class GifItemPreviewParam : PreviewParameterProvider<GifItem> {
    override val values: Sequence<GifItem>
        get() = sequenceOf(
            aGifItem("hello"),
            aGifItem("hello").copy(credit = "Maria Silva, CC BY 4.0"),
        )
}
