package com.viewport.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Displays and rotates a theme's local wallpaper images while Home is visible. */
final class WallpaperPlayer {
    private final FrameLayout root;
    private final ImageView image;
    private final int backgroundColor;
    private final List<File> files;
    private final long interval;
    private final String order;
    private final SharedPreferences preferences;
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final int width;
    /** config wallpaper_true_color: ARGB_8888 instead of RGB_565. */
    private final Bitmap.Config bitmapConfig;
    private final int height;
    /** wallpaper_dim as an ARGB black, painted into each picture once instead of a full-screen shade view. */
    private final int dimColor;
    /** The picture on screen, released once the next one has been drawn. */
    private Bitmap current;
    private boolean active;
    private boolean closed;
    private boolean loading;
    private String displayed = "";
    /** wallpaper_captions: the shown picture's name from wallpapers/captions.txt; null when off or there are none. */
    private final TextView caption;
    private final Map<String, String> names;
    /** The grid is scrolled away from the dock, so the caption is faded out (scrolledAway). */
    private boolean captionAway;
    /** wallpaper_moods: the collection's groups by time of day; empty rotates through all of it. */
    private final Map<String, Set<String>> moods;
    /** config.xml latitude and longitude for the sun's times, and today's {sunrise, sunset} once worked out. */
    private final String latitude, longitude;
    private LocalDate sunDay;
    private int[] sun;

    /** wallpaper_blur in screen px (0 = sharp), and the dim applied as a live effect with it. */
    private final float blur;
    private final float effectDim;
    /** The blur is the view's live effect (Android 12+), not baked into the picture (wallpaper_blur_baked). */
    private final boolean live;
    /** gallery_mode: a gallery picture Home took as its wallpaper (not in the collection), and whether it is letterboxed. */
    private File adopted;
    private boolean adoptedLetterbox;

    private float bias = -1f;

    /** Home's wallpaper scale with a blur: the gallery settles it from here to 1.00. */
    static final float BLUR_SCALE = 1.04f;

    WallpaperPlayer(Context context, FrameLayout root, Config config) {
        this(context, root, config, 0);
    }

    WallpaperPlayer(Context context, FrameLayout root, Config config, int blurPx) {
        this(context, root, config, blurPx, false);
    }

