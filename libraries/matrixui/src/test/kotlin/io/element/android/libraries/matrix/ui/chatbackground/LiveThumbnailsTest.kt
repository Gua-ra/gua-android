/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.chatbackground

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.libraries.chatbackground.api.ChatArtwork
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test

private const val MS = 1_000_000L
private const val VSYNC_60_HZ = 16_666_667L

private val VIEWPORT = IntRect(0, 200, 1000, 2200)
private val TILE = IntSize(200, 400)

@OptIn(ExperimentalCoroutinesApi::class)
class LiveThumbnailsTest {
    @After
    fun tearDown() = LiveWallpaperSession.reset()

    @Test
    fun `a tile counts as visible from half of its area inside the viewport`() {
        // The viewport starts under a bar of 200 px, so a tile at 0 has half of its height behind it.
        assertThat(isInView(IntOffset(0, 0))).isTrue()
        assertThat(isInView(IntOffset(0, -1))).isFalse()
        assertThat(isInView(IntOffset(0, 2000))).isTrue()
        assertThat(isInView(IntOffset(0, 2001))).isFalse()
        assertThat(isInView(IntOffset(-100, 1000))).isTrue()
        assertThat(isInView(IntOffset(-101, 1000))).isFalse()
        // Over half of each side shows, but not half of the area.
        assertThat(isInView(IntOffset(-60, 1940))).isFalse()
        assertThat(isInView(IntOffset(0, 5000))).isFalse()
    }

    @Test
    fun `the tiles nearest the centre of the viewport come first, and the gallery's order breaks a tie`() {
        val centre = IntOffset(400, 1000)
        val sides = listOf(IntOffset(200, 1000), IntOffset(600, 1000))
        val rows = listOf(IntOffset(400, 400), IntOffset(400, 1600))
        val shuffled = listOf(rows[1], sides[1], centre, rows[0], sides[0])
        fun inView(isRtl: Boolean) = liveThumbnailsInView(shuffled, VIEWPORT, isRtl) { IntRect(it, TILE) }
        assertThat(inView(isRtl = false)).containsExactly(centre, sides[0], sides[1], rows[0], rows[1]).inOrder()
        assertThat(inView(isRtl = true)).containsExactly(centre, sides[1], sides[0], rows[0], rows[1]).inOrder()
    }

    @Test
    fun `tiles start one at a time from the centre, each once the one before it has drawn`() = runThumbnailsTest {
        val far = addTile(ChatArtwork.Silk, IntOffset(0, 1000))
        val near = addTile(ChatArtwork.GlassDrops, IntOffset(400, 1000))
        val next = addTile(ChatArtwork.GlassDrops, IntOffset(600, 1000))
        run()
        assertThat(loads).containsExactly(near)
        assertThat(live()).containsExactly(near)
        draw()
        assertThat(loads).containsExactly(near, next).inOrder()
        draw()
        draw()
        assertThat(loads).containsExactly(near, next, far).inOrder()
        assertThat(live()).containsExactly(near, next, far)
    }

    @Test
    fun `nothing starts while the screen scrolls, and a running tile keeps going`() = runThumbnailsTest {
        val running = addTile(ChatArtwork.Silk, IntOffset(400, 1000))
        run()
        draw()
        set { isScrolling = true }
        val waiting = addTile(ChatArtwork.GlassDrops, IntOffset(600, 1000))
        frame(0)
        frame(70)
        assertThat(live()).containsExactly(running)
        assertThat(running.run!!.clock.time - ChatArtwork.Silk.stillTime).isWithin(1e-4f).of(0.07f)
        assertThat(loads).containsExactly(running)
        set { isScrolling = false }
        assertThat(live()).containsExactly(running, waiting)
    }

    @Test
    fun `a scroll that begins while a tile loads keeps it from starting until the scroll ends`() = runThumbnailsTest {
        val tile = addTile(ChatArtwork.Silk, IntOffset(400, 1000))
        val loading = CompletableDeferred<Unit>().also { loadGate = it }
        run()
        set { isScrolling = true }
        loading.complete(Unit)
        settle()
        assertThat(live()).isEmpty()
        set { isScrolling = false }
        assertThat(live()).containsExactly(tile)
    }

