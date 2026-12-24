/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.keyboard

import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64

class AndroidImageFilesTest : RobolectricTest() {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `a GIF is animated only when it has more than one frame`() {
        val animated = "R0lGODlhBAAEAIEAAB54yAAAAAAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQACgAAACwAAAAABAAEAAAICQABCBxIsCCAgAAh+QQBCgABAC" +
            "wAAAAABAAEAIH63CgAAAAAAAAAAAAICQABCBxIsCCAgAA7"
        val still = "R0lGODdhBAAEAIEAAB54yAAAAAAAAAAAACwAAAAABAAEAAAICQABCBxIsCCAgAA7"

        assertThat(isAnimated(animated)).isTrue()
        assertThat(isAnimated(still)).isFalse()
    }

    private fun isAnimated(base64: String): Boolean {
        val file = temporaryFolder.newFile().apply { writeBytes(Base64.getDecoder().decode(base64)) }
        val sut = AndroidImageFiles(InstrumentationRegistry.getInstrumentation().context, temporaryFolder.root)
        return sut.facts(file)!!.isAnimated
    }
}
