package com.viewport.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.media.MediaMetadata;
import android.net.Uri;
import android.text.TextPaint;
import android.text.TextUtils;

import java.io.InputStream;

import static android.media.MediaMetadata.*;

/**
 * One track as the Now playing scene draws it, built once off the main and GL threads: the square sleeve, the
 * lettering in both layouts (centred under the cover for Orbit and Prism, left-aligned beside it for Tide) and three
 * colours from the cover. Immutable, so the GL thread can read it while the next one is built.
 */
final class NowPlayingTrack {
    static final int ART = 640, WORDS_W = 1280, WORDS_H = 400;
    final Bitmap art, words;
    final long duration;
    /** The cover's two most vivid distinct hues, lifted to glow on black, and a pale tint of the first. */
    final int[] colors;
    final String title, artist;

    /** Any thread but the main one: it decodes artwork from a local provider when the session gives only a URI. */
    NowPlayingTrack(Context context, MediaMetadata m) {
        duration = m == null ? 0 : m.getLong(METADATA_KEY_DURATION);
        title = m == null ? "" : value(m, METADATA_KEY_TITLE, METADATA_KEY_DISPLAY_TITLE);
        artist = m == null ? "" : value(m, METADATA_KEY_ARTIST, METADATA_KEY_ALBUM_ARTIST);
        Bitmap b = m == null ? null : artwork(context, m);
        art = Bitmap.createBitmap(ART, ART, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(art);
        c.drawColor(0xff202139);
        if (b != null) {
            if (b.getConfig() == Bitmap.Config.HARDWARE) b = b.copy(Bitmap.Config.ARGB_8888, false);
            int size = Math.min(b.getWidth(), b.getHeight());
            int x = (b.getWidth() - size) / 2, y = (b.getHeight() - size) / 2;
            c.drawBitmap(b, new Rect(x, y, x + size, y + size), new Rect(0, 0, ART, ART),
                    new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
        } else {
            // No artwork: concentric rings, so the sleeve still has a surface for the bevel to light.
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xffbfbfff);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2);
            for (int i = 0; i < 32; i++) c.drawCircle(ART / 2f, ART / 2f, 100 + i * 5, p);
        }
        colors = palette(art);
        words = Bitmap.createBitmap(WORDS_W, WORDS_H, Bitmap.Config.ARGB_8888);
        c = new Canvas(words);
        Typeface medium = UiFont.get(context, R.string.font_medium), light = UiFont.get(context, R.string.font_light);
        // Row 0 (the top half): centred, for Orbit and Prism. Row 1: left-aligned and larger, for Tide.
        for (int i = 0; i < 2; i++) {
            TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            int x = i == 0 ? WORDS_W / 2 : 8, width = i == 0 ? 1240 : 920;
            if (i == 0) p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(medium);
            p.setColor(Color.WHITE);
            p.setTextSize(i == 0 ? 70 : 86);
            p.setLetterSpacing(-.025f);
            // A long title shrinks to fit, down to 46 px, before it is ellipsized.
            p.setTextSize(Math.max(46, Math.min(p.getTextSize(), p.getTextSize() * width / Math.max(1, p.measureText(title)))));
            c.drawText(fit(title, p, width), x, 100 + i * 200, p);
            p.setTypeface(light);
            p.setColor(0xcfffffff);
            p.setTextSize(i == 0 ? 40 : 46);
            p.setLetterSpacing(.008f);
            c.drawText(fit(artist, p, width), x, 163 + i * 200, p);
        }
    }

    /** Players re-send metadata for the same recording; those refreshes must not restart the track change. */
    boolean matches(NowPlayingTrack other) {
        return other != null && duration == other.duration && title.equals(other.title)
                && artist.equals(other.artist) && art.sameAs(other.art);
    }

    private static String fit(String t, TextPaint p, int width) {
        return TextUtils.ellipsize(t, p, width, TextUtils.TruncateAt.END).toString();
    }

    private static String value(MediaMetadata m, String a, String b) {
        String s = m.getString(a);
        if (TextUtils.isEmpty(s)) s = m.getString(b);
        return s == null ? "" : s;
    }

    /** Embedded bitmaps first; a URI only from a local provider, since the launcher never touches the network. */
    private static Bitmap artwork(Context c, MediaMetadata m) {
        for (String k : new String[]{METADATA_KEY_ALBUM_ART, METADATA_KEY_ART, METADATA_KEY_DISPLAY_ICON}) {
            Bitmap b = m.getBitmap(k);
            if (b != null) return b;
        }
        for (String k : new String[]{METADATA_KEY_ALBUM_ART_URI, METADATA_KEY_ART_URI, METADATA_KEY_DISPLAY_ICON_URI}) {
            String s = m.getString(k);
            if (s == null) continue;
            Uri uri = Uri.parse(s);
            if (!"content".equals(uri.getScheme()) && !"android.resource".equals(uri.getScheme())) continue;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                Bitmap b = BitmapFactory.decodeStream(in);
                if (b != null) return b;
            } catch (Exception ignored) {
                // A provider that refuses or has gone: the next key, else the ringed sleeve.
            }
        }
        return null;
    }

    /** Scored on a 24×24 thumbnail by saturation and brightness; the second hue must sit 35° or more from the first. */
    static int[] palette(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 24, 24, true);
        float bestScore = -1, secondScore = -1, bestHue = 0;
        int best = 0xFF8C7CFF, second = 0xFF4FD1FF;
        float[] hsv = new float[3];
        int[] px = new int[24 * 24];
        s.getPixels(px, 0, 24, 0, 0, 24, 24);
        for (int c : px) {
            Color.colorToHSV(c, hsv);
            float score = hsv[1] * hsv[2] * (0.3f + hsv[2]);
            if (score > bestScore) {
                bestScore = score;
                best = c;
                bestHue = hsv[0];
            }
        }
        for (int c : px) {
            Color.colorToHSV(c, hsv);
            float d = Math.abs(hsv[0] - bestHue);
            d = Math.min(d, 360 - d);
            float score = hsv[1] * hsv[2] * (0.3f + hsv[2]) * (d > 35 ? 1f : 0.15f);
            if (score > secondScore) {
                secondScore = score;
                second = c;
            }
        }
        int a = lift(best, 0.8f, 0.98f), b2 = lift(second, 0.65f, 0.95f);
        float[] h = new float[3];
        Color.colorToHSV(a, h);
        h[1] *= 0.3f;
        h[2] = 1f;
        return new int[]{a, b2, Color.HSVToColor(h)};
    }

    /** Greys stay grey; a colour is pushed to at least this saturation and brightness so it glows on black. */
    private static int lift(int c, float minS, float minV) {
        float[] h = new float[3];
        Color.colorToHSV(c, h);
        if (h[1] > 0.12f) h[1] = Math.max(h[1], minS);
        h[2] = Math.max(h[2], minV);
        return Color.HSVToColor(h);
    }
}
