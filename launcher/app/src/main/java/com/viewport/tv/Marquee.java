package com.viewport.tv;

/**
 * The timing of a line too long for its box, shared by Home's music pill and the Now playing scene: the line rests,
 * scrolls at a steady reading pace with a brief speed ramp at each end, holds at its end, then cross-fades back to
 * its start. Pure arithmetic, safe on any thread.
 */
final class Marquee {
    /** Rest before a scroll, the speed ramp at each end, the hold at the end, and the cross-fade back. */
    static final long REST_MS = 3000, EASE_MS = 180, HOLD_MS = 2000, RETURN_MS = 450;

    private Marquee() {
    }

    /** How long one line's scroll, hold and return take at {@code pxPerS}; zero for a line that fits. */
    static long span(float over, float pxPerS) {
        if (over <= 0) return 0;
        return Math.round(over / pxPerS * 1000) + EASE_MS + HOLD_MS + RETURN_MS;
    }

    /**
     * Where the line is {@code t} ms into its own scroll (negative or past its span: resting at its start), as
     * {@code out = {offsetA, alphaA, offsetB, alphaB}}: during the cross-fade back two copies show, otherwise B is
     * unused with alpha 0.
     */
    static void at(long t, float over, float pxPerS, float[] out) {
        long span = span(over, pxPerS);
        long scroll = span - HOLD_MS - RETURN_MS;
        out[2] = 0;
        out[3] = 0;
        out[1] = 1;
        if (over <= 0 || t < 0 || t >= span) {
            out[0] = 0;
        } else if (t < scroll) {
            out[0] = glide(t, scroll, over);
        } else if (t < scroll + HOLD_MS) {
            out[0] = over;
        } else {
            float k = (t - scroll - HOLD_MS) / (float) RETURN_MS;
            k = k * k * (3 - 2 * k);
            out[0] = over;
            out[1] = 1 - k;
            out[3] = k;
        }
    }

    /**
     * Distance travelled {@code t} ms into a scroll of {@code over} px lasting {@code span} ms: constant speed with
     * a linear speed ramp of {@link #EASE_MS} at each end, so the line moves from its first frame. An ease over the
     * whole run would crawl for seconds at the start of a long line.
     */
    static float glide(long t, long span, float over) {
        float ramp = Math.min(EASE_MS, span / 2f);
        float v = over / (span - ramp);   // px per ms at full speed: the two ramps together cost one ramp's time
        if (t < ramp) return v * t * t / (2 * ramp);
        if (t > span - ramp) {
            float left = span - t;
            return over - v * left * left / (2 * ramp);
        }
        return v * (t - ramp / 2);
    }
}
