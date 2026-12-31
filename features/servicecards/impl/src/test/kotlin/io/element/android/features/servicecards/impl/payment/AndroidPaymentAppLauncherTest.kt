/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.element.android.features.servicecards.api.payment.PaymentTarget
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class AndroidPaymentAppLauncherTest : RobolectricTest() {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val launcher = AndroidPaymentAppLauncher(context, CoroutineDispatchers.Default)

    @Test
    fun `opening an app that is not installed starts no activity`() {
        val target = aTarget("org.example.bank")
        assertThat(launcher.isInstalled(target)).isFalse()
        assertThat(launcher.open(target)).isFalse()
        assertThat(shadowOf(context as Application).nextStartedActivity).isNull()
    }

    @Test
    fun `the launcher activity of the first installed package is opened without data or extras`() {
        install("org.example.second")
        install("org.example.third")
        val target = aTarget("org.example.first", "org.example.second", "org.example.third")

        assertThat(launcher.isInstalled(target)).isTrue()
        assertThat(launcher.open(target)).isTrue()

        val started = shadowOf(context as Application).nextStartedActivity
        assertThat(started.component).isEqualTo(ComponentName("org.example.second", "Main"))
        assertThat(started.action).isEqualTo(Intent.ACTION_MAIN)
        assertThat(started.data).isNull()
        assertThat(started.extras).isNull()
        assertThat(shadowOf(context as Application).nextStartedActivity).isNull()
    }

    @Test
    fun `the store listing is opened by package name`() {
        assertThat(launcher.openStore(aTarget(playStoreId = null))).isFalse()
        assertThat(shadowOf(context as Application).nextStartedActivity).isNull()

        assertThat(launcher.openStore(aTarget(playStoreId = "org.example.bank"))).isTrue()
        assertThat(shadowOf(context as Application).nextStartedActivity.data).isEqualTo("market://details?id=org.example.bank".toUri())
    }

    @Test
    fun `opening the store fails when no store app is installed`() {
        shadowOf(context as Application).checkActivities(true)
        assertThat(launcher.openStore(aTarget(playStoreId = "org.example.bank"))).isFalse()
    }

    @Test
    fun `the icon is null for an app that is not installed`() = runTest {
        install("org.example.bank")
        assertThat(launcher.icon(aTarget("org.example.bank"))).isNotNull()
        assertThat(launcher.icon(aTarget("org.example.other"))).isNull()
    }

    private fun install(packageName: String) {
        val component = ComponentName(packageName, "Main")
        val packageManager = shadowOf(context.packageManager)
        packageManager.addActivityIfNotPresent(component)
        packageManager.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }

    private fun aTarget(vararg packageNames: String, playStoreId: String? = null) = PaymentTarget(
        id = "app1a",
        name = "Example Bank",
        detail = null,
        packageNames = packageNames.toList().toImmutableList(),
        playStoreId = playStoreId,
    )
}
