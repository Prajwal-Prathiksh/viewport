package com.viewport.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.os.SystemClock;
import android.graphics.Typeface;
import android.view.View;

/**
 * The scene's text over the GL surface. It is redrawn only when the track changes, once a second for the times, and
 * during a glide, so between those the window above the surface stays idle and costs the compositor nothing.
 *
 * A title, artist or album too long for its line "holds, then glides", as the launcher's Now playing card does
 * (GlideText): at rest it is ellipsized; now and then it crossfades to the full text, scrolls left at a slow constant
 * speed with soft fade edges, holds the end, and fades back. One line at a time, title first. A line that overshoots
 * its room by no more than NEAR_FIT_PX is drawn whole instead: losing its last letters to an ellipsis and then
 * gliding a few pixels would look broken.
 */
final class NowPlayingText extends View {
    private final Typeface thin, light, regular;
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String title = "", artist = "", album = "", elapsed = "0:00", left = "";

    NowPlayingText(Context ctx) {
        super(ctx);
        thin = ctx.getResources().getFont(R.font.outfit_extralight);
        light = ctx.getResources().getFont(R.font.outfit_light);
        regular = ctx.getResources().getFont(R.font.outfit_regular);
        dot.setColor(0xFF8C7CFF);
    }

    private final Paint layer = new Paint();
    private final android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();

    /** 0 playing .. 1 paused: the text drains to grey and fades back, through the view's own layer. */
    void setPause(float e) {
        // The layer only while it changes anything: a full-screen layer would be redrawn on every glide frame.
        if (e <= 0.001f) {
            if (getLayerType() != LAYER_TYPE_NONE) setLayerType(LAYER_TYPE_NONE, null);
            return;
        }
        cm.setSaturation(1 - e);
        layer.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
        layer.setAlpha((int) (255 * (1 - 0.45f * e)));
        if (getLayerType() != LAYER_TYPE_HARDWARE) setLayerType(LAYER_TYPE_HARDWARE, layer);
        else setLayerPaint(layer);
    }

    // ---- hold, then glide ----

    static final float NEAR_FIT_PX = 14, SPEED_PX_S = 60, MASK_PX = 28;
    static final long CROSSFADE_MS = 400, EASE_MS = 600, END_HOLD_MS = 2800, FADE_OUT_MS = 260, FADE_IN_MS = 380;
    static final long GLIDE_REST_MS = 8000, CYCLE_REST_MS = 20_000;

    /**
     * One of the three track lines, measured whenever its text changes. Each line that overflows runs its own
     * glide cycle (staggered, see setTrack), so a long title never keeps the album waiting for its turn.
     */
    private final class Line {
        final int i;
        String full = "", rest = "";
        float width;
        boolean overflows, gliding;
        long at, due, waitLeft = -1;
        android.graphics.Bitmap strip;
        float ascent;
        LinearGradient maskL, maskR;
        final Runnable start = this::start;

        Line(int i) { this.i = i; }

        void schedule(long ms) {
            removeCallbacks(start);
            due = SystemClock.uptimeMillis() + ms;
            if (frozenAt >= 0) { waitLeft = ms; return; }
            waitLeft = -1;
            postDelayed(start, ms);
        }

        void cancel() {
            removeCallbacks(start);
            gliding = false;
            waitLeft = -1;
        }

        void start() {
            if (!overflows) return;
            makeStrip();
            gliding = true;
            at = clock();
            invalidate();
        }

        /**
         * The full line rendered once into a bitmap that then slides with bilinear filtering: drawText snaps glyphs
         * to whole pixels, so text moved by drawText steps a pixel every other frame and stutters.
         */
        void makeStrip() {
            style(i);
            Paint.FontMetrics fm = text.getFontMetrics();
            int w = (int) Math.ceil(width) + 8, h = (int) Math.ceil(fm.descent - fm.ascent) + 4;
            if (strip != null) strip.recycle();
            strip = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            ascent = -fm.ascent + 2;
            int color = text.getColor();
            text.setColor(0xFF000000 | color);   // drawn opaque; the line's own alpha is applied when it is drawn
            new Canvas(strip).drawText(full, 0, ascent, text);
            text.setColor(color);
            float x = lineX(i);
            maskL = new LinearGradient(x, 0, x + MASK_PX, 0, 0xFF000000, 0, Shader.TileMode.CLAMP);
            maskR = new LinearGradient(NowPlayingRenderer.RIGHT - MASK_PX, 0, NowPlayingRenderer.RIGHT, 0, 0, 0xFF000000, Shader.TileMode.CLAMP);
        }
    }

    private final Line[] lines = {new Line(0), new Line(1), new Line(2)};
    private final Paint mask = new Paint();
    private final Paint stripPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** While paused, every glide clock stands still at this uptime, and waiting glides keep their remaining wait. */
    private long frozenAt = -1;

    /** Typeface, size, spacing and colour of track line {@code i}: 0 title, 1 artist, 2 album. */
    private void style(int i) {
        if (i == 0) set(thin, 88, 0, 0xFFF6F4FF);
        else if (i == 1) set(light, 40, 0, 0xD0FFFFFF);
        else set(regular, 22, 0.2f, 0x73FFFFFF);
    }