    /**
     * @param blurPx wallpaper_blur, in px at 1080p
     * @param baked  wallpaper_blur_baked: blur (and dim) the picture once when it is decoded, also where Android could
     *               blur it live: the live blur re-blurs the whole screen on the GPU on every frame anything moves.
     */
    WallpaperPlayer(Context context, FrameLayout root, Config config, int blurPx, boolean baked) {
        this.root = root;
        blur = blurPx * context.getResources().getDisplayMetrics().heightPixels / 1080f;
        live = Fx.live() && !(baked && blur > 0);
        effectDim = blur > 0 && live ? config.wallpaperDim / 100f : 0f;
        backgroundColor = config.backgroundColor;
        files = new ArrayList<>(config.wallpapers);
        interval = config.wallpaperRotationMinutes * 60_000L;
        bitmapConfig = config.wallpaperTrueColor ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        // The dim is painted into the picture (decode), so no full-screen shade layer is drawn on every frame.
        // Baked: the blur's dim goes into the picture too, so Night's colour filter on the view has nothing to replace.
        dimColor = config.wallpaperDim > 0 && (blurPx <= 0 || !live) ? (config.wallpaperDim * 255 / 100) << 24 : 0;
        order = config.wallpaperOrder;
        preferences = context.getSharedPreferences("wallpaper_rotation", Context.MODE_PRIVATE);
        moods = config.wallpaperMoods;
        latitude = moods.isEmpty() ? "" : context.getString(R.string.latitude);
        longitude = moods.isEmpty() ? "" : context.getString(R.string.longitude);
        // Playback state belongs to one collection. Changing the collection starts from its first
        // picture instead of resuming a filename that belonged to the previous one.
        String collection = collectionKey(files);
        if (!collection.equals(preferences.getString("collection", ""))) {
            preferences.edit().putString("collection", collection)
                    .remove("image").remove("changed").apply();
        }
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        width = metrics.widthPixels;
        height = metrics.heightPixels;
        image = new CoverImageView(context);   // CENTER_CROP until coverBias()
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        image.setTag(R.id.look_skip, Boolean.TRUE);   // appearance dims it with setNightDim
        if (blur > 0) {
            image.setScaleX(BLUR_SCALE);
            image.setScaleY(BLUR_SCALE);
            if (live) Fx.set(image, blur, effectDim);
        }
        names = config.wallpaperCaptions && config.wallpaperEnabled && !files.isEmpty()
                ? WallpaperCaptions.read(files.get(0).getParentFile()) : Collections.emptyMap();
        caption = names.isEmpty() ? null : makeCaption(context, root);
        if (config.wallpaperEnabled && !files.isEmpty()) {
            root.addView(image, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            showFirst();
        }
    }

    /**
     * The picture Home opens with is decoded right here, on the main thread, as the single wallpaper always was:
     * Home's first frame already has it instead of drawing the plain colour and the picture popping in later.
     * Only the later changes of a rotation decode in the background.
     */
    private void showFirst() {
        String previous = preferences.getString("image", "");
        List<File> playable = playable();
        File first = WallpaperRotation.find(playable, previous);
        if (first == null) first = adoptedFile(previous);
        if (first == null) first = WallpaperRotation.pick(playable, previous, order, random);
        while (first != null) {
            Bitmap bitmap = decode(first);
            if (bitmap != null) {
                show(bitmap);
                // The picture covers the whole screen: the root's plain colour under it is overdraw.
                root.setBackground(null);
                displayed = first.getName();
                shown(first);
                showCaption(false);
                if (!displayed.equals(previous)) {
                    preferences.edit().putString("image", displayed)
                            .putLong("changed", System.currentTimeMillis()).apply();
                }
                return;
            }
            files.remove(first);   // unreadable or over 4K: try another, or keep the plain colour
            playable = playable();
            first = WallpaperRotation.pick(playable, previous, order, random);
        }
    }

    void start() {
        active = true;
        update();
    }

    void stop() {
        active = false;
    }

    /** Drops the wallpaper texture when Home is hidden and Android asks the process to free memory. */
    void releaseForMemoryPressure() {
        if (current == null) return;
        image.setImageDrawable(null);
        // The renderer may still have a queued frame that references this hardware bitmap. Drop our references and
        // let Android reclaim its native buffer after rendering releases it instead of recycling it mid-frame.
        current = null;
        displayed = "";
        root.setBackgroundColor(backgroundColor);
    }

    /** The pictures the rotation picks from now: wallpaper_moods' group for the time of day, or the whole collection. */
    private List<File> playable() {
        if (nightPool != null && !nightPool.isEmpty()) return nightPool;
        if (moods.isEmpty()) return files;
        LocalDateTime now = LocalDateTime.now();
        if (!now.toLocalDate().equals(sunDay)) {
            sunDay = now.toLocalDate();
            sun = WallpaperMood.sun(sunDay, latitude, longitude, ZoneId.systemDefault());
        }
        return WallpaperMood.select(files, moods, WallpaperMood.timeOfDay(now.getHour() * 60 + now.getMinute(), sun[0], sun[1]));
    }

    /** appearance Night: the rotation picks from these dark pictures (null: the collection again). */
    private List<File> nightPool;
    /** The next picture crossfades in (an appearance switch while Home is on screen), instead of replacing at once. */
    private boolean fadeNext;
    /** Night's pool just left (Day again): a dark picture still on Home gives way to a day one at the next update. */
    private List<File> leftNight;
    private int nightTint;

    /** A new pool replaces a picture outside it at the next update, crossfading when {@code fade}. */
    void setNightPool(List<File> pool, boolean fade) {
        if (nightPool != null && !nightPool.isEmpty() && pool == null) leftNight = nightPool;
        if (pool != null) leftNight = null;
        nightPool = pool;
        fadeNext = fade;
    }

    /** appearance: Night's extra dim, 0 to 1, a warm black over the picture's own pixels (no extra layer). */
    void setNightDim(float dim) {
        int a = Math.round(255 * Math.max(0f, Math.min(1f, dim)));
        int tint = a == 0 ? 0 : (a << 24) | 0x0A0604;
        if (tint == nightTint) return;
        nightTint = tint;
        if (tint == 0) image.clearColorFilter();
        else image.setColorFilter(tint, android.graphics.PorterDuff.Mode.SRC_ATOP);
        if (onPicture != null) onPicture.run();
    }

    void close() {
        active = false;
        closed = true;
        decoder.shutdownNow();
        if (prepared != null && prepared != current) prepared.recycle();
        prepared = null;
        preparedFile = null;
    }

    void update() {
        if (!active || closed || loading || files.isEmpty()) return;
        String previous = preferences.getString("image", "");
        // A picture outside the time of day's group (the group changed) is replaced at once, not after the interval.
        List<File> playable = playable();
        File selected = WallpaperRotation.find(playable, previous);
        // A picture kept from the gallery is not in the collection: it stays until the interval is up, except when
        // Night needs a dark picture and it is not one of them (Home follows a switch to Night at once).
        if (selected == null && adopted != null && adopted.getName().equals(previous)
                && (nightPool == null || nightPool.isEmpty() || WallpaperRotation.find(nightPool, previous) != null)) {
            selected = adopted;
        }
        if (leftNight != null) {
            // Back to Day: a dark picture kept from Night gives way at once to one of the others.
            if (selected != null && WallpaperRotation.find(leftNight, selected.getName()) != null) {
                List<File> day = new ArrayList<>(playable);
                List<File> dark = leftNight;
                day.removeIf(f -> WallpaperRotation.find(dark, f.getName()) != null);
                if (!day.isEmpty()) {
                    playable = day;
                    selected = null;
                }
            }
            leftNight = null;
        }
        long changed = preferences.getLong("changed", 0);
        if (selected == null || WallpaperRotation.due(changed, System.currentTimeMillis(), interval)) {
            selected = WallpaperRotation.pick(playable, previous, order, random);
        }
        if (selected == null || selected.getName().equals(displayed)) return;
        File next = selected;
        loading = true;
        decoder.execute(() -> {
            Bitmap bitmap = decode(next);
            root.post(() -> {
                loading = false;
                if (closed || !active) {
                    if (bitmap != null) bitmap.recycle();
                    return;
                }
                if (bitmap == null) {
                    files.remove(next);
                    Log.w("Viewport.Wallpaper", "Skipping unreadable image: " + next.getName());
                    update();
                    return;
                }
                show(bitmap);
                displayed = next.getName();
                shown(next);
                showCaption(true);
                if (!displayed.equals(previous) || changed == 0) {
                    preferences.edit().putString("image", displayed)
                            .putLong("changed", System.currentTimeMillis()).apply();
                }
            });
        });
    }

    /**
     * Small light text under the top-right buttons, above everything else and never focusable. It sits a gap
     * below the buttons' row rather than flush against it; the offset is fixed, so a taller top bar (font scale,
     * an extra date line) eats into that gap — and it has to stay clear of the clock block and of the tiles.
     */
    private static TextView makeCaption(Context context, FrameLayout root) {
        float dp = context.getResources().getDisplayMetrics().density;
        TextView text = new TextView(context);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        text.setTextColor(0xD9FFFFFF);
        text.setShadowLayer(6 * dp, 0, dp, 0xCC000000);
        // Room for the shadow (6 dp of blur, 1 dp down) inside the view: Home's root, and the layer a fade draws
        // through, cut everything at the view's edges, which left a hard-edged dark box around the text. The
        // margins below take the padding back, so the text stays where it was.
        int pad = Math.round(8 * dp);
        text.setPadding(pad, pad, pad, pad);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setMaxWidth(Math.round(520 * dp) + 2 * pad);
        text.setFocusable(false);
        text.setAlpha(0f);
        try {
            text.setTypeface(UiFont.get(context, R.string.font_regular));
        } catch (Exception ignored) {
            // the system font is fine
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        params.topMargin = Math.round(137 * dp) - pad;
        params.setMarginEnd(Math.round(62 * dp) - pad);
        // In a holder of its own, so scrolling can fade it (scrolledAway) without fighting the picture-change fade.
        FrameLayout holder = new FrameLayout(context);
        holder.addView(text, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(holder, params);
        return text;
    }

    /**
     * Home scrolled away from the dock (true) or back to it (false). The caption sits on the screen, not in the
     * grid, so rows scrolled up under it would put the text over the tiles: it fades out while the grid is scrolled.
     */
    void scrolledAway(boolean away) {
        if (caption == null || away == captionAway) return;
        captionAway = away;
        View holder = (View) caption.getParent();
        holder.animate().cancel();
        holder.animate().alpha(away ? 0f : 1f).setDuration(away ? 150 : 300).start();
    }

    /** The displayed picture's name, faded across a change; a picture without a name hides the caption. */
    private void showCaption(boolean fade) {
        if (caption == null) return;
        String name = names.get(displayed);
        caption.animate().cancel();
        if (name == null) {
            caption.setAlpha(0f);
            return;
        }
        caption.setContentDescription(name);
        if (!fade || caption.getAlpha() == 0f) {
            caption.setText(name);
            caption.setAlpha(1f);
            return;
        }
        caption.animate().alpha(0f).setDuration(250).withEndAction(() -> {
            caption.setText(name);
            caption.animate().alpha(1f).setDuration(350).start();
        }).start();
    }

    // ---- for the gallery (GalleryMode) ----

    ImageView view() {
        return image;
    }

    /** The picture on screen; with a software blur (Android 11 and older) it is the small blurred copy. */
    Bitmap bitmap() {
        return current;
    }

    /** True when {@link #bitmap()} is the sharp picture, blurred only by the view's effect. */
    boolean bitmapIsSharp() {
        return blur <= 0 || live;
    }

    File displayedFile() {
        if (adopted != null && adopted.getName().equals(displayed)) return adopted;
        return WallpaperRotation.find(files, displayed);
    }

    boolean displayedLetterbox() {
        return adopted != null && adopted.getName().equals(displayed) && adoptedLetterbox;
    }

    /** The gallery picture kept from the last gallery (preference "adopted"), when it is still the one to show. */
    private File adoptedFile(String name) {
        String path = preferences.getString("adopted", null);
        if (path == null || name == null || name.isEmpty()) return null;
        File f = new File(path);
        if (!f.getName().equals(name) || !f.isFile()) return null;
        adopted = f;
        return f;
    }

    /**
     * gallery_mode: Home takes the picture the gallery closed on. With a live blur the gallery's own bitmap is shown
     * as is (CENTER_CROP covers the screen even for a letterboxed picture, and the blur makes that its fill); otherwise
     * the file is decoded the usual way, with the dim or software blur baked in. The rotation carries on from it.
     */
    /** gallery_fit "cover": Home crops its picture as the gallery did, so the one it closes on stays put. */
    void coverBias(float biasY) {
        bias = biasY;
        ((CoverImageView) image).setBias(biasY);
    }

    /** wallpaper_blur_baked: Home's blurred copy of the gallery's picture, made ahead (prepare), and its file. */
    private Bitmap prepared;
    private File preparedFile;

    /**
     * wallpaper_blur_baked: makes Home's blurred copy of the picture the gallery shows now, at background priority,
     * so closing the gallery hands it over at once instead of decoding during the close's animation.
     */
    void prepare(File file) {
        if (closed || live || blur <= 0 || file == null || file.equals(preparedFile)) return;
        preparedFile = file;
        BACKDROP.execute(() -> {
            Bitmap b = decode(file);
            root.post(() -> {
                if (closed || !file.equals(preparedFile)) {
                    if (b != null && b != current) b.recycle();
                    return;
                }
                if (prepared != null && prepared != current) prepared.recycle();
                prepared = b;
            });
        });
    }

    void adopt(File file, Bitmap bitmap, boolean letterbox) {
        if (closed || file == null) return;
        adopted = WallpaperRotation.find(files, file.getName()) == null ? file : null;
        adoptedLetterbox = letterbox;
        displayed = file.getName();
        shown(file);
        preferences.edit().putString("image", displayed).putLong("changed", System.currentTimeMillis())
                .putString("adopted", adopted == null ? null : adopted.getPath()).apply();
        if (bitmap != null && blur > 0 && live) {
            if (bitmap != current) show(bitmap);
            return;
        }
        if (prepared != null && file.equals(preparedFile) && !prepared.isRecycled()) {
            Bitmap b = prepared;
            prepared = null;
            preparedFile = null;
            if (b != current) show(b);
            return;
        }
        loading = true;
        decoder.execute(() -> {
            Bitmap b = decode(file);
            root.post(() -> {
                loading = false;
                if (closed || b == null) return;
                show(b);
            });
        });
    }

    float blur() {
        return blur;
    }

    float effectDim() {
        return effectDim;
    }

    // ---- liquid_glass_adaptive: what is behind the glass ------------------------------------------------------------

    /** The thumbnail of the picture on screen (GlassBackdrop), made once per picture while someone listens. */
    private GlassBackdrop backdrop;
    private Runnable onBackdrop;
    private File shownFile;

    /** liquid_glass_adaptive: {@code r} runs on the main thread each time a new picture's thumbnail is ready. */
    // ---- liquid_glass_refraction ----

    private Runnable onPicture;
    private final android.graphics.Matrix toRoot = new android.graphics.Matrix();

    /** Run on the main thread when the picture on screen or Night's tint over it changes, before anything is recycled. */
    void setOnPicture(Runnable r) {
        onPicture = r;
    }

    /** Night's tint over the picture (ARGB, alpha = strength), 0 by day. */
    int nightTint() {
        return nightTint;
    }

    /**
     * The picture on screen as a shader in root coordinates, exactly as drawn (its crop and Home's zoom), for the glass
     * to read behind itself; null while there is none or the blur is the view's live effect (then the bitmap is
     * sharp, unlike the screen). A new shader per call: callers ask again after setOnPicture's runnable.
     */
    /**
     * The glass's frost, in px at 1080p, on top of the wallpaper's own blur: the glass reads a far softer copy of the
     * picture than Home shows, so it looks frosted over a picture that stays nearly in focus, as iOS's glass does.
     */
    private static final float FROST_PX = 44f;
    /** Each decoded picture's frost (a ~1/8 size, more blurred copy); weak keys, so it goes with its picture. */
    private static final java.util.Map<Bitmap, Bitmap> FROSTS = new java.util.WeakHashMap<>();

    private float scaleToScreen() {
        return image.getResources().getDisplayMetrics().heightPixels / 1080f;
    }

    android.graphics.Shader backdropShader() {
        if (current == null || current.isRecycled() || live && blur > 0 || image.getWidth() == 0) return null;
        Bitmap frost;
        synchronized (FROSTS) {
            frost = FROSTS.get(current);
        }
        Bitmap read = frost != null ? frost : current;
        toRoot.set(image.getImageMatrix());
        // The frost is a small copy of the picture on screen: stretched to its size, it lands exactly over it.
        toRoot.preScale(current.getWidth() / (float) read.getWidth(), current.getHeight() / (float) read.getHeight());
        float px = image.getPivotX(), py = image.getPivotY();
        toRoot.postTranslate(-px, -py);
        toRoot.postScale(image.getScaleX(), image.getScaleY());
        toRoot.postTranslate(px + image.getLeft() + image.getTranslationX(), py + image.getTop() + image.getTranslationY());
        android.graphics.BitmapShader s = new android.graphics.BitmapShader(read,
                android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
        s.setLocalMatrix(toRoot);
        // The picture is a small blurred copy stretched over the screen: sampled without filtering it would be blocks.
        if (android.os.Build.VERSION.SDK_INT >= 33) s.setFilterMode(android.graphics.BitmapShader.FILTER_MODE_LINEAR);
        return s;
    }

    /** The thumbnail of the picture on screen, or null until it is made (or while nobody listens). */
    GlassBackdrop backdrop() {
        return backdrop;
    }

    void setOnBackdrop(Runnable r) {
        onBackdrop = r;
        if (r != null && shownFile != null) sampleBackdrop(shownFile);
    }

    /** Remembers the picture now on screen and, while the glass listens, reads its thumbnail off the main thread. */
    private void shown(File file) {
        shownFile = file;
        if (onBackdrop != null) sampleBackdrop(file);
    }

    /** The glass's thumbnails decode here, at background priority: Home's animations always get the CPU first. */
    static final ExecutorService BACKDROP = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            r.run();
        }, "glass-backdrop");
        t.setDaemon(true);
        return t;
    });

