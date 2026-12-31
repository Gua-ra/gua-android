/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.api.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import io.element.android.features.servicecards.api.card.ServiceLocale

val LocalServiceLocale = staticCompositionLocalOf<ServiceLocale?> { null }

/** Dialogs and sheets use the resources of the app. Wrap their content again with the value of [LocalServiceLocale]. */
@Composable
fun ProvideServiceLocale(locale: ServiceLocale?, content: @Composable () -> Unit) {
    if (locale == null) {
        CompositionLocalProvider(LocalServiceLocale provides null, content = content)
        return
    }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val localized = remember(context, configuration, locale) {
        val localizedConfiguration = Configuration(configuration).apply { setLocales(LocaleList(locale.locale)) }
        LocalizedContext(context, context.createConfigurationContext(localizedConfiguration).resources)
    }
    CompositionLocalProvider(
        LocalServiceLocale provides locale,
        LocalContext provides localized,
        LocalConfiguration provides localized.resources.configuration,
        LocalResources provides localized.resources,
        content = content,
    )
}

/** Keeps the activity as the base context, which is needed to open pages and apps. A configuration context has no activity. */
private class LocalizedContext(base: Context, private val localizedResources: Resources) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedResources
}
