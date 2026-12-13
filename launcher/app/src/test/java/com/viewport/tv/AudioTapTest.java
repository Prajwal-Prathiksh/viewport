package com.viewport.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AudioTapTest {
    @Test
    public void sineLandsInItsBinAtFullScale() {
        int n = 1024, bin = 40;
        float[] re = new float[n], im = new float[n];
        for (int i = 0; i < n; i++) {
            double hann = .5 - .5 * Math.cos(2 * Math.PI * i / (n - 1));
            re[i] = (float) (Math.sin(2 * Math.PI * bin * i / n) * hann);
        }
        AudioTap.fft(re, im);
        int top = 0;
        for (int k = 1; k < n / 2; k++)
            if (re[k] * re[k] + im[k] * im[k] > re[top] * re[top] + im[top] * im[top]) top = k;
        assertEquals(bin, top);
        float power = (re[bin] * re[bin] + im[bin] * im[bin]) / 2;
        assertTrue("full-scale power " + power, power > 28000 && power < 36000);
    }
}
