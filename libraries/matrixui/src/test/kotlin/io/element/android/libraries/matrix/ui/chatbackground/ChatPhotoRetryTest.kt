/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.After
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class ChatPhotoRetryTest : RobolectricTest() {
    private val requests = AtomicInteger()
    private val retries = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    @After
    fun tearDown() {
        SingletonImageLoader.reset()
    }

    @Test
    fun `a photo that failed to download is tried again once per signal, until its file is refused`() = runAndroidComposeUiTest<ComponentActivity> {
        val errors = listOf(IOException("offline"), IOException("offline"), IllegalStateException("too large"))
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(activity!!)
                .components {
                    add(Interceptor { chain -> ErrorResult(null, chain.request, errors[requests.getAndIncrement()]) })
                }
                .build()
        )
        setContent {
            CompositionLocalProvider(LocalChatPhotoRetries provides retries) {
                ChatBackgroundCanvas(background = aChatBackgroundPhoto(), modifier = Modifier.size(90.dp, 160.dp))
            }
        }

        waitUntil(timeoutMillis = 5_000) { retries.subscriptionCount.value == 1 }
        assertThat(requests.get()).isEqualTo(1)

        retries.tryEmit(Unit)
        waitUntil(timeoutMillis = 5_000) { requests.get() == 2 && retries.subscriptionCount.value == 1 }
        waitForIdle()
        assertThat(requests.get()).isEqualTo(2)

        retries.tryEmit(Unit)
        waitUntil(timeoutMillis = 5_000) { requests.get() == 3 }
        waitForIdle()
        assertThat(retries.subscriptionCount.value).isEqualTo(0)
    }
}