    @Test
    fun `a tile below half visible holds its frame, and goes on from it once half visible again, also during a scroll`() = runThumbnailsTest {
        val tile = addTile(ChatArtwork.GlassDropsBlue, IntOffset(400, 1000))
        val other = addTile(ChatArtwork.Silk, IntOffset(600, 1000))
        run()
        repeat(2) { draw() }
        frame(0)
        frame(70)
        val firstRun = tile.run!!
        val heldAt = firstRun.clock.time
        assertThat(heldAt).isGreaterThan(ChatArtwork.GlassDropsBlue.stillTime)
        set { isScrolling = true }
        move(tile, IntOffset(400, -10))
        assertThat(moving(atMillis = 140)).containsExactly(other)
        assertThat(firstRun.clock.time).isEqualTo(heldAt)
        move(tile, IntOffset(400, 800))
        assertThat(moving(atMillis = 280)).containsExactly(tile, other)
        assertThat(firstRun.clock.time).isWithin(1e-4f).of(heldAt + 0.07f)
        assertThat(tile.run).isSameInstanceAs(firstRun)
        assertThat(loads).containsExactly(tile, other).inOrder()
    }

    @Test
    fun `a tile lets go of its run once none of it shows, also during a scroll, and starts again from the still`() = runThumbnailsTest {
        val tile = addTile(ChatArtwork.GlassDropsBlue, IntOffset(400, 1000))
        run()
        draw()
        frame(0)
        frame(70)
        val firstRun = tile.run!!
        set { isScrolling = true }
        move(tile, IntOffset(400, -199))
        assertThat(tile.run).isSameInstanceAs(firstRun)
        move(tile, IntOffset(400, -200))
        assertThat(tile.run).isNull()
        move(tile, IntOffset(400, 800))
        assertThat(tile.run).isNull()
        set { isScrolling = false }
        assertThat(tile.run).isNotNull()
        assertThat(tile.run).isNotSameInstanceAs(firstRun)
        assertThat(tile.run!!.clock.time).isEqualTo(ChatArtwork.GlassDropsBlue.stillTime)
    }

    @Test
    fun `a tile that leaves the screen lets go of its run`() = runThumbnailsTest {
        val tile = addTile(ChatArtwork.Silk, IntOffset(400, 1000))
        run()
        draw()
        thumbnails.remove(tile)
        settle()
        assertThat(tile.run).isNull()
        assertThat(thumbnails.artworksToAnimate).isEmpty()
    }

    @Test
    fun `a pause holds the frame and starts nothing, and the time paused does not count`() = runThumbnailsTest {
        val tile = addTile(ChatArtwork.Silk, IntOffset(400, 1000))
        run()
        draw()
        frame(0)
        frame(70)
        val pausedAt = tile.run!!.clock.time
        set { motion = WallpaperMotion.Paused }
        val waiting = addTile(ChatArtwork.GlassDrops, IntOffset(600, 1000))
        frame(1_000)
        assertThat(tile.run!!.clock.time).isEqualTo(pausedAt)
        assertThat(waiting.run).isNull()
        set { motion = WallpaperMotion.Animating }
        assertThat(waiting.run).isNotNull()
        frame(60_000)
        assertThat(tile.run!!.clock.time).isEqualTo(pausedAt)
        frame(60_070)
        assertThat(tile.run!!.clock.time).isWithin(1e-4f).of(pausedAt + 0.07f)
    }

    @Test
    fun `a still condition shows every still, and the tiles start again after it`() = runThumbnailsTest {
        val tiles = listOf(addTile(ChatArtwork.Silk, IntOffset(400, 1000)), addTile(ChatArtwork.GlassDrops, IntOffset(600, 1000)))
        run()
        repeat(2) { draw() }
        assertThat(live()).hasSize(2)
        set { motion = WallpaperMotion.Still }
        assertThat(live()).isEmpty()
        assertThat(thumbnails.artworksToAnimate).isEmpty()
        set { motion = WallpaperMotion.Animating }
        repeat(2) { draw() }
        assertThat(live()).containsExactlyElementsIn(tiles)
    }

