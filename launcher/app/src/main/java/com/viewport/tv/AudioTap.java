package com.viewport.tv;

import android.media.audiofx.Visualizer;
import android.os.SystemClock;
import java.util.Arrays;

/**
 * Reads the output mix through a Visualizer and feeds its spectrum to a {@link Spectrum}, for Now playing's equalizer
 * and Drift's hull lights.
 *
 * <ul>
 *   <li>Polled, not called back: the callback mode stops at 20 captures a second, each the last 1024 samples (21 ms),
 *       so most of the music went unseen between captures and short kicks were missed. Asked every 6 ms, the
 *       Visualizer returns a new capture each time the mixer has run (every 864 samples, 18 ms, on this TV), so
 *       successive captures overlap and nothing is skipped.
 *   <li>Raw samples at the level played ({@code SCALING_MODE_AS_PLAYED}): the normalized mode scales every capture to
 *       fill the 8-bit range, which made a quiet build-up look as loud as the drop after it.
 *   <li>Its own Hann-windowed FFT in floating point, rather than the Visualizer's 8-bit fixed-point one.
 * </ul>
 *
 * <p>Privacy: a Visualizer on the output mix needs RECORD_AUDIO, but hears only what the TV plays. Nothing but band
 * peaks leaves the polling thread. Threads: {@link #start} and {@link #stop} on the main thread; the polling thread
 * owns the buffers.
 */
final class AudioTap {
    /** Faster than the mixer's period, so each new capture is picked up within a few milliseconds. */
    private static final long POLL_MS = 6;

    private final Spectrum spectrum;
    private Visualizer vis;
    private Thread poller;
    private volatile boolean polling;

    AudioTap(Spectrum spectrum) {
        this.spectrum = spectrum;
    }

    boolean running() {
        return vis != null;
    }

    /** Opens the Visualizer and starts polling; false when the audio session can't be opened. Main thread. */
    boolean start() {
        if (vis != null) return true;
        try {
            Visualizer v = new Visualizer(0);
            int size = Math.min(1024, Visualizer.getCaptureSizeRange()[1]);
            v.setCaptureSize(size);
            v.setScalingMode(Visualizer.SCALING_MODE_AS_PLAYED);
            v.setEnabled(true);
            vis = v;
            polling = true;
            poller = new Thread(() -> poll(v, size), "audio-tap");
            poller.start();
            return true;
        } catch (RuntimeException unavailable) {
            stop();
            return false;
        }
    }

    /** Stops polling and releases the Visualizer. Main thread. */
    void stop() {
        polling = false;
        if (poller != null) {
            try {
                poller.join(200);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            poller = null;
        }
        if (vis != null) {
            vis.release();
            vis = null;
        }
    }

    /** Polling thread: feeds each capture that differs from the last one. */
    private void poll(Visualizer v, int size) {
        byte[] buf = new byte[size], prev = new byte[size];
        float[] re = new float[size], im = new float[size], power = new float[size / 2], window = new float[size];
        for (int i = 0; i < size; i++) window[i] = (float) (.5 - .5 * Math.cos(2 * Math.PI * i / (size - 1)));
        while (polling) {
            int status;
            try {
                status = v.getWaveForm(buf);
            } catch (IllegalStateException released) {
                return;
            }
            if (status == Visualizer.SUCCESS && !Arrays.equals(buf, prev)) {
                for (int i = 0; i < size; i++) {
                    re[i] = ((buf[i] & 0xff) - 128) / 128f * window[i];
                    im[i] = 0;
                }
                fft(re, im);
                // A full-scale sine through the Hann window peaks at |X| = N/4; halving the power puts it at the
                // Visualizer FFT's full scale (about 32768), the scale Spectrum's shaping is tuned for.
                for (int k = 0; k < size / 2; k++) power[k] = (re[k] * re[k] + im[k] * im[k]) / 2;
                spectrum.power(power, size / 2);
                System.arraycopy(buf, 0, prev, 0, size);
            }
            SystemClock.sleep(POLL_MS);
        }
    }

    /** In-place radix-2 FFT; {@code re.length} must be a power of two. */
    static void fft(float[] re, float[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                float t = re[i];
                re[i] = re[j];
                re[j] = t;
                t = im[i];
                im[i] = im[j];
                im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double a = -2 * Math.PI / len;
            float wr = (float) Math.cos(a), wi = (float) Math.sin(a);
            for (int i = 0; i < n; i += len) {
                float cr = 1, ci = 0;
                for (int j = 0; j < len / 2; j++) {
                    int u = i + j, w = u + len / 2;
                    float tr = re[w] * cr - im[w] * ci, ti = re[w] * ci + im[w] * cr;
                    re[w] = re[u] - tr;
                    im[w] = im[u] - ti;
                    re[u] += tr;
                    im[u] += ti;
                    float nr = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = nr;
                }
            }
        }
    }
}
