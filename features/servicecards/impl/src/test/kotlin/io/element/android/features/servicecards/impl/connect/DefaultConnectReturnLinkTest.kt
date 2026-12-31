/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.connect

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class DefaultConnectReturnLinkTest : RobolectricTest() {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val returnLink = DefaultConnectReturnLink(context)

    @Test
    fun `the return link opens this app only when the system resolves it to this package`() {
        assertThat(returnLink.opensThisApp()).isFalse()

        resolveTo("org.example.browser")
        assertThat(returnLink.opensThisApp()).isFalse()

        resolveTo(context.packageName)
        assertThat(returnLink.opensThisApp()).isTrue()
    }

    @Suppress("DEPRECATION")
    private fun resolveTo(packageName: String) {
        val intent = Intent(Intent.ACTION_VIEW, ConnectReturnLink.ADDRESS.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        val info = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                this.packageName = packageName
                name = "Main"
                applicationInfo = ApplicationInfo().apply { this.packageName = packageName }
            }
        }
        shadowOf(context.packageManager).setResolveInfosForIntent(intent, listOf(info))
    }
}
