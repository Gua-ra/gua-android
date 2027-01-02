/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.core.content.getSystemService
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.services.appnavstate.api.AppForegroundStateService
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlin.time.Duration.Companion.milliseconds

/** Implementations must not remove clipboard content other than payment codes copied by this app. */
interface PaymentCodeClipboard {
    /** [expiresAt] is in milliseconds since the epoch. */
    fun copy(code: String, expiresAt: Long): Boolean

    fun clear()

    /** Removes expired codes while the app is in the foreground. Runs until cancelled. */
    suspend fun followExpiry()
}

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class AndroidPaymentCodeClipboard(
    @ApplicationContext context: Context,
    private val clock: SystemClock,
    private val appForegroundStateService: AppForegroundStateService,
) : PaymentCodeClipboard {
    private val clipboardManager = requireNotNull(context.getSystemService<ClipboardManager>())
    private val copies = MutableStateFlow(0)

    override fun copy(code: String, expiresAt: Long): Boolean {
        val clip = ClipData.newPlainText("", code)
        clip.description.extras = PersistableBundle().apply {
            putBoolean(EXTRA_IS_SENSITIVE, true)
            putLong(EXTRA_EXPIRES_AT, expiresAt)
        }
        return runCatchingExceptions {
            clipboardManager.setPrimaryClip(clip)
            // Read the clip back because a blocked copy does not throw. Android displays no access notice for the app's own clip.
            clipboardManager.primaryClip?.getItemAt(0)?.text?.toString() == code
        }.getOrDefault(false).also { copies.update { it + 1 } }
    }

    override fun clear() {
        if (expiryOfOwnCode() == null) return
        runCatchingExceptions {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboardManager.clearPrimaryClip()
            } else {
                clipboardManager.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }

    override suspend fun followExpiry() {
        combine(appForegroundStateService.isInForeground, copies) { isInForeground, _ -> isInForeground }.collectLatest { isInForeground ->
            if (!isInForeground) return@collectLatest
            val expiresAt = awaitExpiryOfOwnCode() ?: return@collectLatest
            delay((expiresAt - clock.epochMillis()).milliseconds)
            clear()
        }
    }

    /** Polls because Android returns an empty clipboard until the app gains window focus, shortly after it enters the foreground. */
    private suspend fun awaitExpiryOfOwnCode(): Long? {
        repeat(READ_ATTEMPTS) {
            expiryOfOwnCode()?.let { return it }
            delay(READ_INTERVAL)
        }
        return null
    }

    private fun expiryOfOwnCode(): Long? = runCatchingExceptions {
        clipboardManager.primaryClipDescription?.extras?.takeIf { EXTRA_EXPIRES_AT in it.keySet() }?.getLong(EXTRA_EXPIRES_AT)
    }.getOrNull()

    private companion object {
        // ClipDescription.EXTRA_IS_SENSITIVE requires API 33, but the extra can be set on earlier versions.
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
        const val EXTRA_EXPIRES_AT = "global.gua.payment_code_expires_at"
        const val READ_ATTEMPTS = 10
        val READ_INTERVAL = 300.milliseconds
    }
}
