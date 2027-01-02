/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.card

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlin.time.Duration

/** A card without a [ref] cannot be refreshed. */
@Immutable
data class ServiceCard(
    val service: ServiceOrigin,
    val ref: String?,
    val replaces: CardReplaces,
    val eyebrow: CardEyebrow?,
    val content: CardContent,
    /** Must match the URL of one of the message buttons. */
    val payUrl: String?,
)

enum class CardReplaces {
    Body,

    /** The trailing block quote of the formatted body. */
    Quote,
}

/** A live response replaces the entire content. Fields missing from the response are cleared. */
@Immutable
data class CardContent(
    val title: String,
    val caption: String?,
    val value: CardValue?,
    val status: CardStatus?,
    val progress: Int?,
    val progressText: String?,
    val rows: ImmutableList<CardRow>,
    val note: String?,
)

@Immutable
data class CardEyebrow(
    val icon: CardIcon?,
    val text: String,
)

@Immutable
data class CardValue(
    val label: String,
    val prefix: String?,
    val text: String,
    val detail: String?,
)

@Immutable
data class CardStatus(
    val tone: CardTone,
    val text: String,
    val icon: CardIcon?,
)

/** [detail] is the only card field that can contain a line break. */
@Immutable
data class CardRow(
    val label: String,
    val text: String,
    val detail: String?,
    val tone: CardTone,
    val isSeparated: Boolean,
)

enum class CardTone { Neutral, Attention, Progress, Positive }

enum class CardIcon { Bell, Receipt, Check, Info }

@Immutable
data class LiveCard(
    /** The time when the service computed the values, in milliseconds since the epoch. */
    val asOf: Long,
    val refreshAfter: Duration,
    val payMode: PayMode,
    val content: CardContent,
)

enum class PayMode {
    Sheet,

    Portal,

    None,
}
