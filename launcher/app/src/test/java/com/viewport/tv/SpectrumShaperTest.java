package com.viewport.tv;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SpectrumShaperTest {
    private static final int N = Spectrum.BANDS;

    /** Feeds {@code rows} captures of a flat spectrum at {@code level}, with {@code bass} added below a third. */
    private static float[] play(Spectrum.Shaper s, int rows, float level, float bass) {
        float[] row = new float[N], out = new float[N];
        for (int i = 0; i < N; i++) row[i] = level + (i < N / 3 ? bass : 0);
        for (int r = 0; r < rows; r++) {
            s.row(row);
            s.step(.05f, true, out);
        }
        return out;
    }

    @Test
    public void dropOvertakesTheBuildUpsHum() {
        Spectrum.Shaper s = new Spectrum.Shaper(N);
        play(s, 40, 8, 1.5f); // a loud chorus sets the scale
        float[] hum = play(s, 40, 5, 0); // a quiet build-up two seconds later
        float[] drop = play(s, 1, 8, 2); // the drop's first kick
        assertTrue("hum stays low: " + hum[5], hum[5] < .15f);
        assertTrue("the kick towers: " + drop[5], drop[5] > 3 * hum[5] && drop[5] > .5f);
        assertTrue("bass leads the highs: " + drop[5] + " " + drop[N - 5], drop[5] > drop[N - 5]);
    }

    @Test
    public void barsSettleWhenTheMusicStops() {
        Spectrum.Shaper s = new Spectrum.Shaper(N);
        play(s, 20, 8, 1);
        float[] out = new float[N];
        for (int f = 0; f < 60; f++) s.step(1 / 60f, false, out);
        assertTrue(out[5] < .01f);
    }
}
