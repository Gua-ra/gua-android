/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.reset

import io.element.android.features.securebackup.api.IdentityResetPendingStore

class InMemoryPendingStore : IdentityResetPendingStore {
    private var pending = false
    override fun isPending() = pending
    override fun markPending() {
        pending = true
    }

    override fun clear() {
        pending = false
    }
}
