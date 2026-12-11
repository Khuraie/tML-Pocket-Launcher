package app.com.tmlpocket.feature.launcher.ui

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RailItemMotionTest {
    @Test fun allFiveSlotsArriveIn1500ms() {
        assertEquals(1500, RailEntranceMillis)
        for (index in 0 until 5) {
            val start = 150 * index
            fun progress(ms: Int) = railItemFraction(ms.toFloat() / RailEntranceMillis, index)
            assertEquals(0f, progress(start), .0001f)
            assertEquals(.5f, progress(start + 450), .0001f)
            assertEquals(1f, progress(start + 900), .0001f)
            assertTrue(progress(start + 899) < 1f)
        }
    }

    @Test fun firstThreeTravelFromTopAndLastTwoFromBottomOnDifferentScreens() {
        for (height in listOf(300, 580, 900)) {
            for (index in 0 until 5) {
                val top = (height - 54) * index / 4f
                val slot = Rect(0f, top, 64f, top + 54f)
                val offset = railOffsetY(0f, index, slot, height)
                if (index < 3) assertEquals(0f, slot.bottom + offset, .001f)
                else assertEquals(height.toFloat(), slot.top + offset, .001f)
                assertTrue(abs(railOffsetY(.5f, index, slot, height)) < abs(offset))
                assertEquals(0f, railOffsetY(1f, index, slot, height), .001f)
            }
        }
    }
}
