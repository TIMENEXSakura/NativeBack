package dev.local.nativeback;

import org.junit.Test;
import static org.junit.Assert.*;

public final class ScreenshotFocusTest {
    @Test public void onlyThumbnailFocusGain() {
        assertTrue(ScreenshotFocus.target(true,2036,"ScreenshotAnimation"));
        assertFalse(ScreenshotFocus.target(false,2036,"ScreenshotAnimation"));
        assertFalse(ScreenshotFocus.target(true,2036,"GlobalScreenshotShow"));
        assertFalse(ScreenshotFocus.target(true,2036,null));
        assertFalse(ScreenshotFocus.target(true,1,"ScreenshotAnimation"));
    }
}
