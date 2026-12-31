/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl

import android.app.Activity
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import dev.zacsweers.metro.SingleIn
import io.element.android.features.enterprise.api.AppStartupHook
import io.element.android.features.servicecards.impl.net.ServiceCardApi
import io.element.android.features.servicecards.impl.store.ServiceConnectionStore
import io.element.android.features.servicecards.impl.store.origin
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.sessionstorage.api.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** Compares the saved accounts with the session store, because a sign-out event is lost when the app stops before handling it. */
@SingleIn(AppScope::class)
@ContributesIntoSet(AppScope::class)
class SignedOutAccountsCleaner(
    private val sessionStore: SessionStore,
    private val store: ServiceConnectionStore,
    private val api: ServiceCardApi,
    @AppCoroutineScope private val appCoroutineScope: CoroutineScope,
) : AppStartupHook {
    private val isStarted = AtomicBoolean()

    override suspend fun onAppStartup(activity: Activity) = start()

    fun start() {
        if (!isStarted.compareAndSet(false, true)) return
        appCoroutineScope.launch {
            sessionStore.sessionsFlow()
                .map { sessions -> sessions.filter { it.isTokenValid }.map { SessionId(it.userId) }.toSet() }
                .distinctUntilChanged()
                .collect(::onSignedInAccounts)
        }
    }

    private suspend fun onSignedInAccounts(sessionIds: Set<SessionId>) {
        store.retainAccounts(sessionIds).forEach { connection ->
            val service = connection.origin() ?: return@forEach
            appCoroutineScope.launch { api.disconnect(service, connection.token) }
        }
    }
}