    private static float lineX(int i) { return i == 0 ? NowPlayingRenderer.TEXT_X - 4 : NowPlayingRenderer.TEXT_X; }

    private static float lineY(int i) { return i == 0 ? 300 : i == 1 ? 362 : 410; }

    /** Measures the new text; each overflowing line's first glide comes 8 s in, 3 s after the line above's. */
    private void measureLines() {
        String[] t = {title, artist, album};
        for (int i = 0; i < 3; i++) {
            style(i);
            Line l = lines[i];
            l.cancel();
            l.full = t[i];
            l.width = text.measureText(l.full);
            float room = NowPlayingRenderer.RIGHT - lineX(i);
            l.overflows = l.width > room + NEAR_FIT_PX;
            l.rest = l.overflows ? fit(l.full, room) : l.full;
            if (l.overflows) l.schedule(GLIDE_REST_MS + 3000L * i);
        }
    }

    private long clock() { return frozenAt >= 0 ? frozenAt : SystemClock.uptimeMillis(); }

    /**
     * Paused, glides stop where they are and waiting ones stop counting; playing again, both carry on from there,
     * so each scroll reads as one motion that the pause held.
     */
    void setFrozen(boolean frozen) {
        long now = SystemClock.uptimeMillis();
        if (frozen && frozenAt < 0) {
            frozenAt = now;
            for (Line l : lines) {
                if (!l.gliding && l.overflows) { l.waitLeft = Math.max(0, l.due - now); removeCallbacks(l.start); }
            }
        } else if (!frozen && frozenAt >= 0) {
            long held = now - frozenAt;
            frozenAt = -1;
            for (Line l : lines) {
                if (l.gliding) l.at += held;
                else if (l.waitLeft >= 0) l.schedule(l.waitLeft);
            }
            invalidate();
        }
    }

    /**
     * Draws line {@code i}; while it glides, works out where the glide is from the clock and asks for the next
     * frame. The scrolling text goes into its own small layer, so the fade edges (DST_OUT) cut only it.
     */
    private void drawLine(Canvas c, int i) {
        Line l = lines[i];
        style(i);
        float x = lineX(i), y = lineY(i);
        if (!l.gliding) {
            c.drawText(l.rest, x, y, text);
            return;
        }
        int base = text.getAlpha();
        float room = NowPlayingRenderer.RIGHT - x, dist = l.width - room;
        long slide = Math.round(dist / SPEED_PX_S * 1000) + EASE_MS;
        long t = clock() - l.at;
        float restA, fullA, off, mL, mR;
        if (t < CROSSFADE_MS) {
            float e = smooth(t / (float) CROSSFADE_MS);
            restA = 1 - e; fullA = e; off = 0; mL = 0; mR = e;
        } else if (t < CROSSFADE_MS + slide + END_HOLD_MS) {
            float u = Math.min(1, (t - CROSSFADE_MS) / (float) slide);
            off = -dist * easedLinear(u, EASE_MS / (float) slide);
            restA = 0; fullA = 1;
            mL = Math.min(1, -off / MASK_PX);
            mR = Math.min(1, (dist + off) / MASK_PX);   // gone at the end: the last letter is fully readable
        } else if (t < CROSSFADE_MS + slide + END_HOLD_MS + FADE_OUT_MS) {
            float e = (t - CROSSFADE_MS - slide - END_HOLD_MS) / (float) FADE_OUT_MS;
            restA = 0; fullA = 1 - e * e; off = -dist; mL = 1; mR = 0;
        } else {
            float e = Math.min(1, (t - CROSSFADE_MS - slide - END_HOLD_MS - FADE_OUT_MS) / (float) FADE_IN_MS);
            restA = smooth(e); fullA = 0; off = 0; mL = 0; mR = 0;
            if (e >= 1) {
                l.gliding = false;
                l.schedule(CYCLE_REST_MS);
                c.drawText(l.rest, x, y, text);
                return;
            }
        }
        if (restA > 0) {
            text.setAlpha(Math.round(base * restA));
            c.drawText(l.rest, x, y, text);
        }
        if (fullA > 0 && l.strip != null) {
            float top = y - text.getTextSize() * 1.1f, bottom = y + text.getTextSize() * 0.4f;
            int saved = c.saveLayer(x, top, NowPlayingRenderer.RIGHT, bottom, null);
            stripPaint.setAlpha(Math.round(base * fullA));
            c.drawBitmap(l.strip, x + off, y - l.ascent, stripPaint);
            mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            if (mL > 0.004f) { mask.setShader(l.maskL); mask.setAlpha(Math.round(255 * mL)); c.drawRect(x, top, x + MASK_PX, bottom, mask); }
            if (mR > 0.004f) { mask.setShader(l.maskR); mask.setAlpha(Math.round(255 * mR)); c.drawRect(NowPlayingRenderer.RIGHT - MASK_PX, top, NowPlayingRenderer.RIGHT, bottom, mask); }
            c.restoreToCount(saved);
        }
        if (frozenAt < 0) postInvalidateOnAnimation();
    }

