/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.di

import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Binds
import dev.zacsweers.metro.ContributesTo
import io.element.android.features.servicecards.api.sheet.ServiceCardSheetState
import io.element.android.features.servicecards.impl.sheet.ServiceCardSheetPresenter
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.di.RoomScope

@BindingContainer
@ContributesTo(RoomScope::class)
interface ServiceCardSheetBindingContainer {
    @Binds
    fun bindServiceCardSheetPresenter(presenter: ServiceCardSheetPresenter): Presenter<ServiceCardSheetState>
}
