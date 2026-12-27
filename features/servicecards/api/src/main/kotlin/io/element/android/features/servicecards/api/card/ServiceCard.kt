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

/** The card of a message. A card without [ref] never refreshes. */
@Immutable
data class ServiceCard(
    val service: ServiceOrigin,
    val ref: String?,
    val replaces: CardReplaces,
    val eyebrow: CardEyebrow?,
    val content: CardContent,
    /** The URL of the message button that pays, always one of the kept buttons. */
    val payUrl: String?,
)

enum class CardReplaces {
    /** The card stands for the whole text. */
    Body,

    /** The card stands for the last quote of the text. */
    Quote,
}

/** The part that an answer of the service replaces as a whole, so a field the answer leaves out is not shown. */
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

/** [detail] is the only text of a card that may take two lines. */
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

/** An answer of the service for a card, for the connected person. */
@Immutable
data class LiveCard(
    /** When the service computed the values, in milliseconds since the epoch. */
    val asOf: Long,
    val refreshAfter: Duration,
    val payMode: PayMode,
    val content: CardContent,
)

enum class PayMode {
    /** The pay button opens the payment sheet. */
    Sheet,

    /** The pay button opens its URL. */
    Portal,

    /** The pay button is not shown. */
    None,
}
