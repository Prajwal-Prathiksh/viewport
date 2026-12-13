package com.viewport.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Ambient Home's pictures: the gallery in a shuffled order, decoded one at a time on a single worker around the
 * picture in view. Each decode also bakes everything Home draws from that picture (the scrims, the glass sheets
 * behind the dock and the two pills, the gallery's backdrop and the clock's hue), so a picture change costs the main
 * thread no image work. Full-size prints are kept only within {@link #KEEP} of the cursor (about 10 MB each with
 * its half-size copy, held as hardware bitmaps); previews stay cached longer for the gallery's side prints. Main thread only, apart from
 * {@link #decode}.
 */
final class PictureRoll {
    /** Design canvas: Home draws at 1920×1080 and the TV scales nothing below that. */
    static final int W = 1920, H = 1080;
    /** Dock glass and pill rectangles, in design pixels; AmbientHome draws the baked sheets at these places. */
    static final Rect DOCK = new Rect(88, 738, 88 + 1744, 738 + 116),
            WEATHER = new Rect(1416, 78, 1416 + 404, 78 + 82),
            MUSIC = new Rect(1416, 912, 1416 + 404, 912 + 96);

    static final int DOCK_R = 36, WEATHER_R = 37, MUSIC_R = 36;
    /** Full prints kept on each side of the cursor: the next picture and a held key's landing are ready. */
    private static final int KEEP = 2;

    private static final int[] PUMP = {0, 1, -1, 2, -2};
    private static final int PREVIEWS = 48;

    /** One decoded picture and everything baked from it. */
    static final class Print {
        final String name;
        final Bitmap art, medium, preview, dock, weather, music, backdrop;
        final float hue;

        Print(
                String name,
                Bitmap art,
                Bitmap medium,
                Bitmap preview,
                Bitmap dock,
                Bitmap weather,
                Bitmap music,
                Bitmap backdrop,
                float hue) {
            this.name = name;
            this.art = art;
            this.medium = medium;
            this.preview = preview;
            this.dock = dock;
            this.weather = weather;
            this.music = music;
            this.backdrop = backdrop;
            this.hue = hue;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService decoder = Executors.newSingleThreadExecutor(r -> {
        // Background priority: a decode takes about 300 ms of one core and must not take frames from the
        // UI and render threads during a crossfade.
        return new Thread(
                () -> {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                    r.run();
                },
                "home-pictures");
    });
    private final List<File> order = new ArrayList<>();
    private final Map<String, GalleryImages.Caption> captions;
    private final Map<Integer, Print> ready = new HashMap<>();
    private final LinkedHashMap<Integer, Bitmap> previews = new LinkedHashMap<>(16, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, Bitmap> eldest) {
            return size() > PREVIEWS;
        }
    };
    private final Runnable refresh;
    private int cursor;
    private boolean busy, closed;

    /**
     * Reads the captions on the calling thread (one small JSON file). {@code pictures} is the gallery after the
     * appearance's tone filter. {@code refresh} runs on the main thread after each decode lands. {@code first} is
     * the picture to start from, usually the one Home showed last; it goes to the head of the shuffled order when
     * present.
     */
    PictureRoll(Context ctx, List<File> pictures, String first, Runnable refresh) {
        this.refresh = refresh;
        order.addAll(pictures);
        Collections.shuffle(order);
        if (first != null) {
            for (int i = 0; i < order.size(); i++) {
                if (order.get(i).getName().equals(first)) {
                    order.add(0, order.remove(i));
                    break;
                }
            }
        }
        captions = GalleryImages.captions(ctx);
    }

    int count() {
        return order.size();
    }

    int at(int index) {
        return order.isEmpty() ? 0 : Math.floorMod(index, order.size());
    }

    Print get(int index) {
        return ready.get(at(index));
    }

    /** The 376×212 preview, from a kept print or the longer preview cache, or null while not decoded. */
    Bitmap preview(int index) {
        Print p = ready.get(at(index));
        return p != null ? p.preview : previews.get(at(index));
    }

    File file(int index) {
        return order.isEmpty() ? null : order.get(at(index));
    }

    /** The caption's title or line ({@code "title"}, {@code "line"}), or "" when gallery.json has none. */
    String caption(int index, String key) {
        File f = file(index);
        GalleryImages.Caption c = f == null ? null : captions.get(f.getName());
        if (c == null) return "";
        return "line".equals(key) ? c.line : c.title;
    }

    /** A held key moves the wanted neighbourhood instead of queueing every picture it passes. */
    void seek(int index) {
        cursor = at(index);
        ready.keySet().removeIf(k -> Math.min(at(k - cursor), at(cursor - k)) > KEEP);
        pump();
    }

    private void pump() {
        if (busy || closed || order.isEmpty()) return;
        for (int d : PUMP) {
            int id = at(cursor + d);
            if (ready.containsKey(id)) continue;
            busy = true;
            File file = order.get(id);
            decoder.execute(() -> {
                Print print = decode(file);
                main.post(() -> {
                    busy = false;
                    if (closed) return;
                    if (print != null) {
                        ready.put(id, print);
                        previews.put(id, print.preview);
                    } else {
                        order.remove(id); // unreadable: drop it; every cached index after it shifts
                        ready.clear();
                        previews.clear();
                    }
                    refresh.run();
                    pump();
                });
            });
            return;
        }
    }

    /** Memory pressure while Home is away: keeps only the print at the cursor; the rest decode again on return. */
    void trim() {
        ready.keySet().removeIf(k -> k != cursor);
        previews.clear();
    }

    /** Stops the worker; a decode in flight finishes into nothing. */
    void close() {
        closed = true;
        decoder.shutdownNow();
        ready.clear();
        previews.clear();
    }

    /**
     * Worker thread. A 1920×1080 cover crop with the bottom scrim (for the caption and dock) and the top veil (for
     * the clock and date) baked in. BitmapFactory decodes AVIF from Android 12; the TV's decoder rejects odd sizes,
     * which the gallery's build step already avoids.
     */
    private static Print decode(File file) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inMutable = true;
        Bitmap b;
        try {
            b = BitmapFactory.decodeFile(file.getPath(), o);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
        if (b == null) return null;
        if (b.getWidth() != W || b.getHeight() != H) {
            float scale = Math.max((float) W / b.getWidth(), (float) H / b.getHeight());
            float w = scale * b.getWidth(), h = scale * b.getHeight();
            float dx = (W - w) / 2, dy = (H - h) / 2;
            Bitmap frame = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            new Canvas(frame)
                    .drawBitmap(b, null, new RectF(dx, dy, dx + w, dy + h), new Paint(Paint.FILTER_BITMAP_FLAG));
            b.recycle();
            b = frame;
        }
        Bitmap preview = Bitmap.createScaledBitmap(b, 376, 212, true);
        Bitmap soft = Bitmap.createScaledBitmap(b, 32, 18, true);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 550, 0, H, 0x0005141f, 0xca06131f, Shader.TileMode.CLAMP));
        c.drawRect(0, 550, W, H, p);
        p.setShader(new LinearGradient(0, 0, 0, 520, 0x9909141f, 0x0009141f, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, 520, p);
        // Hardware copies live in graphics memory and need no upload on their first frame. The half-size one is
        // for the gallery's prints, which are at most 940 px wide once it has opened.
        Bitmap medium = hardware(Bitmap.createScaledBitmap(b, W / 2, H / 2, true));
        Bitmap art = hardware(b);
        Print print = new Print(
                file.getName(),
                art,
                medium,
                preview,
                sheet(soft, DOCK, DOCK_R, 0x8e121a25),
                sheet(soft, WEATHER, WEATHER_R, 0x7312212b),
                sheet(soft, MUSIC, MUSIC_R, 0x85121a25),
                backdrop(soft),
                pigment(preview));
        soft.recycle();
        // Uploads to the GPU start now, on the render thread, so the dock's first frame over this picture
        // doesn't wait for them.
        print.preview.prepareToDraw();
        print.dock.prepareToDraw();
        print.weather.prepareToDraw();
        print.music.prepareToDraw();
        print.backdrop.prepareToDraw();
        return print;
    }

    /** A hardware copy of {@code b}, recycling {@code b}; {@code b} itself when the copy fails. */
    private static Bitmap hardware(Bitmap b) {
        Bitmap hw = b.copy(Bitmap.Config.HARDWARE, false);
        if (hw == null) return b;
        b.recycle();
        return hw;
    }

    /**
     * A glass sheet for one rectangle: the softened picture under it (its own part of the picture, so the dock is
     * tinted by what is behind it), a tint, a faint top-lit gradient and a hairline rim. Baked once per picture so
     * focus changes never blur anything.
     */
    static Bitmap sheet(Bitmap soft, Rect r, float radius, int tint) {
        Bitmap b = Bitmap.createBitmap(r.width(), r.height(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.translate(-r.left, -r.top);
        float x = r.left + 1, y = r.top + 1, w = r.width() - 2, h = r.height() - 2;
        Path clip = new Path();
        clip.addRoundRect(x, y, x + w, y + h, radius, radius, Path.Direction.CW);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        c.save();
        c.clipPath(clip);
        c.drawBitmap(soft, null, new RectF(0, 0, W, H), p);
        c.drawColor(tint);
        p.setShader(new LinearGradient(x, y, x, y + h, 0x20ffffff, 0x04ffffff, Shader.TileMode.CLAMP));
        c.drawRoundRect(x, y, x + w, y + h, radius, radius, p);
        p.setShader(new LinearGradient(x, y, x, y + 5, 0x57ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
        c.drawRoundRect(x, y, x + w, y + 5, radius, radius, p);
        c.restore();
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(0x51ffffff);
        c.drawRoundRect(x, y, x + w, y + h, radius, radius, p);
        return b;
    }

    /** The gallery's backdrop: the picture's own colours, darkened enough for white type. */
    private static Bitmap backdrop(Bitmap soft) {
        Bitmap b = Bitmap.createBitmap(384, 216, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(soft, null, new Rect(0, 0, 384, 216), p);
        c.drawColor(0x91091119);
        p.setShader(new LinearGradient(0, 50, 0, 216, 0x05061119, 0xf0060b10, Shader.TileMode.CLAMP));
        c.drawRect(0, 50, 384, 216, p);
        return b;
    }

    /**
     * The clock's hue: the most luminous pigment in the picture, voting by squared chroma so a small vivid patch
     * outweighs a large dull one. Nearly grey pictures fall back to a sky blue (204°).
     */
    static float pigment(Bitmap preview) {
        float[] votes = new float[36], hsv = new float[3];
        for (int y = 9; y < preview.getHeight() - 6; y += 9) {
            for (int x = 9; x < preview.getWidth() - 6; x += 9) {
                Color.colorToHSV(preview.getPixel(x, y), hsv);
                float chroma = hsv[1] * hsv[2];
                votes[(int) (hsv[0] / 10) % 36] += chroma * chroma;
            }
        }
        int best = 0;
        for (int i = 1; i < 36; i++) if (votes[i] > votes[best]) best = i;
        return votes[best] < .2f ? 204 : best * 10 + 5;
    }
}
