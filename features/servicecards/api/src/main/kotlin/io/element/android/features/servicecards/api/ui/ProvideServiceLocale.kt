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

/** The language of the card or sheet being drawn, or null for the app language. */
val LocalServiceLocale = staticCompositionLocalOf<ServiceLocale?> { null }

/**
 * Draws [content] in [locale], or in the app language when it is null. A dialog or a sheet starts again from the app's
 * resources, so its content has to be wrapped as well, with [LocalServiceLocale].
 */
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

/** Keeps the activity behind it, which a configuration context would not, so that pages and apps still open from it. */
private class LocalizedContext(base: Context, private val localizedResources: Resources) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedResources
}
