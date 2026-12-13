package com.viewport.tv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WallpaperSizeTest {
    @Test
    public void veryWidePictureIsRefused() {
        assertFalse(WallpaperSize.accepted(65535, 2159));
    }

    @Test
    public void fourKPictureIsAccepted() {
        assertTrue(WallpaperSize.accepted(3840, 2160));
        assertTrue(WallpaperSize.accepted(1920, 1080));
    }

    @Test
    public void unreadablePictureIsRefused() {
        assertFalse(WallpaperSize.accepted(-1, -1));
        assertFalse(WallpaperSize.accepted(0, 1080));
    }

    @Test
    public void aPhoneSizedPhotoIsAcceptedOnceSampledDown() {
        int s = WallpaperSize.sampleSize(4032, 3024, 1920, 1080);
        org.junit.Assert.assertTrue(WallpaperSize.accepted(4032 / s, 3024 / s));
        int t = WallpaperSize.sampleSize(65535, 2159, 1920, 1080);
        org.junit.Assert.assertFalse(WallpaperSize.accepted(65535 / t, 2159 / t));
    }
}
