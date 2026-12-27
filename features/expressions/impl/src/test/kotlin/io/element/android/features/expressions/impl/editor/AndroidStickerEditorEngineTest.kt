/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.editor

import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.features.expressions.impl.sticker.StickerImageEncoder
import io.element.android.features.expressions.test.FakeSubjectCutout
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.robolectric.annotation.GraphicsMode
import java.io.File

@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AndroidStickerEditorEngineTest : RobolectricTest() {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun `a photo opens upright, whichever way the camera stored it`() = runTest {
        checkOpensUpright(width = 96, height = 128, openedWidth = 96, openedHeight = 128)
    }

    @Test
    fun `a large photo, which is read at half its size, opens upright too`() = runTest {
        checkOpensUpright(width = 96, height = 2048, openedWidth = 48, openedHeight = 1024)
    }

    @Test
    fun `the saved sticker has the picture where the geometry puts it`() = runTest {
        val picture = aQuarteredPicture(width = 120, height = 80)
        val side = EditorGeometry.CANVAS_SIZE.toFloat()

        someEditorFrames.forEach { frame ->
            val saved = createEngine().render(picture, frame, text = "")

            assertDrawnAt("$frame", saved, picture, EditorGeometry.destination(picture.width, picture.height, side, frame))
        }
    }

    private suspend fun TestScope.checkOpensUpright(width: Int, height: Int, openedWidth: Int, openedHeight: Int) {
        (ExifInterface.ORIENTATION_NORMAL..ExifInterface.ORIENTATION_ROTATE_270).forEach { orientation ->
            val opened = createEngine().load(Uri.fromFile(aStoredPhoto(width, height, orientation)))!!

            assertWithMessage("Orientation $orientation").that(opened.width to opened.height).isEqualTo(openedWidth to openedHeight)
            val whole = FrameRect(left = 0f, top = 0f, right = openedWidth.toFloat(), bottom = openedHeight.toFloat())
            assertDrawnAt("Orientation $orientation", opened, opened, whole)
        }
    }

    /**
     * A JPEG that shows the quartered picture of [width] x [height] once it is turned as [orientation] says.
     * EXIF names the side of the picture that the first row and the first column of the stored pixels are.
     */
    private fun aStoredPhoto(width: Int, height: Int, orientation: Int): File {
        val lastX = width - 1
        val lastY = height - 1
        val isTurned = orientation >= ExifInterface.ORIENTATION_TRANSPOSE
        val stored = aBitmap(width = if (isTurned) height else width, height = if (isTurned) width else height) { column, row ->
            val (x, y) = when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> lastX - column to row
                ExifInterface.ORIENTATION_ROTATE_180 -> lastX - column to lastY - row
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> column to lastY - row
                ExifInterface.ORIENTATION_TRANSPOSE -> row to column
                ExifInterface.ORIENTATION_ROTATE_90 -> lastX - row to column
                ExifInterface.ORIENTATION_TRANSVERSE -> lastX - row to lastY - column
                ExifInterface.ORIENTATION_ROTATE_270 -> row to lastY - column
                else -> column to row
            }
            quarterColor(x, y, width, height)
        }
        val file = File(context.cacheDir, "photo-${width}x$height-$orientation.jpg")
        file.outputStream().use { stored.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            saveAttributes()
        }
        return file
    }

    private fun TestScope.createEngine() = AndroidStickerEditorEngine(
        context = context,
        subjectCutout = FakeSubjectCutout(),
        encoder = StickerImageEncoder(),
        dispatchers = testCoroutineDispatchers(),
    )
}
