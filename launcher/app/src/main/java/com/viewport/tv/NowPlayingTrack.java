package com.viewport.tv;

import static android.media.MediaMetadata.*;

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
import com.viewport.tv.materialcolor.hct.Hct;
import com.viewport.tv.materialcolor.quantize.QuantizerCelebi;
import com.viewport.tv.materialcolor.score.Score;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

/**
 * One track as the Now playing scene draws it, built once off the main and GL threads: the square sleeve, the
 * lettering in both layouts (centred under the cover for Orbit and Prism, left-aligned beside it for Tide) and three
 * colours from the cover. A line too long for its layout's box is drawn whole from the box's left edge, and the
 * scene scrolls it (see {@link #over}). Immutable, so the GL thread can read it while the next one is built.
 */
final class NowPlayingTrack {
    /**
     * The lettering sheet: two 200 px rows, one per layout. The scene shows 1280 px of it; the rest holds the tail
     * of a long line, so a line longer than {@code WORDS_W} minus its box's left edge is ellipsized there.
     */
    static final int ART = 640, WORDS_W = 2048, WORDS_H = 400;
    /** Each layout's text box in the sheet's x: the centred row 0 and the left-aligned row 1. */
    static final float[] BOX_LEFT = {20, 8}, BOX_RIGHT = {1260, 928};
    /** How far each line overflows its box, in px: title and artist of row 0, then of row 1; 0 when it fits. */
    final float[] over = new float[4];

    final Bitmap art, words;
    final long duration;
    /** The cover's two leading hues by area and chroma, fitted to glow on black, and a pale tint of the first. */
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
            c.drawBitmap(
                    b,
                    new Rect(x, y, x + size, y + size),
                    new Rect(0, 0, ART, ART),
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
            float left = BOX_LEFT[i], box = BOX_RIGHT[i] - left;
            p.setTypeface(medium);
            p.setColor(Color.WHITE);
            p.setTextSize(i == 0 ? 70 : 86);
            p.setLetterSpacing(-.025f);
            // A long title shrinks to fit, down to 46 px, before it scrolls.
            p.setTextSize(Math.max(
                    46, Math.min(p.getTextSize(), p.getTextSize() * box / Math.max(1, p.measureText(title)))));
            over[2 * i] = line(c, title, p, i, 100 + i * 200);
            p.setTypeface(light);
            p.setColor(0xcfffffff);
            p.setTextSize(i == 0 ? 40 : 46);
            p.setLetterSpacing(.008f);
            over[2 * i + 1] = line(c, artist, p, i, 163 + i * 200);
        }
    }

    /**
     * Draws one line in row {@code row}: as the layout places it when it fits, else whole from the box's left edge.
     * Returns how far it overflows the box.
     */
    private static float line(Canvas c, String t, TextPaint p, int row, float baseline) {
        float left = BOX_LEFT[row], box = BOX_RIGHT[row] - left;
        float w = p.measureText(t);
        if (w <= box) {
            p.setTextAlign(row == 0 ? Paint.Align.CENTER : Paint.Align.LEFT);
            c.drawText(t, row == 0 ? 640 : left, baseline, p);
            return 0;
        }
        String shown = TextUtils.ellipsize(t, p, WORDS_W - left - 8, TextUtils.TruncateAt.END)
                .toString();
        p.setTextAlign(Paint.Align.LEFT);
        c.drawText(shown, left, baseline, p);
        return p.measureText(shown) - box;
    }

    /** Players re-send metadata for the same recording; those refreshes must not restart the track change. */
    boolean matches(NowPlayingTrack other) {
        return other != null
                && duration == other.duration
                && title.equals(other.title)
                && artist.equals(other.artist)
                && art.sameAs(other.art);
    }

    private static String value(MediaMetadata m, String a, String b) {
        String s = m.getString(a);
        if (TextUtils.isEmpty(s)) s = m.getString(b);
        return s == null ? "" : s;
    }

    /** Embedded bitmaps first; a URI only from a local provider, since the launcher never touches the network. */
    private static Bitmap artwork(Context c, MediaMetadata m) {
        for (String k : new String[] {METADATA_KEY_ALBUM_ART, METADATA_KEY_ART, METADATA_KEY_DISPLAY_ICON}) {
            Bitmap b = m.getBitmap(k);
            if (b != null) return b;
        }
        for (String k :
                new String[] {METADATA_KEY_ALBUM_ART_URI, METADATA_KEY_ART_URI, METADATA_KEY_DISPLAY_ICON_URI}) {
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

    /**
     * Picks the accents the way Android picks one from the wallpaper: the cover is clustered into up to 128
     * colours, and Material's scorer ranks them by the area their hue covers and by chroma. A hue under 1 % of the
     * cover can't win, so a small vivid detail (a record-label logo, a sticker) never beats the cover's own colour.
     * The two picks are then fitted to glow on black (see {@link #glow}); the third colour is a pale tint of the
     * first. A cover with no colour at all (black and white) gets soft whites.
     */
    static int[] palette(Bitmap b) {
        // Halving steps stand in for an area average: one filtered scale from 640 to 128 would skip most pixels.
        Bitmap s = b;
        while (s.getWidth() > 256) s = Bitmap.createScaledBitmap(s, s.getWidth() / 2, s.getHeight() / 2, true);
        s = Bitmap.createScaledBitmap(s, 128, 128, true);
        int[] px = new int[128 * 128];
        s.getPixels(px, 0, 128, 0, 0, 128, 128);
        int[] ab = accents(px);
        float[] h = new float[3];
        Color.colorToHSV(ab[0], h);
        h[1] *= 0.3f;
        h[2] = 1f;
        return new int[] {ab[0], ab[1], Color.HSVToColor(h)};
    }

    /** The primary and secondary accent of opaque ARGB pixels; plain Java, so it runs in unit tests. */
    static int[] accents(int[] px) {
        Map<Integer, Integer> clusters = QuantizerCelebi.quantize(px, 128);
        List<Integer> ranked = Score.score(clusters, 2, NO_COLOUR);
        if (ranked.get(0) == NO_COLOUR) return new int[] {0xFFECECF0, 0xFFB4B8C4};
        return new int[] {glow(ranked.get(0), false), glow(ranked.get(ranked.size() > 1 ? 1 : 0), true)};
    }

    /** Score's fallback for a cover with no usable colour; transparent, so it can't be a real cluster. */
    private static final int NO_COLOUR = 0x00000000;

    /**
     * Fits a picked colour to glow on black, in HCT, where tone is perceived lightness: the hue is kept, the tone
     * follows the cover's within 68–84 (yellows from 78, below which they read as olive), and the chroma is raised
     * with a floor, so a muted cover gives a soft accent and a vivid one stays vivid. A paper-white or cream pick
     * stays a soft white: forcing chroma onto it would tint it green-yellow.
     */
    static int glow(int argb, boolean secondary) {
        Hct c = Hct.fromInt(argb);
        if (c.getChroma() < 12 && c.getTone() > 85)
            return Hct.from(c.getHue(), 6, secondary ? 80 : 90).toInt();
        double low = c.getHue() >= 75 && c.getHue() <= 120 ? 78 : 68;
        double tone = Math.min(Math.max(c.getTone(), low), 84) - (secondary ? 8 : 0);
        double chroma = Math.min(Math.max(c.getChroma() * 1.6, 34), 90);
        return Hct.from(c.getHue(), chroma, tone).toInt();
    }
}
