/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.servicecards.api.PaymentAppLauncher
import io.element.android.features.servicecards.api.payment.PaymentTarget
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.annotations.ApplicationContext
import kotlinx.coroutines.withContext

@ContributesBinding(AppScope::class)
class AndroidPaymentAppLauncher(
    @ApplicationContext private val context: Context,
    private val dispatchers: CoroutineDispatchers,
) : PaymentAppLauncher {
    override fun isInstalled(target: PaymentTarget): Boolean = launchIntent(target) != null

    override fun open(target: PaymentTarget): Boolean {
        val intent = launchIntent(target) ?: return false
        return tryToStart(intent)
    }

    override fun openStore(target: PaymentTarget): Boolean {
        val id = target.playStoreId ?: return false
        return tryToStart(Intent(Intent.ACTION_VIEW, "market://details?id=$id".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override suspend fun icon(target: PaymentTarget): ImageBitmap? = withContext(dispatchers.io) {
        launchIntent(target)?.component?.let { component ->
            runCatchingExceptions { context.packageManager.getActivityIcon(component).toBitmap().asImageBitmap() }.getOrNull()
        }
    }

    private fun launchIntent(target: PaymentTarget): Intent? {
        return target.packageNames.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }
    }

    private fun tryToStart(intent: Intent): Boolean = try {
        // Both intents have FLAG_ACTIVITY_NEW_TASK, which an application context requires.
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        // The launch activity is not exported or requires a permission.
        false
    }
}