    @Test
    fun `the tiles draw at 15 fps together on 60, 90 and 120 Hz displays`() {
        listOf(VSYNC_60_HZ to 4, 11_111_111L to 6, 8_333_333L to 8).forEach { (vsync, vsyncsPerFrame) ->
            runThumbnailsTest {
                val first = addTile(ChatArtwork.Silk, IntOffset(400, 1000))
                val second = addTile(ChatArtwork.GlassDropsBlue, IntOffset(600, 1000))
                run()
                frameNanos(0)
                // The second one starts between two frames.
                draw()
                val drawn = (1..vsyncsPerFrame * 4).filter { index ->
                    val before = live().map { it.run!!.clock.time }
                    frameNanos(index * vsync)
                    live().map { it.run!!.clock.time } != before
                }
                assertWithMessage("$vsync").that(drawn).isEqualTo((1..4).map { it * vsyncsPerFrame })
                assertThat(first.run!!.clock.time - ChatArtwork.Silk.stillTime).isWithin(1e-3f).of(4 * vsyncsPerFrame * vsync / 1e9f)
                // Its clock counts from its own first frame.
                assertThat(second.run!!.clock.time - ChatArtwork.GlassDropsBlue.stillTime).isWithin(1e-3f).of(3 * vsyncsPerFrame * vsync / 1e9f)
            }
        }
    }

    @Test
    fun `at most 16 tiles run, the nearest ones, and a scroll past the limit stops none of those still in view`() = runThumbnailsTest {
        val tiles = (0 until 20).map { index -> addTile(ChatArtwork.Silk, IntOffset(400, 1000), size = IntSize(200, 400 + 2 * index)) }
        run()
        repeat(20) { draw() }
        assertThat(MAX_LIVE_THUMBNAILS).isEqualTo(16)
        assertThat(live()).containsExactlyElementsIn(tiles.take(16))
        set { isScrolling = true }
        move(tiles[0], IntOffset(400, 1700))
        assertThat(moving(atMillis = 0)).containsExactlyElementsIn(tiles.take(16))
        set { isScrolling = false }
        repeat(20) { draw() }
        assertThat(moving(atMillis = 140)).containsExactlyElementsIn(tiles.subList(1, 17))
    }

    @Test
    fun `a held tile leaves its place to the next one, and takes one again when it comes back during a scroll`() = runThumbnailsTest {
        val tiles = (0 until 17).map { index -> addTile(ChatArtwork.Silk, IntOffset(400, 1000), size = IntSize(200, 400 + 2 * index)) }
        run()
        repeat(16) { draw() }
        assertThat(live()).containsExactlyElementsIn(tiles.take(16))
        move(tiles[0], IntOffset(400, -10))
        assertThat(live()).containsExactlyElementsIn(tiles)
        assertThat(moving(atMillis = 0)).containsExactlyElementsIn(tiles.drop(1))
        set { isScrolling = true }
        move(tiles[0], IntOffset(400, 1000))
        assertThat(moving(atMillis = 140)).containsExactlyElementsIn(tiles.take(16))
    }

    @Test
    fun `slow frames stop the thumbnails for the session, not the chat's wallpaper`() = runThumbnailsTest {
        addTile(ChatArtwork.Silk, IntOffset(400, 1000))
        run()
        draw()
        repeat(60) { frame(it * 100L) }
        assertThat(LiveWallpaperSession.areThumbnailsOverFrameBudget).isFalse()
        repeat(WATCHDOG_MINIMUM_FRAMES + 20) { frame(10_000 + it * 120L) }
        assertThat(LiveWallpaperSession.areThumbnailsOverFrameBudget).isTrue()
        assertThat(LiveWallpaperSession.isOverFrameBudget).isFalse()
    }

