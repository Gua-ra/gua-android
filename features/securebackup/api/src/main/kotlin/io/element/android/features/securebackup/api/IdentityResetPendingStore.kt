/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.api

/**
 * GUA FORK: tracks an identity reset that the homeserver has not accepted yet. Must survive process death.
 * While a reset is pending, the local identity must not be exported to key storage.
 */
interface IdentityResetPendingStore {
    fun isPending(): Boolean
    fun markPending()
    fun clear()
}
