/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.theme.Theme
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.element.android.libraries.chatbackground.api.ChatBackground
import io.element.android.libraries.chatbackground.api.ChatBackgroundFill
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.mockk.every
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.SensorBuilder
import java.time.Duration
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

private const val FRAME_MILLIS = 16L

/**
 * Compose's test rule stops infinite animations, so these tests run a live wallpaper in a composition of their own, frame by frame. The test
 * shader moves its plate left by one frame width a second, so the colour near the left edge tells the time.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveArtRenderingTest : RobolectricTest() {
    private lateinit var artwork: ChatArtwork
    private lateinit var activity: ComponentActivity
    private lateinit var recomposer: Recomposer
    private val display = BroadcastFrameClock()
    private val handler = Handler(Looper.getMainLooper())
    private var now = 0L
    private var sensorTimeNanos = 0L

    /** One permit for each plate that may load. */
    private val lightPlates = Semaphore(0)
    private val darkPlates = Semaphore(0)
    private val lightLoads = AtomicInteger()
    private var lightFile = LIGHT_PLATE

    private var isDark by mutableStateOf(false)

    @Before
    fun setUp() {
        artwork = mockPlateArtwork()
        every { artwork.plateFile(isLight = true) } answers {
            lightLoads.incrementAndGet()
            lightPlates.acquire()
            lightFile
        }
        every { artwork.plateFile(isLight = false) } answers {
            darkPlates.acquire()
            DARK_PLATE
        }
        // Tiles pause without the window's focus, which setup() alone does not give.
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().windowFocusChanged(true).get()
        val context = handler.asCoroutineDispatcher() + display
        recomposer = Recomposer(context)
        CoroutineScope(context).launch { recomposer.runRecomposeAndApplyChanges() }
    }

    @After
    fun tearDown() {
        lightPlates.release(100)
        darkPlates.release(100)
        recomposer.cancel()
        activity.finish()
        unmockPlateArtwork(artwork)
    }

    @Test
    fun `the still shows until the plate has loaded, then the plate moves from the still's time`() {
        setWallpaper()
        pass(seconds = 1f)
        assertThat(showsPlate()).isFalse()
        lightPlates.release()
        awaitColour(LIGHT_TOP_LEFT)
        pass(seconds = 1f)
        assertColour(LIGHT_TOP_RIGHT)
    }

    @Test
    fun `the wallpaper fades through its still where its time wraps`() = assertFadesThroughStill { Wallpaper(width = 100.dp) }

    @Test
    fun `a tile fades through its still where its time wraps`() = assertFadesThroughStill { Tile() }

    @Test
    fun `a new appearance shows its still until its own plate has loaded, then starts again from the still's time`() {
        lightPlates.release()
        setWallpaper()
        awaitColour(LIGHT_TOP_LEFT)
        pass(seconds = 1f)
        assertColour(LIGHT_TOP_RIGHT)
        isDark = true
        pass(seconds = 0.1f)
        assertThat(showsPlate()).isFalse()
        darkPlates.release()
        awaitColour(DARK)
        isDark = false
        lightPlates.release()
        awaitColour(LIGHT_TOP_LEFT)
    }

    @Test
    fun `a new size keeps the old plate until its own has loaded`() {
        var width by mutableStateOf(100.dp)
        lightPlates.release()
        setWallpaper { width }
        awaitColour(LIGHT_TOP_LEFT)
        pass(seconds = 1f)
        width = 120.dp
        awaitUntil { lightLoads.get() == 2 }
        assertThat(lightLoads.get()).isEqualTo(2)
        assertColour(LIGHT_TOP_RIGHT)
        lightFile = DARK_PLATE
        lightPlates.release()
        awaitColour(DARK)
    }

    @Test
    fun `the still follows the tilt only while it shows`() {
        val sensorManager = activity.getSystemService(SensorManager::class.java)
        shadowOf(sensorManager).addSensor(SensorBuilder.newBuilder().setType(Sensor.TYPE_GYROSCOPE).build())
        setWallpaper()
        pass(seconds = 0.1f)
        assertThat(sensorManager.redrawsOnTilt()).isTrue()
        lightPlates.release()
        awaitColour(LIGHT_TOP_LEFT)
        pass(seconds = 0.1f)
        assertThat(sensorManager.redrawsOnTilt()).isFalse()
        isDark = true
        pass(seconds = 0.1f)
        assertThat(showsPlate()).isFalse()
        assertThat(sensorManager.redrawsOnTilt()).isTrue()
    }

    @Test
    fun `a plate that fails leaves the still in the chat, also the next time the chat opens`() {
        lightFile = "missing.webp"
        lightPlates.release()
        var isOpen by mutableStateOf(true)
        setContent { if (isOpen) Wallpaper(width = 100.dp) }
        awaitUntil { !LiveWallpaperSession.isAvailable(artwork) }
        assertThat(LiveWallpaperSession.isAvailable(artwork)).isFalse()
        assertThat(showsPlate()).isFalse()
        isOpen = false
        pass(seconds = 0.1f)
        isOpen = true
        pass(seconds = 0.5f)
        assertThat(showsPlate()).isFalse()
        assertThat(lightLoads.get()).isEqualTo(1)
    }

    @Test
    fun `once the chat or the gallery closes, the compiled shader no longer holds the plate`() {
        val shader = { runBlocking { LiveWallpaperShaders.get(activity, artwork)!! } }
        listOf<@Composable () -> Unit>({ Wallpaper(width = 100.dp) }, { Tile() }).forEach { screen ->
            var isOpen by mutableStateOf(true)
            setContent { if (isOpen) screen() }
            lightPlates.release()
            awaitColour(LIGHT_TOP_LEFT)
            assertThat(shader().drawn(plate = null).getPixel(4, 8)).isEqualTo(LIGHT_TOP_LEFT)
            isOpen = false
            pass(seconds = 0.1f)
            assertThat(shader().drawn(plate = null).getPixel(4, 8)).isEqualTo(Color.BLACK)
        }
    }

    @Test
    fun `a tile animates from its still once its plate has loaded, holds under a dialog and below half visible, and stops out of view`() {
        var isCovered by mutableStateOf(false)
        var top by mutableStateOf(0.dp)
        setContent { Tile(isCovered = isCovered, top = top) }
        pass(seconds = 0.5f)
        assertThat(showsPlate()).isFalse()
        lightPlates.release()
        awaitColour(LIGHT_TOP_LEFT)
        assertColour(LIGHT_BOTTOM_RIGHT, x = 90, y = 180)
        isCovered = true
        pass(seconds = 2f)
        assertColour(LIGHT_TOP_LEFT)
        isCovered = false
        pass(seconds = 1f)
        assertColour(LIGHT_TOP_RIGHT)
        top = (-101).dp
        pass(seconds = 0.1f)
        assertColour(LIGHT_BOTTOM_RIGHT)
        top = 0.dp
        repeat(10) {
            nextFrame()
            assertColour(LIGHT_TOP_RIGHT)
        }
        top = (-200).dp
        pass(seconds = 0.1f)
        top = 0.dp
        pass(seconds = 0.1f)
        assertThat(showsPlate()).isFalse()
        lightPlates.release()
        awaitColour(LIGHT_TOP_LEFT)
    }

    @Test
    fun `a tile in a new appearance shows its still until its own plate has loaded`() {
        setContent { Tile() }
        lightPlates.release()
        awaitColour(LIGHT_TOP_LEFT)
        isDark = true
        pass(seconds = 0.2f)
        assertThat(showsPlate()).isFalse()
        darkPlates.release()
        awaitColour(DARK)
    }

    /** Starts 2 s before the wrap. At the wrap only the still shows, not the window under it. */
    private fun assertFadesThroughStill(content: @Composable () -> Unit) {
        every { artwork.stillTime } returns 1_798f
        val empty = colour()
        val fallback = (artwork.fallbackPreset.fill(isLight = true) as ChatBackgroundFill.Solid).color.toInt()
        setContent(content)
        // The still decodes in real time, which one test frame does not wait for.
        awaitUntil { !isClose(colour(), fallback) }
        val still = colour()
        assertThat(isClose(still, empty)).isFalse()
        lightPlates.release()
        awaitColour(LIGHT_TOP_RIGHT)
        pass(seconds = 1.98f)
        assertColour(still)
        pass(seconds = 1.1f)
        assertThat(showsPlate()).isTrue()
    }

    private fun setContent(content: @Composable () -> Unit) {
        activity.setContent(parent = recomposer, content = content)
        nextFrame()
    }

    private fun setWallpaper(width: () -> Dp = { 100.dp }) = setContent { Wallpaper(width()) }

    @Composable
    private fun Wallpaper(width: Dp) {
        ElementTheme(theme = if (isDark) Theme.Dark else Theme.Light, applySystemBarsUpdate = false) {
            Box(Modifier.size(width, 200.dp)) {
                ChatBackgroundCanvas(background = ChatBackground.Art(artwork), live = LiveWallpaperCues())
            }
        }
    }

    @Composable
    private fun Tile(isCovered: Boolean = false, top: Dp = 0.dp) {
        ElementTheme(theme = if (isDark) Theme.Dark else Theme.Light, applySystemBarsUpdate = false) {
            val thumbnails = rememberLiveThumbnails(isCovered = isCovered, isScrolling = { false })
            Box(Modifier.size(100.dp, 200.dp).liveThumbnailViewport(thumbnails)) {
                Box(Modifier.offset(y = top).fillMaxSize()) {
                    ChatBackgroundCanvas(background = ChatBackground.Art(artwork), thumbnails = thumbnails)
                }
            }
        }
    }

    private fun pass(seconds: Float) = repeat((seconds * 1_000 / FRAME_MILLIS).toInt()) { nextFrame() }

    /** Loading runs on other threads in real time, which the display's clock does not count. */
    private fun nextFrame() {
        Thread.sleep(1)
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MILLIS))
        now += FRAME_MILLIS * 1_000_000
        display.sendFrame(now)
        shadowOf(Looper.getMainLooper()).idle()
        draw()
    }

    /** The display sends no frame meanwhile, so nothing else redraws the window. */
    private fun SensorManager.redrawsOnTilt(): Boolean {
        var redraws = false
        val listener = ViewTreeObserver.OnPreDrawListener {
            redraws = true
            true
        }
        val observer = activity.window.decorView.viewTreeObserver
        observer.addOnPreDrawListener(listener)
        repeat(5) {
            sensorTimeNanos += 20_000_000
            sendRotationRate(sensorTimeNanos, rateY = -0.8f)
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MILLIS))
        }
        observer.removeOnPreDrawListener(listener)
        return redraws
    }

    private fun draw(): Bitmap {
        val view = activity.window.decorView
        return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { bitmap ->
            var result: Int? = null
            PixelCopy.request(activity.window, bitmap, { result = it }, handler)
            shadowOf(Looper.getMainLooper()).idle()
            assertThat(result).isEqualTo(PixelCopy.SUCCESS)
        }
    }

    private fun colour(x: Int = 10, y: Int = 50) = draw().getPixel(x, y)

    private fun showsPlate() = listOf(LIGHT_TOP_LEFT, LIGHT_TOP_RIGHT, DARK).any { isClose(colour(), it) }

    private fun awaitColour(expected: Int) {
        awaitUntil { isClose(colour(), expected) }
        assertColour(expected)
    }

    private fun awaitUntil(condition: () -> Boolean) {
        var frames = 0
        while (!condition() && frames++ < 1_000) nextFrame()
    }

    private fun assertColour(expected: Int, x: Int = 10, y: Int = 50) {
        val actual = colour(x, y)
        assertWithMessage("%s is not %s", Integer.toHexString(actual), Integer.toHexString(expected)).that(isClose(actual, expected)).isTrue()
    }

    /** The grain shifts every colour a little. */
    private fun isClose(a: Int, b: Int) = listOf(Color::red, Color::green, Color::blue).all { abs(it(a) - it(b)) < 30 }
}
