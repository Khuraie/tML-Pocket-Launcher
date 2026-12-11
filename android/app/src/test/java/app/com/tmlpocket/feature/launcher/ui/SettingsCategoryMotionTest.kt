package app.com.tmlpocket.feature.launcher.ui

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class SettingsCategoryMotionTest {
    @Test fun markerTravelsThroughIntermediatePositionsOnBothAxes() {
        fun frame(from: Rect, to: Rect, millis: Int) =
            TargetBasedAnimation(settingsIndicatorTravel, Rect.VectorConverter, from, to)
                .getValueFromNanos(millis * 1_000_000L)
        val start = Rect(0f, 0f, 164f, 40f)
        for (end in listOf(Rect(0f, 264f, 164f, 304f), Rect(350f, 0f, 432f, 36f))) {
            val midway = frame(start, end, 200)
            assertNotEquals(start, midway)
            assertNotEquals(end, midway)
            assertEquals(end, frame(start, end, 400))
            assertEquals(midway, frame(midway, start, 0))
            assertEquals(start, frame(midway, start, 400))
        }
    }

    private class Frames(val clock: BroadcastFrameClock) {
        var millis = 0L
        suspend fun advance(n: Int) {
            repeat(n) {
                yield()
                clock.sendFrame(millis * 1_000_000L)
                millis += 10
                yield()
            }
        }
    }
    private fun withFrames(body: suspend CoroutineScope.(Frames) -> Unit) {
        val clock = BroadcastFrameClock()
        runBlocking(clock) { body(Frames(clock)) }
    }

    @Test fun firstEntryStartsOnePaneWidthToTheRight() = withFrames { frames ->
        val pane = SettingsPaneMotion("外观", animate = true)
        assertEquals(380, pane.offsetPx(380))
        assertEquals(900, pane.offsetPx(900))
        val enter = launch { pane.show("外观", true) }
        frames.advance(20)
        assertTrue(pane.offsetPx(900) in 1..899)
        frames.advance(35)
        assertTrue(enter.isCompleted)
        assertEquals(0, pane.offsetPx(900))
        assertEquals(1f, pane.alpha, .001f)
    }

    @Test fun previousSectionFadesBeforeNextOneSlidesIn() = withFrames { frames ->
        val pane = SettingsPaneMotion("游戏补丁", animate = false)
        val change = launch { pane.show("存储", true) }
        frames.advance(9)
        assertEquals("游戏补丁", pane.section)
        assertTrue(pane.alpha > 0f && pane.alpha < 1f)
        assertEquals(0, pane.offsetPx(600))
        frames.advance(15)
        assertEquals("存储", pane.section)
        assertTrue(pane.offsetPx(600) in 1..599)
        frames.advance(48)
        assertTrue(change.isCompleted)
        assertEquals(0, pane.offsetPx(600))
        assertEquals(1f, pane.alpha, .001f)
    }

    @Test fun rapidRetargetDuringFadeAndSlideSettlesOnLastRequest() = withFrames { frames ->
        val pane = SettingsPaneMotion("外观", false)
        val skipped = launch { pane.show("关于", true) }
        frames.advance(6)
        skipped.cancelAndJoin()
        assertEquals("外观", pane.section)
        val interim = launch { pane.show("游戏补丁", true) }
        frames.advance(28)
        assertEquals("游戏补丁", pane.section)
        assertTrue(pane.offsetPx(600) in 1..599)
        interim.cancelAndJoin()
        val latest = launch { pane.show("触控与输入", true) }
        frames.advance(75)
        assertTrue(latest.isCompleted)
        assertEquals("触控与输入", pane.section)
        assertEquals(0, pane.offsetPx(600))
    }

    @Test fun reducedMotionAndSameSectionDoNotRequireAnAnimationFrame() = runBlocking {
        val pane = SettingsPaneMotion("外观", false)
        pane.show(null, false) // The search results have their own pane identity.
        assertNull(pane.section)
        pane.show("游戏补丁", false)
        pane.show("游戏补丁", true)
        assertEquals("游戏补丁", pane.section)
        assertEquals(1f, pane.alpha, .001f)
        assertEquals(0, pane.offsetPx(900))
    }
}