    private void sampleBackdrop(File file) {
        if (closed || file == null) return;
        GlassBackdrop known = GlassBackdrop.cached(file);
        if (known != null) {
            backdrop = known;
            if (onBackdrop != null) root.post(onBackdrop);
            return;
        }
        BACKDROP.execute(() -> {
            GlassBackdrop b = GlassBackdrop.of(file);
            root.post(() -> {
                if (closed || file != shownFile) return;
                backdrop = b;
                if (onBackdrop != null) onBackdrop.run();
            });
        });
    }

    private final float[] pts = new float[4];
    private final android.graphics.Matrix inverse = new android.graphics.Matrix();

    /**
     * The colour behind a rectangle of the screen (Home's root covers it), as it is seen: the picture's average
     * there, under the wallpaper's own dims and Night's tint; -1 when there is no picture or no thumbnail yet.
     */
    int behind(float l, float t, float r, float b) {
        android.graphics.drawable.Drawable d = image.getDrawable();
        if (backdrop == null || d == null || d.getIntrinsicWidth() <= 0 || image.getWidth() == 0) return -1;
        // Screen to the image view's own coordinates: it fills the root, scaled about its pivot while blurred.
        float px = image.getPivotX(), py = image.getPivotY(), sx = image.getScaleX(), sy = image.getScaleY();
        pts[0] = px + (l - image.getLeft() - px) / sx;
        pts[1] = py + (t - image.getTop() - py) / sy;
        pts[2] = px + (r - image.getLeft() - px) / sx;
        pts[3] = py + (b - image.getTop() - py) / sy;
        if (!image.getImageMatrix().invert(inverse)) return -1;
        inverse.mapPoints(pts);
        float dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        int c = backdrop.average(pts[0] / dw, pts[1] / dh, pts[2] / dw, pts[3] / dh);
        if (c == -1) return -1;
        if (dimColor != 0) c = Look.mix(c, 0xFF000000, (dimColor >>> 24) / 255f);
        if (effectDim > 0f) c = Look.mix(c, 0xFF000000, effectDim);
        if (nightTint != 0) c = Look.mix(c, 0xFF000000 | nightTint, (nightTint >>> 24) / 255f);
        return c;
    }

