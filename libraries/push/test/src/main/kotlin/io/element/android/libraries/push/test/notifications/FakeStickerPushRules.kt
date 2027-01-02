/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.push.test.notifications

import io.element.android.libraries.push.api.notifications.StickerPushRules

class FakeStickerPushRules(
    private val updateLambda: () -> Unit = {},
) : StickerPushRules {
    override fun update() = updateLambda()
}