    @Test
    fun `frames that starting tiles hold up are not slow frames`() = runThumbnailsTest {
        val tiles = (0 until 8).map { addTile(ChatArtwork.Silk, IntOffset(400, 1000 + it)) }
        run()
        // Each start holds up the next two frames, so without a new window they would all be slow.
        repeat(16) { index ->
            if (index % 2 == 0) draw()
            frame(index * 150L)
        }
        assertThat(live()).containsExactlyElementsIn(tiles)
        repeat(60) { frame(10_000 + it * 67L) }
        assertThat(LiveWallpaperSession.areThumbnailsOverFrameBudget).isFalse()
    }

    @Test
    fun `an artwork that fails keeps its still and does not hold up the others`() = runThumbnailsTest {
        val broken = addTile(ChatArtwork.Silk, IntOffset(400, 1000))
        val sameArtwork = addTile(ChatArtwork.Silk, IntOffset(600, 1000))
        val other = addTile(ChatArtwork.GlassDrops, IntOffset(0, 1000))
        failing = ChatArtwork.Silk
        run()
        draw()
        assertThat(live()).containsExactly(other)
        assertThat(loads).containsExactly(broken, other).inOrder()
        assertThat(sameArtwork.run).isNull()
        assertThat(thumbnails.artworksToAnimate).containsExactly(ChatArtwork.GlassDrops)
    }

    private fun isInView(position: IntOffset): Boolean = liveThumbnailsInView(listOf(position), VIEWPORT, isRtl = false) { IntRect(it, TILE) }.isNotEmpty()

    private fun runThumbnailsTest(block: suspend Harness.() -> Unit) = runTest { Harness(this).block() }
}

/** Stands in for the screen and the display: tiles draw and frames pass only when a test says so. */
@OptIn(ExperimentalCoroutinesApi::class)
private class Harness(private val scope: TestScope) {
    var motion by mutableStateOf(WallpaperMotion.Animating)
    var isScrolling by mutableStateOf(false)
    var failing: ChatArtwork? = null
    var loadGate: CompletableDeferred<Unit>? = null
    val loads = mutableListOf<LiveThumbnailTile>()

    val thumbnails = LiveThumbnails(
        motion = { motion },
        isScrolling = { isScrolling },
        isRtl = { false },
        load = { tile ->
            loads += tile
            loadGate?.await()
            if (tile.artwork == failing) {
                LiveWallpaperSession.reportUnavailable(tile.artwork)
                null
            } else {
                LiveThumbnailRun(shader = mockk(), plate = null, stillTime = tile.artwork.stillTime)
            }
        },
    ).apply { viewport = VIEWPORT }

    private val frames = BroadcastFrameClock()
    private val bounds = mutableMapOf<LiveThumbnailTile, (IntRect) -> Unit>()

    fun run() {
        scope.backgroundScope.launch(frames) { thumbnails.run() }
        settle()
    }

    fun addTile(artwork: ChatArtwork, position: IntOffset, size: IntSize = TILE): LiveThumbnailTile {
        val state = mutableStateOf<IntRect?>(IntRect(position, size))
        val tile = LiveThumbnailTile(artwork, isLight = true, bounds = state)
        bounds[tile] = { state.value = it }
        thumbnails.add(tile)
        settle()
        return tile
    }

    fun move(tile: LiveThumbnailTile, position: IntOffset) = set { bounds.getValue(tile)(IntRect(position, tile.bounds!!.size)) }

    fun live() = bounds.keys.filter { it.run != null }

    /** The tiles that two frames move. The first one is only where a held tile's clock starts again. */
    fun moving(atMillis: Long): List<LiveThumbnailTile> {
        frame(atMillis)
        val before = live().associateWith { it.run!!.clock.time }
        frame(atMillis + 70)
        return live().filter { it.run!!.clock.time != before[it] }
    }

    fun set(change: () -> Unit) {
        change()
        settle()
    }

    /** Every live tile draws. */
    fun draw() = set { live().forEach { it.run!!.hasDrawn = true } }

    fun frame(timeMillis: Long) = frameNanos(timeMillis * MS)

    fun frameNanos(timeNanos: Long) {
        frames.sendFrame(timeNanos)
        settle()
    }

    /** A coroutine's own writes notify the others only once they are applied. */
    fun settle() = repeat(3) {
        Snapshot.sendApplyNotifications()
        scope.runCurrent()
    }
}
