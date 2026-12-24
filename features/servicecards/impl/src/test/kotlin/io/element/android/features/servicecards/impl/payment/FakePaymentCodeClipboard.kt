/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import kotlinx.coroutines.awaitCancellation

class FakePaymentCodeClipboard(
    var canCopy: Boolean = true,
) : PaymentCodeClipboard {
    var code: String? = null
        private set
    var expiresAt: Long? = null
        private set
    var isFollowingExpiry = false
        private set

    override fun copy(code: String, expiresAt: Long): Boolean {
        if (!canCopy) return false
        this.code = code
        this.expiresAt = expiresAt
        return true
    }

    override fun clear() {
        code = null
        expiresAt = null
    }

    override suspend fun followExpiry() {
        isFollowingExpiry = true
        awaitCancellation()
    }
}
