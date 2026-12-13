package com.viewport.tv;

import android.content.Context;
import android.graphics.*;
import android.media.audiofx.Visualizer;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;

/** Local media HUD. Only the three output-band envelopes cross into the GL thread. */
final class DriftRadio extends View implements Visualizer.OnDataCaptureListener {
    final NowPlaying music;
    final TextPaint pen = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    final Path clip = new Path();
    final float[] baseline = {4, 3, 2}, levels = new float[3];
    volatile float bass, mid, high, hue;
    static final int[] DEFAULT = {0xff4cdcff, 0xff9d99ff, 0xffdefbff};
    volatile int[] palette = DEFAULT;
    /** The cover the palette was taken from; Material's quantizer is too slow for the main thread. */
    Bitmap paletteOf;

    final java.util.concurrent.ExecutorService colours = java.util.concurrent.Executors.newSingleThreadExecutor();
    long started;
    NowPlaying.Track current;
    volatile long sample;
    Visualizer vis;
    boolean active;
    final Runnable tick = new Runnable() {
        public void run() {
            if (!active) return;
            invalidate();
            postDelayed(this, 500);
        }
    };

    DriftRadio(Context c) {
        super(c);

        pen.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        music = new NowPlaying(c, 30000);
        music.addListener(this::refresh);
    }

    void start() {
        active = true;
        music.start();
        refresh();
        tick.run();
    }

    void stop() {
        active = false;
        removeCallbacks(tick);
        music.stop();
        release();
    }

    void release() {
        if (vis != null) {
            vis.release();
            vis = null;
        }
        bass = mid = high = 0;
        sample = 0;
    }
    /** Close the output tap when playback pauses or Drift loses the foreground. */
    void refresh() {
        NowPlaying.Track next = music.track();
        if (current != next) {
            current = next;
            started = SystemClock.uptimeMillis();
        }
        if (next == null || next.art == null) palette = DEFAULT;
        else if (paletteOf != next.art) {
            Bitmap art = next.art;
            paletteOf = art;
            colours.execute(() -> {
                int[] p = NowPlayingTrack.palette(art);
                post(() -> {
                    if (paletteOf == art) {
                        palette = p;
                        invalidate();
                    }
                });
            });
        }
        invalidate();
        if (!active || !music.playing()) {
            release();
            return;
        }
        if (vis != null
                || getContext().checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        try {
            vis = new Visualizer(0);
            vis.setCaptureSize(Math.min(1024, Visualizer.getCaptureSizeRange()[1]));
            vis.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
            vis.setDataCaptureListener(this, Visualizer.getMaxCaptureRate(), false, true);
            vis.setEnabled(true);
        } catch (RuntimeException unavailable) {
            release();
        }
    }

    public void onWaveFormDataCapture(Visualizer v, byte[] w, int rate) {}
    /** Emphasize transients over sustained volume, with a fast attack and softer decay. */
    public void onFftDataCapture(Visualizer v, byte[] fft, int rate) {
        if (v != vis) return;
        for (int i = 0; i < 3; i++) {
            int lo = i == 0 ? 1 : i == 1 ? 5 : 34, hi = Math.min(fft.length / 2, i == 0 ? 5 : i == 1 ? 34 : 160);
            float sum = 0;
            for (int j = lo; j < hi; j++) sum += fft[j * 2] * fft[j * 2] + fft[2 * j + 1] * fft[2 * j + 1];
            float energy = (float) Math.sqrt(sum / Math.max(1, hi - lo));
            baseline[i] += .038f * (energy - baseline[i]);
            float pulse = Math.max(0, Math.min(1, (energy / (baseline[i] + .65f) - .57f) * 1.1f));
            levels[i] = Math.max(pulse, levels[i] * .76f);
        }
        if (levels[0] > .78f && bass < .65f) hue = (hue + .147f) % 1;
        bass = levels[0];
        mid = levels[1];
        high = levels[2];
        sample = SystemClock.elapsedRealtime();
    }

    boolean key(KeyEvent e) {
        int k = e.getKeyCode();
        if (!music.hasSession()) return false;
        boolean next = k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_MEDIA_NEXT;
        boolean prev = k == KeyEvent.KEYCODE_CHANNEL_DOWN || k == KeyEvent.KEYCODE_MEDIA_PREVIOUS;
        if (!next && !prev && k != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            if (next) music.next();
            else if (prev) music.previous();
            else music.playPause();
        }
        return true;
    }
    /** Keep credits readable as bright objects pass behind the instruments. */
    void text(Canvas c, String s, float x, float y, float size, int color, float width) {
        pen.setTextSize(size);
        pen.setColor(color);
        pen.setShadowLayer(5, 0, 1, 0xff000512);
        c.drawText(TextUtils.ellipsize(s, pen, width, TextUtils.TruncateAt.END).toString(), x, y, pen);
        pen.clearShadowLayer();
    }

    void art(Canvas c, float x, float y, float w, float radius) {
        RectF box = new RectF(x, y, x + w, y + w);
        clip.reset();
        clip.addRoundRect(box, radius, radius, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        pen.setColor(Color.WHITE);
        if (current.art != null) c.drawBitmap(current.art, null, box, pen);
        else c.drawColor(palette[1]);
        c.restore();
    }
    /** Fade the sky locally behind the credits without a visible panel edge. */
    final Shader shadow = new RadialGradient(
            0, 0, 1, new int[] {0xdc020815, 0xa8071020, 0x00071726}, new float[] {0, .55f, 1}, Shader.TileMode.CLAMP);

    protected void onDraw(Canvas c) {
        c.scale(getWidth() / 624f, getHeight() / 192f);
        c.translate(42, 32);
        int tint = palette[0];
        if (current == null || (!music.playing() && SystemClock.elapsedRealtime() - music.pausedAt() > 30000)) return;
        float progress = Math.max(0, Math.min(1, music.progress()));
        c.save();
        c.translate(260, 60);
        c.scale(301, 87);
        pen.setColor(Color.WHITE);
        pen.setShader(shadow);
        c.drawCircle(0, 0, 1, pen);
        pen.setShader(null);
        c.restore();
        // Echo the illuminated limb of a planet with a circular album crop.
        art(c, 17, 14, 92, 46);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(3);
        pen.setColor(0x5677b4ce);
        c.drawCircle(63, 60, 51, pen);
        pen.setColor(tint);
        c.drawArc(12, 9, 114, 111, -90, 360 * progress, false, pen);
        pen.setStyle(Paint.Style.FILL);
        pen.setTypeface(Typeface.MONOSPACE);
        text(c, current.artist.toUpperCase(java.util.Locale.ROOT), 139, 43, 19, palette[2], 389);
        pen.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        text(c, current.title, 137, 85, 34, Color.WHITE, 389);
        if (!music.playing()) text(c, "PAUSED", 16, 147, 17, 0xffd9e6ee, 300);
    }
}
