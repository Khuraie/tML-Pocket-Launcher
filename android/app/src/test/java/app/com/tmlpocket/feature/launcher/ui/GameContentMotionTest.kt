package app.com.tmlpocket.feature.launcher.ui

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.unit.IntOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GameContentMotionTest {
    private fun progressAt(ms: Int): Float =
        TargetBasedAnimation(gameContentTravel, Float.VectorConverter, 0f, 1f)
            .getValueFromNanos(ms * 1_000_000L)

    @Test fun editionsEnterFromAboveEvenWhenDownloadsWereLeftExpanded() {
        for (downloadsOpen in listOf(false, true)) {
            val pane = GameLibraryPane.forSelection("terraria", downloadsOpen)
            assertEquals(GameLibraryPane.Editions, pane)
            assertEquals(GameEntryEdge.Top, pane.entry)
        }
    }

    @Test fun expandAndCollapseDownloadsHaveDistinctRightHandEntrances() {
        val overview = GameLibraryPane.forSelection("tml", false)
        val catalog = GameLibraryPane.forSelection("tml", true)
        assertEquals(GameLibraryPane.Versions, overview)
        assertEquals(GameLibraryPane.Downloads, catalog)
        assertEquals(GameEntryEdge.Right, overview.entry)
        assertEquals(GameEntryEdge.Right, catalog.entry)
    }

    @Test fun everyChildGetsTheSameTranslationUntilThePaneReachesItsRestingPosition() {
        for ((width, height) in listOf(890 to 340, 340 to 760, 144 to 102)) {
            assertEquals(IntOffset(0, -height), GameEntryEdge.Top.offset(width, height, progressAt(0)))
            assertEquals(IntOffset(width, 0), GameEntryEdge.Right.offset(width, height, progressAt(0)))
            val half = progressAt(260)
            val down = GameEntryEdge.Top.offset(width, height, half)
            val left = GameEntryEdge.Right.offset(width, height, half)
            assertEquals(0, down.x)
            assertTrue(down.y in (-height + 1)..-1)
            assertEquals(0, left.y)
            assertTrue(left.x in 1 until width)
            for (edge in GameEntryEdge.entries) {
                assertEquals(IntOffset.Zero, edge.offset(width, height, progressAt(520)))
                assertEquals(IntOffset.Zero, edge.offset(width, height, progressAt(750)))
            }
        }
    }

    @Test fun rapidTabChangesAlwaysUseTheIncomingPanesEdge() {
        val results = listOf("terraria" to false, "tml" to false, "tml" to true, "terraria" to true, "tml" to true)
            .map { (tab, open) -> GameLibraryPane.forSelection(tab, open).entry.offset(600, 240, 0f) }
        assertEquals(listOf(IntOffset(0, -240), IntOffset(600, 0), IntOffset(600, 0),
            IntOffset(0, -240), IntOffset(600, 0)), results)
    }
}
