/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import io.element.android.features.servicecards.api.PaymentAppLauncher
import io.element.android.features.servicecards.api.ServiceCardService
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetTarget
import io.element.android.features.servicecards.impl.sheet.ServiceCardSheetNavigator
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.services.appnavstate.api.AppForegroundStateService
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.coroutines.CoroutineScope

@AssistedInject
class PaymentPresenter(
    @Assisted private val target: ServiceCardSheetTarget,
    @Assisted private val navigator: ServiceCardSheetNavigator,
    private val service: ServiceCardService,
    private val launcher: PaymentAppLauncher,
    private val clipboard: PaymentCodeClipboard,
    private val clock: SystemClock,
    private val appForegroundStateService: AppForegroundStateService,
    @SessionCoroutineScope private val sessionCoroutineScope: CoroutineScope,
) : Presenter<PaymentState> {
    @AssistedFactory
    interface Factory {
        fun create(target: ServiceCardSheetTarget, navigator: ServiceCardSheetNavigator): PaymentPresenter
    }

    @Composable
    override fun present(): PaymentState {
        val scope = rememberCoroutineScope()
        val flow = remember {
            PaymentFlow(
                target = target,
                navigator = navigator,
                service = service,
                launcher = launcher,
                clipboard = clipboard,
                clock = clock,
                scope = scope,
                sessionCoroutineScope = sessionCoroutineScope,
            )
        }
        DisposableEffect(Unit) {
            flow.start()
            onDispose { flow.stop() }
        }
        LaunchedEffect(Unit) {
            appForegroundStateService.isInForeground.collect { isInForeground ->
                if (isInForeground) flow.onReturn() else flow.onLeave()
            }
        }
        return flow.state
    }
}
