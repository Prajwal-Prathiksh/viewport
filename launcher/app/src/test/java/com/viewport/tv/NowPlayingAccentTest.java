package com.viewport.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.viewport.tv.materialcolor.hct.Hct;

import org.junit.Test;

/** The scene's accent picker: area beats a small vivid detail, and every accent glows on black. */
public class NowPlayingAccentTest {

    private static int[] cover(int background, int detail, int detailSide) {
        int[] px = new int[128 * 128];
        for (int y = 0; y < 128; y++)
            for (int x = 0; x < 128; x++) px[y * 128 + x] = x < detailSide && y < detailSide ? detail : background;
        return px;
    }

    private static double hueDistance(int a, int b) {
        double d = Math.abs(Hct.fromInt(a).getHue() - Hct.fromInt(b).getHue());
        return Math.min(d, 360 - d);
    }

    @Test
    public void aSmallYellowLogoDoesNotBeatASlateBlueSky() {
        int sky = 0xFF708090, logo = 0xFFFFE000;
        int accent = NowPlayingTrack.accents(cover(sky, logo, 10))[0];   // the logo is 0.6 % of the cover
        assertTrue(hueDistance(accent, sky) < 15);
    }

    @Test
    public void aBlackAndWhiteCoverGetsSoftWhite() {
        assertEquals(0xFFECECF0, NowPlayingTrack.accents(cover(0xFF101010, 0xFFF0F0F0, 60))[0]);
    }

    @Test
    public void aDeepRedStaysRedAndBrightEnoughToGlow() {
        int red = 0xFF8A0F12;
        Hct glow = Hct.fromInt(NowPlayingTrack.glow(red, false));
        assertTrue(hueDistance(glow.toInt(), red) < 10);
        assertTrue(glow.getTone() >= 67);
        assertTrue(glow.getChroma() >= 34);
    }

    @Test
    public void aCreamPickStaysNearWhiteRatherThanOlive() {
        Hct glow = Hct.fromInt(NowPlayingTrack.glow(0xFFF7FAE2, false));
        assertTrue(glow.getChroma() < 10);
        assertTrue(glow.getTone() > 85);
    }

    @Test
    public void yellowsSitBrighterThanOtherHues() {
        Hct yellow = Hct.fromInt(NowPlayingTrack.glow(0xFF6B6000, false));
        Hct blue = Hct.fromInt(NowPlayingTrack.glow(0xFF1A2A6B, false));
        assertTrue(yellow.getTone() >= 77);
        assertTrue(blue.getTone() >= 67 && blue.getTone() < yellow.getTone());
    }
}
