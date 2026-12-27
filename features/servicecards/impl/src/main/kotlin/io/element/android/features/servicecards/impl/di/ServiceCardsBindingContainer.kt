/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.di

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import io.element.android.features.servicecards.impl.BuildConfig
import io.element.android.features.servicecards.impl.ServiceCardsConfig
import io.element.android.features.servicecards.impl.net.ServiceCardHttpClient

@BindingContainer
@ContributesTo(AppScope::class)
object ServiceCardsBindingContainer {
    @Provides
    @SingleIn(AppScope::class)
    fun provideServiceCardsConfig(): ServiceCardsConfig = ServiceCardsConfig.parse(BuildConfig.SERVICE_CARD_APPROVALS)

    @Provides
    @SingleIn(AppScope::class)
    fun provideServiceCardHttpClient(): ServiceCardHttpClient = ServiceCardHttpClient.create()
}
