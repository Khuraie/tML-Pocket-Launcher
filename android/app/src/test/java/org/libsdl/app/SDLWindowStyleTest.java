package org.libsdl.app;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SDLWindowStyleTest {
    @Test
    public void mainThreadNeverQueriesTheSurfaceOrWaitsForIt() {
        for (int style : new int[] {0, 1}) {
            assertFalse(SDLActivity.shouldWaitForResize(true, style, () -> {
                throw new AssertionError("The surface may not be laid out yet");
            }));
        }
    }

    @Test
    public void workerWaitsOnlyForAnExpectedSizeChange() {
        assertTrue(SDLActivity.shouldWaitForResize(false, 1, () -> false));
        assertFalse(SDLActivity.shouldWaitForResize(false, 1, () -> true));
        assertTrue(SDLActivity.shouldWaitForResize(false, 0, () -> true));
        assertFalse(SDLActivity.shouldWaitForResize(false, 0, () -> false));
    }

    @Test
    public void orientationSkipBypassesFoldablesMultiWindowAndAndroid16LargeScreens() {
        // Galaxy Z Fold inner screen (2176x1812 => 1.201 ratio) must not stall as portrait skip.
        assertTrue(SDLSurface.shouldBypassOrientationSkip(35, false, 680, 1812, 2176));
        // Multi-window bypasses orientation skip on Android 7+.
        assertTrue(SDLSurface.shouldBypassOrientationSkip(34, true, 400, 1080, 2400));
        // Android 16+ (API 36) ignores landscape lock on large screens (sw >= 600dp).
        assertTrue(SDLSurface.shouldBypassOrientationSkip(36, false, 600, 1600, 2560));
        // Normal phone transient portrait bounce on API 35/36 (sw < 600dp) still skips cleanly.
        assertFalse(SDLSurface.shouldBypassOrientationSkip(35, false, 411, 1080, 2400));
        assertFalse(SDLSurface.shouldBypassOrientationSkip(36, false, 411, 1080, 2400));
        // Tablets on API 35 in fullscreen still skip transient portrait bounce before rotation finishes.
        assertFalse(SDLSurface.shouldBypassOrientationSkip(35, false, 720, 1600, 2560));
    }
}
