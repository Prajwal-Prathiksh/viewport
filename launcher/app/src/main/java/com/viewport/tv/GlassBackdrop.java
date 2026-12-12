package com.viewport.tv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;

/**
 * liquid_glass_adaptive: a 32x18 thumbnail of Home's picture, made once per picture on the wallpaper's decoder thread,
 * the average colour of any part of it, and the picture's light: where its brightest mass sits, its colour and how
 * strongly it stands out. The glass reads what is behind it from here, never from the screen.
 */
final class GlassBackdrop {
    static final int W = 32, H = 18;
    private final int[] pixels;

    /**
     * The picture's key light, as the glass sees it: a unit vector from the screen's centre towards the picture's
     * brightest mass (x right, y down), the highlights' colour (opaque, at full brightness), and 0..1 how much the
     * light stands out from the rest of the picture (0 for an even, flat picture: the glass then keeps its default
     * light from above).
     */
    final float lightX, lightY, lightAmount;
    final int lightColour;
    /**
     * The picture's accent: the average of its most vivid pixels (saturated and not dark), at full brightness; 0 for
     * a nearly colourless picture.
     */
    final int accent;

    private GlassBackdrop(int[] pixels) {
        this.pixels = pixels;
        float[] lum = new float[pixels.length];
        for (int i = 0; i < pixels.length; i++) lum[i] = luminance(pixels[i]);
        float[] sorted = lum.clone();
        java.util.Arrays.sort(sorted);
        float median = sorted[sorted.length / 2], p75 = sorted[sorted.length * 3 / 4];
        float p95 = sorted[sorted.length * 95 / 100];
        // The light's centroid: the pixels above the upper quartile, weighted by how far above it they are, so a sun or a
        // bright window pulls hard and a uniformly lit sky only a little. Measured with the picture's own aspect, so a
        // light at a side corner reads as sideways rather than diagonal.
        double sx = 0, sy = 0, sw = 0;
        long cr = 0, cg = 0, cb = 0;
        int cn = 0;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                float l = lum[y * W + x];
                float w = Math.max(0f, l - p75);
                if (w <= 0f) continue;
                w *= w;
                sx += w * ((x + 0.5) / W - 0.5) * (16.0 / 9.0);
                sy += w * ((y + 0.5) / H - 0.5);
                sw += w;
                if (l >= p95) {
                    int c = pixels[y * W + x];
                    cr += (c >> 16) & 255;
                    cg += (c >> 8) & 255;
                    cb += c & 255;
                    cn++;
                }
            }
        }
        double len = sw > 0 ? Math.hypot(sx / sw, sy / sw) : 0;
        if (len < 0.02) {
            lightX = 0f;
            lightY = -1f;
        } else {
            lightX = (float) (sx / sw / len);
            lightY = (float) (sy / sw / len);
        }
        // Contrast between the highlights and the middle tone, and how far off-centre they sit: a flat or centred
        // light has no direction worth following.
        float contrast = Math.max(0f, Math.min(1f, (p95 - median) * 2.2f));
        float offCentre = (float) Math.min(1.0, len * 4.0);
        lightAmount = contrast * (0.35f + 0.65f * offCentre);
        float[] score = new float[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            int c = pixels[i];
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
            score[i] = mx == 0 ? 0f : (mx - mn) / (float) mx * (float) Math.sqrt(mx / 255f);
        }
        float[] ranked = score.clone();
        java.util.Arrays.sort(ranked);
        float cut = ranked[ranked.length * 92 / 100];
        long ar = 0, ag = 0, ab = 0;
        int an = 0;
        for (int i = 0; i < pixels.length; i++) {
            if (score[i] < cut || score[i] <= 0f) continue;
            int c = pixels[i];
            ar += (c >> 16) & 255;
            ag += (c >> 8) & 255;
            ab += c & 255;
            an++;
        }
        if (an == 0 || cut < 0.12f) {
            accent = 0;
        } else {
            int r = (int) (ar / an), g = (int) (ag / an), b = (int) (ab / an);
            int max = Math.max(1, Math.max(r, Math.max(g, b)));
            accent = 0xFF000000 | (r * 255 / max) << 16 | (g * 255 / max) << 8 | (b * 255 / max);
        }
        if (cn == 0) {
            lightColour = 0xFFFFFFFF;
        } else {
            int r = (int) (cr / cn), g = (int) (cg / cn), b = (int) (cb / cn);
            int max = Math.max(1, Math.max(r, Math.max(g, b)));
            lightColour = 0xFF000000 | (r * 255 / max) << 16 | (g * 255 / max) << 8 | (b * 255 / max);
        }
    }

    /** Thumbnails already made, by path: about 2 KB each, so a picture is decoded for the glass once, not per showing. */
    private static final java.util.LinkedHashMap<String, GlassBackdrop> CACHE =
            new java.util.LinkedHashMap<String, GlassBackdrop>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, GlassBackdrop> eldest) {
                    return size() > 64;
                }
            };

    /** The cached thumbnail of {@code file}, or null when it has not been made yet. */
    static GlassBackdrop cached(File file) {
        synchronized (CACHE) {
            return CACHE.get(file.getPath());
        }
    }

    /** The thumbnail of {@code file}, from the cache or decoded small (a large sample size), or null. Off the main thread. */
    static GlassBackdrop of(File file) {
        GlassBackdrop c = cached(file);
        if (c != null) return c;
        GlassBackdrop b = decode(file);
        if (b != null) {
            synchronized (CACHE) {
                CACHE.put(file.getPath(), b);
            }
        }
        return b;
    }

    private static GlassBackdrop decode(File file) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int sample = 1;
            while (o.outWidth / (sample * 2) >= W * 2 && o.outHeight / (sample * 2) >= H * 2) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap small = BitmapFactory.decodeFile(file.getPath(), o);
            if (small == null) return null;
            Bitmap thumb = Bitmap.createScaledBitmap(small, W, H, true);
            if (thumb != small) small.recycle();
            int[] px = new int[W * H];
            thumb.getPixels(px, 0, W, 0, 0, W, H);
            thumb.recycle();
            return new GlassBackdrop(px);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    /** A tiny immutable copy for the clock shader. The cached thumbnail stays independent of GL resources. */
    Bitmap reflection() {
        return Bitmap.createBitmap(pixels, W, H, Bitmap.Config.ARGB_8888);
    }

    /** The average colour (opaque RGB) over the fractions l..r, t..b of the picture (0..1 each), or -1 when empty. */
    int average(float l, float t, float r, float b) {
        int x0 = clamp((int) Math.floor(l * W)), x1 = clamp((int) Math.ceil(r * W) - 1);
        int y0 = clampY((int) Math.floor(t * H)), y1 = clampY((int) Math.ceil(b * H) - 1);
        if (x1 < x0 || y1 < y0) return -1;
        long sr = 0, sg = 0, sb = 0;
        int n = 0;
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                int c = pixels[y * W + x];
                sr += (c >> 16) & 255;
                sg += (c >> 8) & 255;
                sb += c & 255;
                n++;
            }
        }
        return 0xFF000000 | (int) (sr / n) << 16 | (int) (sg / n) << 8 | (int) (sb / n);
    }

    /** Relative brightness of an sRGB colour, 0..1 (Rec. 709 weights on the stored values: good enough to judge glass). */
    static float luminance(int c) {
        return (0.2126f * ((c >> 16) & 255) + 0.7152f * ((c >> 8) & 255) + 0.0722f * (c & 255)) / 255f;
    }

    private static int clamp(int x) {
        return Math.max(0, Math.min(W - 1, x));
    }

    private static int clampY(int y) {
        return Math.max(0, Math.min(H - 1, y));
    }
}
