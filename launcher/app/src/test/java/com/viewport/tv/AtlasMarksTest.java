package com.viewport.tv;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AtlasMarksTest {
    private static int at(int[] map, int w, float lat, float lon) {
        int x = Math.floorMod((int) ((lon + 180) * w / 360), w), y = (int) ((90 - lat) * (w / 2) / 180);
        return map[y * w + x];
    }

    @Test
    public void placeHasFullGlowAndPin() {
        int[] map = AtlasMarks.draw(new float[] {51.48f}, new float[] {0f}, 512);
        int c = at(map, 512, 51.48f, 0f);
        assertEquals(true, (c >> 16 & 0xff) > 240); // the glow is near full across the pixel
        assertEquals(true, (c >> 8 & 0xff) > 128); // the pin is a few pixels wide, so its centre pixel is bright
        assertEquals(0xff000000, at(map, 512, -40f, 120f));
    }

    @Test
    public void marksWrapAcrossTheAntimeridian() {
        int[] map = AtlasMarks.draw(new float[] {0f}, new float[] {179.9f}, 512);
        assertEquals(true, (at(map, 512, 0f, -179.5f) >> 16 & 0xff) > 0);
    }
}
