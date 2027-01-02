/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import androidx.core.content.getSystemService
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.element.android.services.appnavstate.test.FakeAppForegroundStateService
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidPaymentCodeClipboardTest : RobolectricTest() {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clipboardManager = checkNotNull(context.getSystemService<ClipboardManager>())
    private val clock = FakeSystemClock(epochMillisResult = NOW)
    private val foreground = FakeAppForegroundStateService()
    private val clipboard = AndroidPaymentCodeClipboard(context, clock, foreground)

    @Test
    fun `a copied code is marked as sensitive`() {
        assertThat(clipboard.copy("A code", expiresAt = NOW + 1_000)).isTrue()
        assertThat(text()).isEqualTo("A code")
        val description = checkNotNull(clipboardManager.primaryClipDescription)
        assertThat(description.extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE)).isTrue()
        assertThat(description.label.toString()).isEmpty()
    }

    @Test
    fun `clear removes only payment codes copied by this app`() {
        clipboard.copy("A code", expiresAt = NOW + 1_000)
        clipboard.clear()
        assertThat(text()).isNull()

        copySomethingElse()
        clipboard.clear()
        assertThat(text()).isEqualTo("Something else")
    }

    @Test
    fun `a copied code is removed when it expires`() = runTest {
        follow()
        clipboard.copy("A code", expiresAt = NOW + 60_000)
        pass(59_999)
        assertThat(text()).isEqualTo("A code")
        pass(1)
        assertThat(text()).isNull()
    }

    @Test
    fun `a newly copied code uses its own expiry`() = runTest {
        follow()
        clipboard.copy("A code", expiresAt = NOW + 60_000)
        pass(30_000)
        clipboard.copy("Another code", expiresAt = NOW + 90_000)
        pass(59_999)
        assertThat(text()).isEqualTo("Another code")
        pass(1)
        assertThat(text()).isNull()
    }

    @Test
    fun `other content copied after the code is retained`() = runTest {
        follow()
        clipboard.copy("A code", expiresAt = NOW + 60_000)
        runCurrent()
        copySomethingElse()
        pass(60_000)
        assertThat(text()).isEqualTo("Something else")
    }

    @Test
    fun `an expired code is removed when the app returns to the foreground`() = runTest {
        follow()
        clipboard.copy("A code", expiresAt = NOW + 60_000)
        runCurrent()
        foreground.givenIsInForeground(false)
        pass(120_000)
        assertThat(text()).isEqualTo("A code")

        foreground.givenIsInForeground(true)
        runCurrent()
        assertThat(text()).isNull()
    }

    @Test
    fun `an expired code copied by a previous app process is removed`() = runTest {
        AndroidPaymentCodeClipboard(context, clock, foreground).copy("A code", expiresAt = NOW + 60_000)
        clock.epochMillisResult = NOW + 60_000
        follow()
        assertThat(text()).isNull()
    }

    private fun TestScope.follow() {
        backgroundScope.launch { clipboard.followExpiry() }
        runCurrent()
    }

    private fun TestScope.pass(millis: Long) {
        runCurrent()
        clock.epochMillisResult += millis
        advanceTimeBy(millis)
        runCurrent()
    }

    private fun copySomethingElse() = clipboardManager.setPrimaryClip(ClipData.newPlainText("", "Something else"))

    private fun text(): String? = clipboardManager.primaryClip?.getItemAt(0)?.text?.toString()

    private companion object {
        const val NOW = 1_000_000L
    }
}
