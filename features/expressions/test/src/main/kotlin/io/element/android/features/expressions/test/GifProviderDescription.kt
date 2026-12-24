/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.test

import io.element.android.features.expressions.api.gif.GifAttribution
import io.element.android.features.expressions.api.gif.GifHostRule
import io.element.android.features.expressions.api.gif.GifProviderDescription
import io.element.android.features.expressions.api.gif.GifSearchPlaceholder

private val anyHost = GifHostRule { _, _, _ -> true }

fun aGifProviderDescription(
    id: String = "klipy",
    name: String = "KLIPY",
    searchPlaceholder: GifSearchPlaceholder = GifSearchPlaceholder(),
    attribution: GifAttribution? = null,
    hosts: GifHostRule = anyHost,
) = GifProviderDescription(
    id = id,
    name = name,
    searchPlaceholder = searchPlaceholder,
    attribution = attribution,
    hosts = hosts,
)