    /** Names plus sizes: enough to notice a different collection without hashing every image. */
    private static String collectionKey(List<File> images) {
        StringBuilder key = new StringBuilder();
        for (File file : images) key.append(file.getName()).append(':').append(file.length()).append(';');
        return key.toString();
    }

    /** Puts a picture on screen and releases the previous one after a frame has drawn the new one. */
    private void show(Bitmap bitmap) {
        Bitmap old = current;
        current = bitmap;
        // Before the old picture can be recycled: a glass still reading it would fail its next draw.
        if (onPicture != null) onPicture.run();
        // The wallpaper covers the whole root; avoid drawing the fallback colour under it.
        root.setBackground(null);
        boolean fade = fadeNext && old != null && old != bitmap && !old.isRecycled() && image.isAttachedToWindow();
        fadeNext = false;
        if (fade) {
            // The old picture on a copy of this view, over the new one, fading out: one extra layer for a moment.
            CoverImageView top = new CoverImageView(image.getContext());
            top.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (bias >= 0) top.setBias(bias);
            top.setScaleX(image.getScaleX());
            top.setScaleY(image.getScaleY());
            if (blur > 0 && live) Fx.set(top, blur, effectDim);
            if (nightTint != 0) top.setColorFilter(nightTint, android.graphics.PorterDuff.Mode.SRC_ATOP);
            top.setImageBitmap(old);
            root.addView(top, root.indexOfChild(image) + 1, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            image.setImageBitmap(bitmap);
            top.animate().alpha(0f).setDuration(Look.CROSSFADE_MS).setInterpolator(Fx.EASE).withEndAction(() -> {
                root.removeView(top);
                image.postDelayed(old::recycle, 500);
            }).start();
            return;
        }
        image.setImageBitmap(bitmap);
        if (old != null && old != bitmap) image.postDelayed(old::recycle, 500);
    }

    private Bitmap decode(File file) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), options);
            int width = options.outWidth, height = options.outHeight;
            if (width <= 0 || height <= 0) return null;
            int sample = WallpaperSize.sampleSize(width, height, this.width, this.height);
            if (!WallpaperSize.accepted(width / sample, height / sample)) return null;
            options.inJustDecodeBounds = false;
            options.inSampleSize = sample;
            int[] scale = WallpaperSize.coverScale(width / sample, height / sample, this.width, this.height);
            if (scale != null) {
                options.inScaled = true;
                options.inDensity = scale[0];
                options.inTargetDensity = scale[1];
            }
            options.inPreferredConfig = bitmapConfig;
            // Into sRGB once, here. A photo with an Adobe RGB or Display P3 profile otherwise keeps that colour space
            // and the GPU converts the full-screen picture on every frame: ~90% late frames on a MiTV-MOOQ1 (Mali,
            // Android 10) against 0% for the same picture without the profile.
            options.inPreferredColorSpace = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB);
            options.inMutable = dimColor != 0;
            Bitmap decoded = BitmapFactory.decodeFile(file.getPath(), options);
            if (decoded == null) return null;
            if (dimColor != 0) new Canvas(decoded).drawColor(dimColor);
            Bitmap frost = Fx.softBlur(decoded, Math.max(blur, 1f) + FROST_PX * scaleToScreen());
            if (blur > 0 && !live) {
                Bitmap soft = Fx.softBlur(decoded, blur);
                if (soft != decoded) decoded.recycle();
                decoded = soft;
            }
            // One copy in GPU memory instead of a software bitmap plus its texture; the decode stays off the UI
            // thread for rotations, and Home's return no longer uploads 4-8 MB to the GPU.
            Bitmap gpu = decoded.copy(Bitmap.Config.HARDWARE, false);
            if (gpu == null) gpu = decoded;
            else decoded.recycle();
            synchronized (FROSTS) {
                FROSTS.put(gpu, frost);
            }
            return gpu;
        } catch (Exception | OutOfMemoryError failure) {
            return null;
        }
    }
}
