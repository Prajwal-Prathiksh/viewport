package com.viewport.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorSpace;
import android.graphics.ImageDecoder;
import android.os.Build;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import org.json.JSONObject;

/**
 * gallery_mode's pictures and captions. The theme's gallery/ folder (jpg, png, webp and, on Android 12+, AVIF) with
 * gallery.json, or, when it has no images, the wallpaper collection with its captions.txt names. Decodes at screen
 * size so a 4K picture never becomes a 4K bitmap.
 */
final class GalleryImages {
    private GalleryImages() {}

    static final int MAX_IMAGES = 600;

    /** A picture's caption: title, a one-line description and a small meta line (artist · year · place). */
    static final class Caption {
        final String title, line, meta;

        Caption(String title, String line, String meta) {
            this.title = title == null ? "" : title.trim();
            this.line = line == null ? "" : line.trim();
            this.meta = meta == null ? "" : meta.trim();
        }

        boolean isEmpty() {
            return title.isEmpty() && line.isEmpty() && meta.isEmpty();
        }
    }

    /** The playlist: gallery/ images, or the wallpaper collection when there are none. */
    static List<File> list(Context ctx) {
        File dir = Config.dir(ctx);
        if (dir == null) return Collections.emptyList();
        List<File> images = images(new File(dir, ThemeFiles.GALLERY));
        if (images.isEmpty()) images = WallpaperRotation.images(new File(dir, ThemeFiles.WALLPAPERS));
        return images;
    }

