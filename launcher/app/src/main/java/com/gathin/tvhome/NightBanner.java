package com.gathin.tvhome;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

/**
 * appearance Night: a dark variant of a light app banner (Netflix's or YouTube's white tile). Its lightness is flipped
 * and its colours kept: the white ground turns a warm near-black, black lettering turns cream, red stays red. Every
 * other banner (Prime Video, Apple TV, Spotify, any app installed later) is darkened a little and its whites turn
 * cream. Made once per banner, off the main thread.
 */
final class NightBanner {
    private NightBanner() { }

    /** The ground counts as light from this mean luminance (0 to 1) of the opaque pixels. */
    static final float LIGHT = 0.6f;
    /** Where white and black land: a warm near-black ground, cream lettering. */
    static final float FLOOR = 0.07f, CEIL = 0.90f;

    /** A dark variant {@code width} px wide, or null when the banner is not light. */
    static Bitmap make(Drawable banner, int width) {
        int iw = banner.getIntrinsicWidth(), ih = banner.getIntrinsicHeight();
        if (iw <= 0 || ih <= 0) return null;
        int w = Math.max(1, Math.min(width, iw)), h = Math.max(1, Math.round(w * ih / (float) iw));
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Drawable d = banner.getConstantState() != null ? banner.getConstantState().newDrawable().mutate() : banner;
        d.setBounds(0, 0, w, h);
        d.draw(new Canvas(b));
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        float[] hsl = new float[3];
        if (!light(px)) {
            // Every other banner (Prime Video's blue, Apple TV's grey, Spotify's black): a little darker, its whites a
            // soft cream. The owner liked it on Prime Video and Disney+ and asked for it on every app, new ones too.
            for (int i = 0; i < px.length; i++) {
                int c = px[i], a = c >>> 24;
                if (a == 0) continue;
                toHsl(c, hsl);
                boolean whitish = hsl[1] < 0.18f && hsl[2] > 0.72f;
                int rgb = whitish ? warm(fromHsl(0f, 0f, VIVID_WHITE), VIVID_WHITE)
                        : fromHsl(hsl[0], hsl[1], hsl[2] * VIVID_DARKEN);
                px[i] = (a << 24) | rgb;
            }
            b.setPixels(px, 0, w, 0, 0, w, h);
            return b;
        }
        for (int i = 0; i < px.length; i++) {
            int c = px[i], a = c >>> 24;
            if (a == 0) continue;
            toHsl(c, hsl);
            float l = FLOOR + (1f - hsl[2]) * (CEIL - FLOOR);
            float sat = hsl[1];
            int rgb = fromHsl(hsl[0], sat, l);
            if (sat < 0.12f) rgb = warm(rgb, l);   // greys and whites: Ember's warm neutrals
            px[i] = (a << 24) | rgb;
        }
        b.setPixels(px, 0, w, 0, 0, w, h);
        return b;
    }

    /** Any other banner's lightness, and where its whites land (cream, not white). */
    static final float VIVID_DARKEN = 0.80f, VIVID_WHITE = 0.70f;

    static boolean light(int[] px) {
        double sum = 0;
        int n = 0;
        for (int i = 0; i < px.length; i += 7) {
            int c = px[i];
            if ((c >>> 24) < 200) continue;
            sum += (0.2126 * ((c >> 16) & 255) + 0.7152 * ((c >> 8) & 255) + 0.0722 * (c & 255)) / 255.0;
            n++;
        }
        return n > 0 && sum / n >= LIGHT;
    }

    /** A neutral at lightness {@code l}, tinted towards Ember's warm (more at the dark end). */
    private static int warm(int rgb, float l) {
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, bl = rgb & 255;
        float k = l < 0.5f ? 0.10f : 0.06f;
        r = Math.min(255, Math.round(r * (1 + k)));
        bl = Math.round(bl * (1 - k));
        return (r << 16) | (g << 8) | bl;
    }

    static void toHsl(int c, float[] out) {
        float r = ((c >> 16) & 255) / 255f, g = ((c >> 8) & 255) / 255f, b = (c & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), l = (max + min) / 2f, d = max - min;
        float h = 0f, s = 0f;
        if (d > 1e-6f) {
            s = l > 0.5f ? d / (2f - max - min) : d / (max + min);
            if (max == r) h = ((g - b) / d + (g < b ? 6 : 0)) / 6f;
            else if (max == g) h = ((b - r) / d + 2) / 6f;
            else h = ((r - g) / d + 4) / 6f;
        }
        out[0] = h;
        out[1] = s;
        out[2] = l;
    }

    static int fromHsl(float h, float s, float l) {
        float r, g, b;
        if (s <= 0f) {
            r = g = b = l;
        } else {
            float q = l < 0.5f ? l * (1 + s) : l + s - l * s, p = 2 * l - q;
            r = hue(p, q, h + 1f / 3f);
            g = hue(p, q, h);
            b = hue(p, q, h - 1f / 3f);
        }
        return (Math.round(r * 255) << 16) | (Math.round(g * 255) << 8) | Math.round(b * 255);
    }

    private static float hue(float p, float q, float t) {
        if (t < 0) t += 1;
        if (t > 1) t -= 1;
        if (t < 1f / 6f) return p + (q - p) * 6 * t;
        if (t < 0.5f) return q;
        if (t < 2f / 3f) return p + (q - p) * (2f / 3f - t) * 6;
        return p;
    }
}
