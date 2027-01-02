/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.securebackup.impl.reset.root

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.features.securebackup.impl.R
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.ensureCalledOnce
import io.element.android.tests.testutils.pressBack
import io.element.android.tests.testutils.pressBackKey
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.annotation.Config

class ResetIdentityRootViewTest : RobolectricTest() {
    @Test
    fun `pressing the back HW button invokes the expected callback`() = runAndroidComposeUiTest {
        ensureCalledOnce {
            setResetRootView(
                ResetIdentityRootState(displayConfirmationDialog = false, canRecoverFromOtherDevice = false, eventSink = {}),
                onBack = it,
            )
            pressBackKey()
        }
    }

    @Test
    fun `clicking on the back navigation button invokes the expected callback`() = runAndroidComposeUiTest {
        ensureCalledOnce {
            setResetRootView(
                ResetIdentityRootState(displayConfirmationDialog = false, canRecoverFromOtherDevice = false, eventSink = {}),
                onBack = it,
            )
            pressBack()
        }
    }

    @Test
    @Config(qualifiers = "h720dp")
    fun `clicking the reset button emits the Continue event`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<ResetIdentityRootEvent>()
        setResetRootView(
            ResetIdentityRootState(displayConfirmationDialog = false, canRecoverFromOtherDevice = false, eventSink = eventsRecorder),
        )
        clickOn(R.string.gua_encryption_reset_required_action)
        eventsRecorder.assertSingle(ResetIdentityRootEvent.Continue)
    }

    @Test
    @Config(qualifiers = "h720dp")
    fun `clicking the reset button emits the Continue event when recovery from another device is available`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<ResetIdentityRootEvent>()
        setResetRootView(
            ResetIdentityRootState(displayConfirmationDialog = false, canRecoverFromOtherDevice = true, eventSink = eventsRecorder),
        )
        clickOn(R.string.gua_encryption_reset_required_action)
        eventsRecorder.assertSingle(ResetIdentityRootEvent.Continue)
    }

    @Test
    fun `confirming the dialog starts the reset`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<ResetIdentityRootEvent>()
        ensureCalledOnce {
            setResetRootView(
                ResetIdentityRootState(displayConfirmationDialog = true, canRecoverFromOtherDevice = false, eventSink = eventsRecorder),
                onContinue = it,
            )
            clickOn(R.string.gua_encryption_reset_confirmation_action)
        }
        eventsRecorder.assertSingle(ResetIdentityRootEvent.DismissDialog)
    }

    @Test
    fun `dismissing the dialog does not start the reset`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<ResetIdentityRootEvent>()
        setResetRootView(
            ResetIdentityRootState(displayConfirmationDialog = true, canRecoverFromOtherDevice = false, eventSink = eventsRecorder),
        )
        clickOn(CommonStrings.action_cancel)
        eventsRecorder.assertSingle(ResetIdentityRootEvent.DismissDialog)
    }

    // GUA FORK: the recovery option appears only when the state says another device holds the keys.
    @Test
    fun `clicking on recover from another device invokes the expected callback`() = runAndroidComposeUiTest {
        ensureCalledOnce {
            setResetRootView(
                ResetIdentityRootState(displayConfirmationDialog = false, canRecoverFromOtherDevice = true, eventSink = {}),
                onRecoverFromOtherDevice = it,
            )
            clickOn(R.string.gua_encryption_recover_from_other_device_action)
        }
    }
}

private fun AndroidComposeUiTest<ComponentActivity>.setResetRootView(
    state: ResetIdentityRootState,
    onBack: () -> Unit = EnsureNeverCalled(),
    onContinue: () -> Unit = EnsureNeverCalled(),
    onRecoverFromOtherDevice: () -> Unit = EnsureNeverCalled(),
) {
    setContent {
        ResetIdentityRootView(state = state, onContinue = onContinue, onRecoverFromOtherDevice = onRecoverFromOtherDevice, onBack = onBack)
    }
}