    private static float smooth(float t) { t = Math.max(0, Math.min(1, t)); return t * t * (3 - 2 * t); }

    /** Constant speed with eased ends over the first and last {@code e} of the time (GlideText.EasedLinear). */
    private static float easedLinear(float t, float e) {
        e = Math.max(0f, Math.min(0.5f, e));
        if (e <= 0f) return t;
        float v = 1f / (1f - e);
        if (t < e) return v * t * t / (2f * e);
        if (t > 1f - e) { float r = 1f - t; return 1f - v * r * r / (2f * e); }
        return v * (t - e / 2f);
    }

    void setTrack(String t, String a, String al, int color) {
        t = t == null ? "" : t;
        a = a == null ? "" : a;
        al = al == null ? "" : al.toUpperCase(java.util.Locale.getDefault());
        dot.setColor(color);
        // Spotify sends the same metadata again now and then: only new text restarts the glide cycle, or it would
        // never get past the title.
        if (t.equals(title) && a.equals(artist) && al.equals(album)) { invalidate(); return; }
        title = t;
        artist = a;
        album = al;
        measureLines();
        invalidate();
    }

    // The three readouts at the top right: sync delay, the TV's volume, and the live level (its meter is drawn by
    // NowPlayingRenderer, because it moves every frame); this view draws their words.
    static final float PILL_Y = 64, PILL_H = 48, PILL_GAP = 14;
    static final float LEVEL_W = 214, VOL_W = 200, SYNC_W = 236;
    static final float LEVEL_X = NowPlayingRenderer.RIGHT - LEVEL_W, VOL_X = LEVEL_X - PILL_GAP - VOL_W, SYNC_X = VOL_X - PILL_GAP - SYNC_W;
    private int syncMs, volume;
    private boolean muted;

    /** When the sync pill's value last changed, for NowPlayingRenderer's lit edge; uptime ms. */
    volatile long syncHotUntil;

    void setSync(int ms, boolean adjusting) {
        syncMs = ms;
        if (adjusting) {
            syncHotUntil = android.os.SystemClock.uptimeMillis() + 1600;
            postInvalidateDelayed(1650);
        }
        invalidate();
    }

    boolean muted() { return muted; }

    void setVolume(int v, boolean m) {
        if (v == volume && m == muted) return;
        volume = v;
        muted = m;
        invalidate();
    }

    void setTimes(long pos, long dur) {
        String e = time(pos), l = dur > 0 ? "−" + time(Math.max(0, dur - pos)) : "";
        if (e.equals(elapsed) && l.equals(left)) return;
        elapsed = e;
        left = l;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = getWidth() / 1920f;
        c.save();
        c.scale(s, s);
        float x = NowPlayingRenderer.TEXT_X;
        for (int i = 0; i < 3; i++) drawLine(c, i);
        set(regular, 22, 0.08f, 0x80FFFFFF);
        c.drawText(elapsed, x, NowPlayingRenderer.PROG_Y + 48, text);
        c.drawText(left, NowPlayingRenderer.RIGHT - text.measureText(left), NowPlayingRenderer.PROG_Y + 48, text);
        boolean hot = android.os.SystemClock.uptimeMillis() < syncHotUntil;
        int accent = dot.getColor();
        label(c, "SYNC", SYNC_X);
        value(c, (hot ? "▴▾  " : "") + syncMs + " ms", SYNC_X + SYNC_W, 0xFFFFFFFF);
        if (muted) {
            set(regular, 17, 0.28f, accent);
            c.drawText("MUTED", VOL_X + (VOL_W - text.measureText("MUTED")) / 2, PILL_Y + PILL_H / 2 + 6, text);
        } else {
            label(c, "VOLUME", VOL_X);
            value(c, String.valueOf(volume), VOL_X + VOL_W, 0xFFFFFFFF);
        }
        label(c, "LEVEL", LEVEL_X);
        c.restore();
    }

    /** Labels in the album's accent, values in white: what a readout is reads apart from what it says. */
    private void label(Canvas c, String s, float x) {
        set(regular, 17, 0.28f, (dot.getColor() & 0xFFFFFF) | 0xD0000000);
        c.drawText(s, x + 24, PILL_Y + PILL_H / 2 + 6, text);
    }

    private void value(Canvas c, String s, float right, int color) {
        set(light, 22, 0.04f, color);
        c.drawText(s, right - 24 - text.measureText(s), PILL_Y + PILL_H / 2 + 8, text);
    }

    private void set(Typeface t, float size, float spacing, int color) {
        text.setTypeface(t);
        text.setTextSize(size);
        text.setLetterSpacing(spacing);
        text.setColor(color);
    }

    private String fit(String s, float w) {
        if (text.measureText(s) <= w) return s;
        while (s.length() > 1 && text.measureText(s + "…") > w) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    private static String time(long ms) {
        long s = ms / 1000;
        return (s / 60) + ":" + String.format(java.util.Locale.ROOT, "%02d", s % 60);
    }
}