    static List<File> images(File folder) {
        List<File> out = new ArrayList<>();
        File[] entries = folder == null ? null : folder.listFiles();
        if (entries == null) return out;
        Arrays.sort(entries, Comparator.comparing(File::getName));
        boolean avif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        for (File f : entries) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (!f.isFile()
                    || f.length() == 0
                    || f.length() > 20L * 1024 * 1024
                    || !ThemeFiles.galleryImage(f.getName())) continue;
            if (n.endsWith(".avif") && !avif) continue;
            out.add(f);
            if (out.size() == MAX_IMAGES) break;
        }
        return out;
    }

    /** Captions by file name: gallery/gallery.json, then wallpapers/captions.txt as titles for the collection. */
    static Map<String, Caption> captions(Context ctx) {
        File dir = Config.dir(ctx);
        Map<String, Caption> out = new HashMap<>();
        if (dir == null) return out;
        for (Map.Entry<String, String> e :
                WallpaperCaptions.read(new File(dir, ThemeFiles.WALLPAPERS)).entrySet()) {
            out.put(e.getKey(), new Caption(e.getValue(), "", ""));
        }
        JSONObject images = galleryJson(dir);
        if (images == null) return out;
        for (java.util.Iterator<String> it = images.keys(); it.hasNext(); ) {
            String name = it.next();
            JSONObject c = images.optJSONObject(name);
            if (c == null) continue;
            Caption cap = new Caption(c.optString("title", ""), c.optString("line", ""), c.optString("meta", ""));
            if (!cap.isEmpty()) out.put(name, cap);
        }
        return out;
    }

    /** gallery/gallery.json's "images" object, or null. */
    private static JSONObject galleryJson(File dir) {
        File json = new File(new File(dir, ThemeFiles.GALLERY), ThemeFiles.GALLERY_JSON);
        if (!json.isFile() || json.length() >= 2L * 1024 * 1024) return null;
        try {
            return new JSONObject(new String(Files.readAllBytes(json.toPath()), StandardCharsets.UTF_8))
                    .optJSONObject("images");
        } catch (Exception e) {
            return null; // a broken gallery.json: no captions, no tones
        }
    }

    /** {lum, hi} by file name, from gallery.json (gallery_tone); pictures without both are left out. */
    static Map<String, int[]> tones(Context ctx) {
        Map<String, int[]> out = new HashMap<>();
        File dir = Config.dir(ctx);
        JSONObject images = dir == null ? null : galleryJson(dir);
        if (images == null) return out;
        for (java.util.Iterator<String> it = images.keys(); it.hasNext(); ) {
            String name = it.next();
            JSONObject c = images.optJSONObject(name);
            if (c == null || !(c.opt("lum") instanceof Number) || !(c.opt("hi") instanceof Number)) continue;
            out.put(name, new int[] {c.optInt("lum"), c.optInt("hi")});
        }
        return out;
    }

    /** Letterboxed over a blurred copy when the picture's shape is more than 15% from the screen's. */
    static boolean letterbox(int w, int h, int screenW, int screenH) {
        if (w <= 0 || h <= 0 || screenW <= 0 || screenH <= 0) return false;
        double a = w / (double) h, s = screenW / (double) screenH;
        return Math.abs(a - s) / s > 0.15;
    }

    /** A decoded picture and whether it is letterboxed. */
    static final class Picture {
        final Bitmap bitmap;
        final boolean letterbox;
        final String name;
        final File file;
        /** gallery_legibility: how bright it is behind the clock and behind the bottom text (0 to 1), or null. */
        volatile float[] behindText;

        Picture(Bitmap bitmap, boolean letterbox, File file) {
            this.bitmap = bitmap;
            this.letterbox = letterbox;
            this.file = file;
            this.name = file.getName();
        }
    }

    /** Screen fractions {left, top, right, bottom}: the clock, the caption, the Now playing card. */
    private static final float[][] TEXT_AREAS = {
        {0f, 0.02f, 0.24f, 0.17f}, {0.04f, 0.64f, 0.46f, 0.90f}, {0.63f, 0.66f, 0.96f, 0.88f}
    };

    /**
     * gallery_legibility: {behind the clock, behind the caption or card (the brighter)}, each the 80th-percentile
     * luminance (0 to 1) of that area of the picture as a screen-covering crop. A hardware bitmap is read back once,
     * off the main thread. Null when it cannot be read.
     */
    static float[] behindText(Bitmap b, int screenW, int screenH) {
        Bitmap sw = null;
        try {
            sw = b.getConfig() == Bitmap.Config.HARDWARE ? b.copy(Bitmap.Config.ARGB_8888, false) : b;
            if (sw == null) return null;
            int w = sw.getWidth(), h = sw.getHeight();
            float s = Math.max(screenW / (float) w, screenH / (float) h);
            float cropW = screenW / s, cropH = screenH / s, x0 = (w - cropW) / 2f, y0 = (h - cropH) / 2f;
            float[] p80 = new float[TEXT_AREAS.length];
            int[] hist = new int[32];
            for (int a = 0; a < TEXT_AREAS.length; a++) {
                java.util.Arrays.fill(hist, 0);
                int l = Math.round(x0 + TEXT_AREAS[a][0] * cropW), t = Math.round(y0 + TEXT_AREAS[a][1] * cropH);
                int r = Math.round(x0 + TEXT_AREAS[a][2] * cropW), bt = Math.round(y0 + TEXT_AREAS[a][3] * cropH);
                int step = Math.max(1, (r - l) / 48), n = 0;
                for (int y = Math.max(0, t); y < Math.min(h, bt); y += step) {
                    for (int x = Math.max(0, l); x < Math.min(w, r); x += step) {
                        int c = sw.getPixel(x, y);
                        float lum =
                                (0.2126f * ((c >> 16) & 255) + 0.7152f * ((c >> 8) & 255) + 0.0722f * (c & 255)) / 255f;
                        hist[Math.min(31, (int) (lum * 32))]++;
                        n++;
                    }
                }
                int want = Math.round(n * 0.8f), seen = 0, bin = 0;
                while (bin < 31 && (seen += hist[bin]) < want) bin++;
                p80[a] = (bin + 0.5f) / 32f;
            }
            return new float[] {p80[0], Math.max(p80[1], p80[2])};
        } catch (RuntimeException e) {
            return null;
        } finally {
            if (sw != null && sw != b) sw.recycle();
        }
    }

    /**
     * Decodes at screen size: covering it for screen-shaped pictures, fitting it for letterboxed ones; never larger
     * than the picture itself. A hardware bitmap where the platform can, so it is not held twice. Null on failure.
     */
    static Picture decode(File file, int screenW, int screenH) {
        return decode(file, screenW, screenH, false);
    }

    /** {@code cover}: never letterboxed; always decoded just big enough to cover the screen (gallery_fit "cover"). */
    static Picture decode(File file, int screenW, int screenH, boolean cover) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                final boolean[] lb = new boolean[1];
                Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (decoder, info, source) -> {
                    int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                    lb[0] = !cover && letterbox(w, h, screenW, screenH);
                    float fill = Math.max(screenW / (float) w, screenH / (float) h);
                    float fit = Math.min(screenW / (float) w, screenH / (float) h);
                    float scale = Math.min(1f, lb[0] ? fit : fill);
                    decoder.setTargetSize(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)));
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_HARDWARE);
                    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                });
                return new Picture(b, lb[0], file);
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            boolean lb = !cover && letterbox(o.outWidth, o.outHeight, screenW, screenH);
            o.inJustDecodeBounds = false;
            o.inSampleSize = lb
                    ? fitSample(o.outWidth, o.outHeight, screenW, screenH)
                    : WallpaperSize.sampleSize(o.outWidth, o.outHeight, screenW, screenH);
            if (!WallpaperSize.accepted(o.outWidth / o.inSampleSize, o.outHeight / o.inSampleSize)) return null;
            Bitmap b = BitmapFactory.decodeFile(file.getPath(), o);
            return b == null ? null : new Picture(b, lb, file);
        } catch (Exception | OutOfMemoryError e) {
            android.util.Log.w("Viewport", "gallery: cannot decode " + file.getName() + ": " + e);
            return null;
        }
    }

    private static int fitSample(int w, int h, int screenW, int screenH) {
        int s = 1;
        while (w / (s * 2) >= screenW || h / (s * 2) >= screenH) s *= 2;
        return s;
    }

    /** A shuffled round of every picture before any repeats; a new round never starts with the last one shown. */
    static final class Bag<T> {
        private final List<T> all;
        private final Random random;
        private final List<T> round = new ArrayList<>();
        private T last;

        Bag(List<T> all, Random random) {
            this.all = new ArrayList<>(all);
            this.random = random;
        }
        /** The next picture, never {@code exclude} unless it is the only one. Null when there are none. */
        T next(T exclude) {
            if (all.isEmpty()) return null;
            if (all.size() == 1) return last = all.get(0);
            for (int tries = 0; tries < 2; tries++) {
                if (round.isEmpty()) {
                    round.addAll(all);
                    Collections.shuffle(round, random);
                    if (round.get(0).equals(last)) Collections.swap(round, 0, round.size() - 1);
                }
                for (int i = 0; i < round.size(); i++) {
                    T t = round.get(i);
                    if (!t.equals(exclude)) {
                        round.remove(i);
                        return last = t;
                    }
                }
                round.clear();
            }
            return last = all.get(0);
        }
    }
}
