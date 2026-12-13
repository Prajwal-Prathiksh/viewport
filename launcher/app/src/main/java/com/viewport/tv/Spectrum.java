package com.viewport.tv;

import android.os.SystemClock;

/**
 * The music's spectrum as bar heights, shared by Now playing's three designs and Drift's hull lights.
 *
 * <p>{@link AudioTap} hands over a spectrum of the output mix about every 18 ms (each capture 21 ms long). Each capture
 * becomes one row of 64 logarithmic bands, kept stamped in a short ring so the bars can be held back to meet the sound
 * (a soundbar plays the mix later than Android hands it over). Rows go through {@link Shaper} once each.
 *
 * <p>Threads: {@link #power} runs on the capture thread and {@link #step} on a render thread; both lock this.
 * No waveform or capture buffer is kept beyond the band peaks.
 */
final class Spectrum {
    static final int BANDS = 64;
    private static final int ROWS = 48;
    /** No capture for this long means the music stopped or the Visualizer went away: the bars settle. */
    private static final long SILENT_MS = 350;

    private final float[][] rows = new float[ROWS][BANDS];
    private final long[] rowAt = new long[ROWS];
    private final Shaper shaper = new Shaper(BANDS);
    private int head;
    private long shapedAt, audioAt;

    /**
     * Capture thread: one capture as power per FFT bin (bin 0 is DC, full scale about 32768), kept as one row of band
     * peaks: log1p of each band's loudest bin (0 to about 10.4).
     */
    synchronized void power(float[] p, int bins) {
        int end = Math.min(380, bins);
        float[] row = rows[head];
        for (int i = 0; i < BANDS; i++) {
            int lo = (int) Math.pow(end, i / (double) BANDS);
            int hi = Math.min(end, Math.max(lo + 1, (int) Math.pow(end, (i + 1) / (double) BANDS)));
            float power = 0;
            for (int k = lo; k < hi; k++) power = Math.max(power, p[k]);
            row[i] = (float) Math.log1p(power);
        }
        rowAt[head] = SystemClock.elapsedRealtime();
        head = (head + 1) % ROWS;
    }

    /**
     * Render thread: feeds the newest row at least {@code delayMs} old to the shaper (once per capture), advances the
     * bars by {@code dt} seconds and writes heights (0 to about 1.2) into {@code out}. True while music is arriving.
     */
    synchronized boolean step(long now, int delayMs, float dt, boolean live, float[] out) {
        long due = now - delayMs;
        for (int n = 1; n <= ROWS; n++) {
            int i = Math.floorMod(head - n, ROWS);
            if (rowAt[i] != 0 && rowAt[i] <= due) {
                if (rowAt[i] != shapedAt) {
                    shapedAt = rowAt[i];
                    shaper.row(rows[i]);
                }
                audioAt = rowAt[i] + delayMs;
                break;
            }
        }
        boolean sounding = live && now - audioAt < SILENT_MS;
        shaper.step(dt, sounding, out);
        return sounding;
    }

    /**
     * Turns rows into bars that make a drop land: quiet parts stay low and loud parts, above all the bass, overtake.
     *
     * <ul>
     *   <li>All bands share one loudness scale: the loudest band seen, falling slowly (about half a dB a second), so
     *       it remembers a song's loudest part for some twenty seconds and a build-up's hum stays low under it.
     *       Scaling each band to its own recent peak made every bar look equally busy.
     *   <li>Heights are cubed for contrast: a band 20% below the top shows at half height.
     *   <li>A bass band jumping above its recent average between two captures is a hit (a kick), which lifts it
     *       above its steady height and fades within a beat.
     *   <li>Bars rise almost at once, fall fast and blur only with their neighbours.
     * </ul>
     *
     * <p>Pure Java so it can be unit tested; not thread-safe (Spectrum locks around it).
     */
    static final class Shaper {
        /** Log-power (natural log) span shown from silent to full: about 22 dB. */
        private static final float RANGE = 5f;
        /** Music falls off with frequency; this lifts the top band by about 9 dB against the bottom one. */
        private static final float TILT = 2f;
        /** A rise of this much log power over a band's recent average is a full hit (about 3.5 dB). */
        private static final float HIT_RISE = .8f;
        /** Per capture, how far a band's average moves to the new value: about a third of a second at 20 a second. */
        private static final float MEAN_RATE = .15f;
        /** The shared peak's fall in log power per second. */
        private static final float PEAK_FALL = .12f;
        /**
         * Lowest the shared peak goes, so near-silence doesn't blow up to full height. Low, as captures come at the
         * level played, and a quiet TV volume leaves the 8-bit samples small.
         */
        private static final float PEAK_FLOOR = 2f;
        /** How much a full hit adds to a bass bar's steady height, which counts .55. */
        private static final float HIT_GAIN = 1.15f;
        /** How fast a hit fades, per second: gone within about a fifth of a second, so kicks stay distinct. */
        private static final float HIT_FADE = 11f;

        private final int n;
        private final float[] mean, hit, level, bands;
        private float peak = PEAK_FLOOR;

        Shaper(int bands) {
            n = bands;
            mean = new float[n];
            hit = new float[n];
            level = new float[n];
            this.bands = new float[n];
        }

        /** One capture: {@code row[i]} is band i's log1p power. */
        void row(float[] row) {
            float top = 0;
            for (int i = 0; i < n; i++) {
                float b = row[i] + TILT * i / (n - 1);
                top = Math.max(top, b);
                hit[i] = Math.max(hit[i], clamp((b - mean[i]) / HIT_RISE));
                mean[i] += (b - mean[i]) * MEAN_RATE;
                level[i] = b;
            }
            peak = Math.max(peak, top);
        }

        /** Advances {@code dt} seconds and writes heights into {@code out}; with {@code live} false they settle. */
        void step(float dt, boolean live, float[] out) {
            peak = Math.max(PEAK_FLOOR, peak - PEAK_FALL * dt);
            float fade = (float) Math.exp(-dt * HIT_FADE), rise = 1 - (float) Math.exp(-dt * 45);
            float fall = 1 - (float) Math.exp(-dt * 7);
            for (int i = 0; i < n; i++) {
                hit[i] *= fade;
                float s = clamp((level[i] - (peak - RANGE)) / RANGE);
                float boost = i < n / 3 ? HIT_GAIN * hit[i] : 0;
                float goal = live ? Math.min(1.2f, s * s * s * (.55f + boost)) : 0;
                bands[i] += (goal - bands[i]) * (goal > bands[i] ? rise : fall);
            }
            for (int i = 0; i < n; i++) {
                out[i] = (bands[Math.max(0, i - 1)] + 2 * bands[i] + bands[Math.min(n - 1, i + 1)]) / 4;
            }
        }

        private static float clamp(float x) {
            return Math.max(0, Math.min(1, x));
        }
    }
}
