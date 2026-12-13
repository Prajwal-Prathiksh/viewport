package com.viewport.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import android.view.View;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Home: one picture from the gallery filling the screen, a glass clock tinted by the picture, and a glass dock that
 * a short OK raises. Holding OK pins the date, weather, music pill and caption in their corners until it is held
 * again; the choice is saved, so it holds across the weather, Now playing, the dock and restarts. Left and Right change the picture without showing anything else; the picture also changes by itself
 * every {@code gallery_seconds}. Info or Menu opens the gallery, a carousel of prints in depth where OK sets the
 * picture. Up and Down leave this view (the weather level and the Now playing scene, both run by MainActivity).
 *
 * <p>Everything is drawn on one Canvas in 1920×1080 design pixels, scaled to the view. Text and glass that depend
 * only on the picture or the minute are baked into bitmaps off the frame loop (the picture's sheets by
 * {@link PictureRoll}, the clock once a minute), so a frame is a few bitmap draws and short strings. The view
 * redraws every vsync only while something moves; at rest it wakes for the next minute or the next picture. The
 * music pill's level bars move while a track plays, so a visible pill (pinned, for one) keeps the frames coming.
 * Main thread only.
 */
final class AmbientHome extends View {
    /** What the view asks of its activity. All calls come on the main thread from a key press or a frame. */
    interface Host {
        /** OK on dock app {@code index}. */
        void open(int index);
        /** OK on Inputs; {@code right} and {@code bottom} are where a menu rising from the slot goes, in view pixels. */
        void inputs(int right, int bottom);
        /** OK on Settings, with the same anchor as {@link #inputs}. */
        void settings(int right, int bottom);
        /** OK on More apps. */
        void library();
        /** Up: the weather level. */
        void weather();
        /** Down: the Now playing scene. False when nothing is playing, and Down opens the gallery instead. */
        boolean music();
        /** A picture is now in place, by a key, the gallery or the timer. */
        void shown(String name, boolean automatic);
        /** OK on Atlas or Drift in the screensaver overview, once its card has grown to fill the screen. */
        void scene(int scene);
    }

    static final int HOME = 0, DOCK = 1, GALLERY = 2, SCENES = 3;
    private static final int WHITE = 0xffffffff;
    /** The dock hides when no key has come for this long. */
    private static final long DOCK_IDLE_MS = 6500;
    /** The date, pills and hints stay this long after OK, then fade over {@link #CHROME_FADE_MS}. */
    private static final long CHROME_MS = 9300, CHROME_FADE_MS = 700;
    /** A new picture's caption shows this long, then fades over 550 ms. */
    private static final long CAPTION_MS = 4450;
    /** How long the music pill stays up alone after the track changes, like the caption after a picture change. */
    private static final long TRACK_MS = 4450;
    /**
     * Holding OK on Home pins the date, weather, music pill and caption, or unpins them: at the system's long-press
     * flag on the key repeat, or after this long for a remote that sends none.
     */
    private static final long PIN_HOLD_MS = 600, PIN_FADE_MS = 420;

    private static final String PREFS = "ambient_home", PREF_PINNED = "pinned";
    /**
     * The music pill's long title or artist scrolls once per showing (see {@link Marquee}), title first, then
     * artist; edge fades hide the cut either side.
     */
    private static final float MARQUEE_PX_PER_S = 26, FADE_LEFT = 16, FADE_RIGHT = 28;

    private final float[] scroll = new float[4];

    private final Host host;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();
    private final RectF dest = new RectF();
    private final Typeface[] font = new Typeface[8];
    private final WeatherGlyphs glyphs = new WeatherGlyphs();
    private final Matrix perspective = new Matrix();
    private final float[] bounds = {0, 0, 1, 0, 1, 1, 0, 1}, quad = new float[8];
    private final Bitmap[] tools = new Bitmap[3];
    private final Bitmap clockBase = Bitmap.createBitmap(720, 320, Bitmap.Config.ARGB_8888);
    private final Bitmap clockMask = Bitmap.createBitmap(720, 320, Bitmap.Config.ALPHA_8);
    private Shader clockShader;
    private float clockHue = -1;
    private boolean clockNight;
    private final Bitmap printShade;
    private final Bitmap fallbackDock, fallbackWeather, fallbackMusic;
    private final java.text.SimpleDateFormat dayFormat, dateFormat;
    private Canvas c;

    private PictureRoll roll;
    private List<DockApps.App> apps = java.util.Collections.emptyList();
    private String[] opened = new String[0];
    private DockFocus focus = new DockFocus(3, 0);
    private final String[] toolNames;
    private boolean night, clock24, running;
    private long gallerySeconds = 50;

    private int photo = -1, oldPhoto = -1, wanted, galleryOpenedAt;
    private PictureRoll.Print current, previous;
    private boolean automatic;

    private int target = HOME;
    private float show, gallery, sourceGallery, direction;
    /** The carousel on screen, or closing: the gallery's prints or the screensaver overview's cards. */
    private int stage = GALLERY;
    /** The overview's scenes ({@link Scenes}), the one in the centre, and their cards (null until first shown). */
    private int[] scenes = {Scenes.GALLERY};

    private int sceneAt;
    private final Bitmap[] scenePreviews = new Bitmap[3];
    /** -2 - scene while a scene is opening over Home (its card stays on screen behind it), else -1. */
    private int launching = -1;

    private long motion,
            slide,
            pressed,
            touched,
            revealed,
            captionAt,
            trackAt = Long.MIN_VALUE / 2,
            deadline,
            browseAt,
            last;
    private long minute = -1;
    private String dayText = "", dateText = "", counter = "";
    private boolean holding;

    private Weather.Reading reading;
    private boolean fahrenheit;
    private String trackTitle, trackArtist;
    private boolean playing, artCovered;
    private Bitmap trackArt, trackSource;
    private final Runnable wake = this::invalidate;
    /** Pinned: the four corners stay up instead of fading with the rest of the chrome. Saved, so it outlives Home. */
    private boolean pinned;

    private long pinAt = Long.MIN_VALUE / 2;
    /** When OK went down on Home, or -1; Home waits for the key to come up or be held before it acts. */
    private long okDownAt = -1;

    private boolean okUsed;
    /** When the music pill's scroll timeline starts: a new track, the chrome coming up, or the corners pinned. */
    private long marqueeAt;

    AmbientHome(Context ctx, Host host) {
        super(ctx);
        this.host = host;
        setFocusable(true);
        setFocusableInTouchMode(true);
        setWillNotDraw(false);
        Typeface outfit = ctx.getResources().getFont(R.font.outfit);
        Paint varied = new Paint();
        for (int w = 3; w <= 5; w++) {
            // Paint builds the variable font's instance once; Typeface.create(…, weight) would not move the axis.
            varied.setTypeface(outfit);
            varied.setFontVariationSettings("'wght' " + w * 100);
            font[w] = varied.getTypeface();
        }
        toolNames = new String[] {
            ctx.getString(R.string.inputs), ctx.getString(R.string.home_settings), ctx.getString(R.string.app_library)
        };
        Locale locale = Locale.getDefault();
        dayFormat = new java.text.SimpleDateFormat("EEEE", locale);
        dateFormat = new java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "MMMMd"), locale);
        for (int i = 0; i < 3; i++) {
            tools[i] = toolIcon(i, WHITE);
            tools[i].prepareToDraw();
        }
        printShade = surface(450, 240);
        glow(225, 120, 225, 120, 0x98000000);
        Bitmap soft = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888);
        soft.eraseColor(0xff0d1822);
        fallbackDock = PictureRoll.sheet(soft, PictureRoll.DOCK, PictureRoll.DOCK_R, 0x8e121a25);
        fallbackWeather = PictureRoll.sheet(soft, PictureRoll.WEATHER, PictureRoll.WEATHER_R, 0x7312212b);
        fallbackMusic = PictureRoll.sheet(soft, PictureRoll.MUSIC, PictureRoll.MUSIC_R, 0x85121a25);
        c = null;
        long now = SystemClock.uptimeMillis();
        touched = last = now;
        revealed = now - CHROME_MS - CHROME_FADE_MS;
        pinned = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF_PINNED, false);
    }

    // ---- data from the activity ------------------------------------------------------------------

    /**
     * Takes the pictures; the first one shows as soon as it is decoded. A picture already on screen stays until
     * then and crossfades out, so a Night switch never flashes the empty backdrop.
     */
    void setRoll(PictureRoll roll) {
        this.roll = roll;
        photo = oldPhoto = -1;
        previous = null;
        wanted = 0;
        roll.seek(0);
        counter = "";
        invalidate();
    }

    /** A decode landed: shows the wanted picture if it is the one that arrived. */
    void pictureReady() {
        if (roll == null || roll.count() == 0) return;
        PictureRoll.Print item = roll.get(wanted);
        int at = roll.at(wanted);
        if (item == null || at == photo && current != null) {
            invalidate();
            return;
        }
        int delta = photo < 0 ? 0 : roll.at(at - photo);
        direction = delta == 1 ? 1 : delta == roll.count() - 1 ? -1 : 0;
        browseAt = SystemClock.uptimeMillis();
        previous = current;
        oldPhoto = photo;
        photo = at;
        current = item;
        counter = (photo + 1) + "  /  " + roll.count();
        slide = captionAt = SystemClock.uptimeMillis();
        host.shown(item.name, automatic);
        invalidate();
    }

    void setApps(List<DockApps.App> apps) {
        this.apps = apps;
        int n = apps.size() + 3;
        opened = new String[apps.size()];
        focus = new DockFocus(n, Math.min(focus.selected(), n - 1));
        if (target == DOCK) refreshOpened();
        invalidate();
    }

    void setNight(boolean night) {
        if (this.night == night) return;
        this.night = night;
        invalidate();
    }

    void setClock24(boolean on) {
        clock24 = on;
        minute = -1;
        invalidate();
    }

    void setGallerySeconds(int seconds) {
        gallerySeconds = Math.max(10, seconds);
    }

    /** The weather pill's reading, or null to hide the pill. */
    void setWeather(Weather.Reading r, boolean fahrenheit) {
        reading = r;
        this.fahrenheit = fahrenheit;
        invalidate();
    }

    /**
     * The music pill's track, or a null title for the gallery shortcut it shows otherwise. The art is rounded into
     * a small bitmap here, once per track, so the pill draws it without a clip.
     */
    void setTrack(String title, String artist, Bitmap art, boolean playing) {
        boolean same = title != null && title.equals(trackTitle);
        if (title != null && trackTitle != null && !same) trackChanged();
        if (!same) marqueeAt = SystemClock.uptimeMillis();
        if (title == null || art == null) {
            if (!same) trackArt = null; // a new track's art can arrive after its title
        } else if (!same || art != trackSource) {
            trackArt = rounded(art, 134, 32); // 16 px corners at 67 px: nearer the pill's 36 than a sharp tile
        }
        trackSource = art;
        trackTitle = title;
        trackArtist = artist;
        this.playing = playing;
        invalidate();
    }

    /**
     * Raises the music pill alone for {@link #TRACK_MS}, then lowers it. Called on a skip key, so the pill answers
     * the press at once, and again when the new title arrives, which restarts the hold.
     */
    void trackChanged() {
        trackAt = marqueeAt = SystemClock.uptimeMillis();
        invalidate();
    }

    /** While the Now playing scene's cover sits over the pill's art, the pill draws none. */
    void setArtCovered(boolean covered) {
        artCovered = covered;
        invalidate();
    }

    /** The pill's art in view pixels {cx, cy, size, corner}, where the Now playing scene's cover flies from. */
    float[] artBounds() {
        float s = getWidth() / 1920f;
        float x = PictureRoll.MUSIC.left + 16, y = PictureRoll.MUSIC.top + 14;
        return new float[] {(x + 33.5f) * s, (y + 33.5f) * s, 67 * s, 10 * s};
    }

    /** Automatic pictures run only while Home is in front and nothing covers it. */
    void setRunning(boolean on) {
        if (running == on) return;
        running = on;
        if (on) deadline = SystemClock.uptimeMillis() + gallerySeconds * 1000;
        invalidate();
    }

    /** A popup over the dock keeps it up, and its closing counts as a key. */
    void hold(boolean on) {
        holding = on;
        touched = SystemClock.uptimeMillis();
        invalidate();
    }

    int state() {
        return target;
    }

    /** Straight back to the ambient picture: the Home key, or Home coming back to the front. */
    void reset(boolean animate) {
        if (target == GALLERY) picture(galleryOpenedAt, false);
        go(HOME);
        okDownAt = -1;
        if (!animate) {
            launching = -1;
            show = 0;
            gallery = sourceGallery = 0;
            motion = 0;
            revealed = SystemClock.uptimeMillis() - CHROME_MS - CHROME_FADE_MS;
        }
    }

    /** Opens the screensaver overview, as the 123 key does on Home. */
    /** The remote's 123 key: opens the screensaver overview, or closes it when it is up. */
    void sceneKey() {
        if (target == GALLERY) picture(galleryOpenedAt, false);
        go(target == SCENES ? HOME : SCENES);
    }

    /** Closes the gallery with its own motion (the remote's Home key over it). */
    void closeGallery() {
        if (target == GALLERY) {
            picture(galleryOpenedAt, false);
            go(HOME);
        }
    }

    // ---- keys ------------------------------------------------------------------------------------

    private int heldPage;
    private long repeatTime;

    /** Handles a key down; true when it was Home's. Left and Right repeat while held, at a pace per page. */
    boolean key(KeyEvent e) {
        int code = e.getKeyCode();
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER
                || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
        boolean arrow = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean mine = ok
                || arrow
                || code == KeyEvent.KEYCODE_DPAD_UP
                || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_INFO
                || code == KeyEvent.KEYCODE_MENU
                || code == KeyEvent.KEYCODE_BACK
                || code == Scenes.KEY_123;
        if (!mine) return false;
        if (ok && target == HOME) {
            // OK on Home acts when it comes up (the dock) or once it has been held (the pin), never on the press.
            long now = SystemClock.uptimeMillis();
            if (e.getRepeatCount() == 0) {
                okDownAt = now;
                okUsed = false;
            } else if (okDownAt >= 0 && !okUsed && (e.isLongPress() || now - okDownAt >= PIN_HOLD_MS)) {
                okUsed = true;
                togglePin();
            }
            return true;
        }
        if (e.getRepeatCount() > 0) {
            long now = SystemClock.uptimeMillis();
            if (!arrow && code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN) return true;
            if (target != GALLERY && !arrow || code == Scenes.KEY_123) return true;
            if (heldPage != target || now - repeatTime < (target == DOCK ? 110 : 290)) return true;
        }
        route(code, ok, arrow);
        return true;
    }

    /**
     * Handles a key up; true when it was Home's. A short OK on Home raises the dock. A held OK pins on its key
     * repeat; the check here covers a remote that sends no repeats.
     */
    boolean keyUp(KeyEvent e) {
        int code = e.getKeyCode();
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER
                || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
        if (!ok || okDownAt < 0) return false;
        long held = SystemClock.uptimeMillis() - okDownAt;
        okDownAt = -1;
        if (okUsed || target != HOME) return true;
        if (held >= PIN_HOLD_MS) togglePin();
        else route(code, true, false);
        return true;
    }

    private void togglePin() {
        pinned = !pinned;
        long now = SystemClock.uptimeMillis();
        // Reversing mid-fade starts from where the corners are, not from the end.
        long into = Math.min(PIN_FADE_MS, now - pinAt);
        pinAt = now - (PIN_FADE_MS - into);
        if (pinned) marqueeAt = now;
        getContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_PINNED, pinned)
                .apply();
        invalidate();
    }

    private void route(int code, boolean ok, boolean arrow) {
        heldPage = target;
        long now = repeatTime = SystemClock.uptimeMillis();
        int dir = code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
        if (code == KeyEvent.KEYCODE_BACK) {
            if (target == GALLERY) picture(galleryOpenedAt, false);
            go(HOME);
            return;
        }
        if (code == Scenes.KEY_123) {
            sceneKey();
            return;
        }
        if (target == SCENES) {
            if (arrow && sceneAt + dir >= 0 && sceneAt + dir < scenes.length) {
                sceneAt += dir;
                direction = dir;
                browseAt = now;
            }
            if (ok) {
                int chosen = scenes[sceneAt];
                Scenes.remember(getContext(), chosen);
                // The scene starts now and fades in over the closing card once its first frame is ready, rather
                // than after the card has filled the screen.
                if (chosen != Scenes.GALLERY) {
                    launching = -2 - chosen;
                    host.scene(chosen);
                }
                go(HOME);
            }
            invalidate();
            return;
        }
        if (code == KeyEvent.KEYCODE_INFO || code == KeyEvent.KEYCODE_MENU) {
            go(target == GALLERY ? HOME : GALLERY);
            return;
        }
        if (target == GALLERY) {
            if (arrow || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                int step = arrow ? dir : code == KeyEvent.KEYCODE_DPAD_UP ? -5 : 5;
                picture(wanted + step, false);
            }
            if (ok) {
                captionAt = now;
                go(HOME);
            }
            return;
        }
        if (code == KeyEvent.KEYCODE_DPAD_UP) {
            host.weather();
            return;
        }
        if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (!host.music()) go(GALLERY);
            return;
        }
        touched = now;
        if (target == HOME) {
            if (ok) {
                if (now - revealed > CHROME_MS) marqueeAt = now;
                revealed = now - CHROME_MS < revealed ? now - 240 : now;
                refreshOpened();
                go(DOCK);
            } else {
                deadline = now + gallerySeconds * 1000;
                picture(wanted + dir, false);
            }
            return;
        }
        // DOCK
        if (ok) {
            revealed = now;
            pressed = now;
            int n = apps.size();
            int selected = focus.selected();
            if (selected < n) host.open(selected);
            else {
                float x = 1512 + (selected - n) * 120;
                int right = Math.round((x + 44) * getWidth() / 1920f);
                int bottom = Math.round((PictureRoll.DOCK.top - 14) * getHeight() / 1080f);
                if (selected == n) host.inputs(right, bottom);
                else if (selected == n + 1) host.settings(right, bottom);
                else host.library();
            }
        }
        if (arrow) focus.move(dir, now);
        invalidate();
    }

    private void refreshOpened() {
        Context ctx = getContext();
        for (int i = 0; i < apps.size(); i++) {
            long when = LastOpened.get(ctx, apps.get(i).pkg);
            opened[i] = when == 0 ? "" : ctx.getString(R.string.last_opened, LastOpened.describe(ctx, when));
        }
    }

    private void go(int dest) {
        long now = SystemClock.uptimeMillis();
        if (dest == GALLERY && target != GALLERY) {
            galleryOpenedAt = wanted;
            direction = 0;
            browseAt = 0;
            stage = GALLERY;
        }
        if (dest == SCENES && target != SCENES) {
            scenes = Scenes.available(getContext());
            int last = Scenes.last(getContext());
            sceneAt = 0;
            for (int i = 0; i < scenes.length; i++) if (scenes[i] == last) sceneAt = i;
            // Scenes caches each card and replaces it with the scene's last frame when the scene closes.
            for (int id : scenes) if (id != Scenes.GALLERY) scenePreviews[id] = Scenes.preview(getContext(), id);
            direction = 0;
            browseAt = 0;
            stage = SCENES;
        }
        sourceGallery = gallery;
        motion = touched = now;
        target = dest;
        deadline = now + gallerySeconds * 1000;
        invalidate();
    }

    /** Asks for picture {@code n}; it shows when decoded, at once when it already is. */
    private void picture(int n, boolean timed) {
        if (roll == null || roll.count() == 0) return;
        automatic = timed;
        wanted = roll.at(n);
        roll.seek(wanted);
        pictureReady();
    }

    // ---- drawing helpers -------------------------------------------------------------------------

    private static float clamp(float t) {
        return Math.max(0, Math.min(1, t));
    }

    private static float smooth(float t) {
        t = clamp(t);
        return t * t * (3 - 2 * t);
    }

    private static float ease(float t) {
        t = clamp(t);
        return 1 - (1 - t) * (1 - t) * (1 - t);
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float sin(double t) {
        return (float) Math.sin(t);
    }

    private static int alpha(int color, float v) {
        return (color & 0xffffff) | Math.round(255 * clamp(v)) << 24;
    }

    private void solid(int color) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
    }

    private void rect(float x, float y, float w, float h, float r, int col) {
        solid(col);
        c.drawRoundRect(x, y, x + w, y + h, r, r, p);
    }

    private void dot(float x, float y, float r, int col) {
        solid(col);
        c.drawCircle(x, y, r, p);
    }

    private void stroke(int col, float width) {
        solid(col);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setStrokeCap(Paint.Cap.ROUND);
    }

    private void edge(float x, float y, float w, float h, float r, int col, float width) {
        stroke(col, width);
        c.drawRoundRect(x, y, x + w, y + h, r, r, p);
    }

    private void line(float x, float y, float a, float b, int col, float width) {
        stroke(col, width);
        c.drawLine(x, y, a, b, p);
    }

    private void glow(float x, float y, float rx, float ry, int col) {
        c.save();
        c.translate(x, y);
        c.scale(rx, ry);
        solid(WHITE);
        p.setShader(new RadialGradient(0, 0, 1, col, col & 0xffffff, Shader.TileMode.CLAMP));
        c.drawCircle(0, 0, 1, p);
        c.restore();
        p.setShader(null);
    }

    private void text(String s, float x, float y, float size, int w, int col, boolean center, float spacing) {
        if (s == null || s.isEmpty()) return;
        solid(col);
        p.setTypeface(font[w]);
        p.setTextSize(size);
        p.setLetterSpacing(spacing);
        p.setTextAlign(center ? Paint.Align.CENTER : Paint.Align.LEFT);
        c.drawText(s, x, y, p);
    }

    /** Text shrunk to fit {@code max} pixels. */
    private float width(String s, float size, int w, float spacing) {
        p.setTypeface(font[w]);
        p.setTextSize(size);
        p.setLetterSpacing(spacing);
        return p.measureText(s);
    }

    /**
     * One line of the music pill at time {@code t} into its own scroll (negative: resting at its start). An
     * overflowing line fades out over its last {@link #FADE_RIGHT} px instead of being cut, and over its first
     * {@link #FADE_LEFT} px once it has moved.
     */
    private void marqueeLine(
            String s, float x, float y, float size, int w, float spacing, int col, float end, float over, long t) {
        if (s.isEmpty()) return;
        Marquee.at(t, over, MARQUEE_PX_PER_S, scroll);
        float a = Color.alpha(col) / 255f;
        fadedText(s, x, y, size, w, alpha(col, a * scroll[1]), spacing, scroll[0], end, over);
        if (scroll[3] > 0) fadedText(s, x, y, size, w, alpha(col, a * scroll[3]), spacing, scroll[2], end, over);
    }

    /** Draws a line shifted left by {@code offset}, its colour fading at whichever edge still hides text. */
    private void fadedText(
            String s,
            float x,
            float y,
            float size,
            int w,
            int col,
            float spacing,
            float offset,
            float end,
            float over) {
        if (Color.alpha(col) == 0) return;
        float left = FADE_LEFT * clamp(offset / FADE_LEFT), right = FADE_RIGHT * clamp((over - offset) / FADE_RIGHT);
        // Sub-pixel glyph positions: at a few tenths of a pixel per frame, whole-pixel snapping moves the line in
        // steps.
        p.setSubpixelText(offset > 0);
        if (left <= 0 && right <= 0) {
            text(s, x - offset, y, size, w, col, false, spacing);
            p.setSubpixelText(false);
            return;
        }
        p.setTypeface(font[w]);
        p.setTextSize(size);
        p.setLetterSpacing(spacing);
        p.setTextAlign(Paint.Align.LEFT);
        p.setStyle(Paint.Style.FILL);
        p.setColor(WHITE); // the shader carries the colour; the paint's own alpha would multiply it
        int clear = col & 0x00ffffff;
        p.setShader(new LinearGradient(
                x,
                0,
                end,
                0,
                new int[] {left > 0 ? clear : col, col, col, right > 0 ? clear : col},
                new float[] {0, left / (end - x), 1 - right / (end - x), 1},
                Shader.TileMode.CLAMP));
        c.drawText(s, x - offset, y, p);
        p.setShader(null);
        p.setSubpixelText(false);
    }

    private float fit(String s, float size, int w, float spacing, float max) {
        p.setTypeface(font[w]);
        p.setTextSize(size);
        p.setLetterSpacing(spacing);
        return size * Math.min(1, max / Math.max(1, p.measureText(s)));
    }

    private void blit(Bitmap b, float x, float y, float w, float h, float opacity) {
        if (b == null || opacity <= .002f) return;
        solid(WHITE);
        p.setAlpha(Math.round(255 * clamp(opacity)));
        dest.set(x, y, x + w, y + h);
        c.drawBitmap(b, null, dest, p);
    }

    private Bitmap surface(int width, int height) {
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        c = new Canvas(b);
        return b;
    }

    private static Bitmap rounded(Bitmap src, int side, float radius) {
        Bitmap b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        BitmapShader shader = new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        m.setScale((float) side / src.getWidth(), (float) side / src.getHeight());
        shader.setLocalMatrix(m);
        paint.setShader(shader);
        canvas.drawRoundRect(0, 0, side, side, radius, radius, paint);
        return b;
    }

    /** Line icons for the three utility slots, so they read as actions next to the app brands. */
    private Bitmap toolIcon(int i, int color) {
        Bitmap b = surface(DockApps.LOGO_W, DockApps.LOGO_H);
        c.save();
        c.translate(75, 63);
        c.scale(56 / 40f, 56 / 40f);
        if (i == 0) {
            edge(-17, -14, 36, 28, 5, color, 3);
            solid(WHITE);
            p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            c.drawRect(-21, -8, -11, 8, p);
            p.setXfermode(null);
            line(-24, 0, 6, 0, color, 3);
            line(6, 0, -1, -7, color, 3);
            line(6, 0, -1, 7, color, 3);
        } else if (i == 1) {
            stroke(color, 4);
            c.drawCircle(0, 0, 14, p);
            c.drawCircle(0, 0, 5, p);
            for (int n = 0; n < 8; n++) {
                c.rotate(45);
                line(0, 14, 0, 18, color, 5);
            }
        } else {
            c.restore();
            c.save();
            for (int n = 0; n < 4; n++) rect(51 + n % 2 * 27, 39 + n / 2 * 27, 20, 20, 5, color);
        }
        c.restore();
        return b;
    }

    private void cue(float x, float y, boolean up, float a) {
        float h = up ? -9 : 9;
        line(x - 11, y - h / 2, x, y + h / 2, alpha(WHITE, a), 3.6f);
        line(x, y + h / 2, x + 11, y - h / 2, alpha(WHITE, a), 3.6f);
    }

    private void backGlyph(float x, float y, int fg) {
        line(x, y, x + 30, y, fg, 2.6f);
        line(x, y, x + 10, y - 10, fg, 2.6f);
        line(x, y, x + 10, y + 10, fg, 2.6f);
    }

    // ---- the clock -------------------------------------------------------------------------------

    /**
     * Once a minute: the date strings and the clock's two layers. Nothing here depends on the picture, so a picture
     * change re-renders nothing (the shadow's blur alone costs a frame on the TV's CPU).
     */
    private void updateClock() {
        long now = System.currentTimeMillis();
        if (minute == now / 60000) return;
        minute = now / 60000;
        Date instant = new Date(now);
        dayText = dayFormat.format(instant);
        dateText = dateFormat.format(instant);
        String time = DateFormat.format(clock24 ? "HH:mm" : "h:mm", instant).toString();
        Canvas old = c;
        clockBase.eraseColor(0);
        clockMask.eraseColor(0);
        c = new Canvas(clockBase);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
        p.setTypeface(font[3]);
        p.setTextSize(272);
        p.setLetterSpacing(-.024f);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(Math.min(272, 272 * 690 / Math.max(1, p.measureText(time))));
        // A dark silhouette with a soft shadow, and a white copy shifted up 1.4 px: the lit upper rim. A stroked
        // outline would also light every overlap inside the numerals.
        p.setColor(0xc40c1620);
        p.setShadowLayer(12, 0, 4, 0x99000a18);
        c.drawText(time, 360, 272, p);
        p.clearShadowLayer();
        p.setColor(0xcfffffff);
        c.drawText(time, 360, 269.6f, p);
        c = new Canvas(clockMask);
        p.setColor(WHITE);
        c.drawText(time, 360, 271, p);
        c = old;
    }

    /**
     * The numerals' fill: pearl to the picture's own pigment, brighter and more saturated by night. Drawn through
     * the glyph mask, so a new picture only builds a new gradient.
     */
    private Shader clockFill() {
        float hue = current == null ? 204 : current.hue;
        if (clockShader != null && hue == clockHue && night == clockNight) return clockShader;
        clockHue = hue;
        clockNight = night;
        float[] hsv = {hue, night ? .48f : .37f, night ? .98f : 1};
        int tint = Color.HSVToColor(238, hsv);
        hsv[1] = night ? .23f : .12f;
        int pearl = Color.HSVToColor(245, hsv);
        clockShader = new LinearGradient(
                0,
                92,
                17,
                278,
                new int[] {WHITE, pearl, alpha(tint, .76f), alpha(pearl, .88f), tint},
                new float[] {0, .24f, .58f, .76f, 1},
                Shader.TileMode.CLAMP);
        return clockShader;
    }

    private void clock(float a) {
        if (a <= .002f) return;
        updateClock();
        blit(clockBase, 560, 64, 720, 320, a);
        c.save();
        c.translate(560, 64);
        solid(WHITE);
        p.setAlpha(Math.round(255 * clamp(a)));
        p.setShader(clockFill());
        c.drawBitmap(clockMask, 0, 0, p); // an alpha-only bitmap takes the paint's shader as its colour
        p.setShader(null);
        c.restore();
    }

    // ---- the dock --------------------------------------------------------------------------------

    /** The detail column owns the space for the longest name, so focus never displaces a neighbour. */
    private void details(float a) {
        int i = focus.label(), n = apps.size();
        String name = i < n ? apps.get(i).label : toolNames[i - n];
        String when = i < n ? opened[i] : null;
        boolean seen = when != null && !when.isEmpty();
        float ink = a * focus.opacity();
        text(name, 130, seen ? 799 : 811, fit(name, 42, 4, -.02f, 336), 4, alpha(WHITE, ink), false, -.02f);
        if (seen) text(when, 131, 826, fit(when, 19, 3, 0, 336), 3, alpha(WHITE, ink * .86f), false, 0);
    }

    /** Keep the tool centres aligned with their popup anchors even if an app is missing. */
    private float centre(int i) {
        int n = apps.size();
        return i < n ? 496 + (i + .5f) * 930 / n : 1512 + (i - n) * 120;
    }

    /** Fade between the two ends on wrap. All other steps share a single moving outline. */
    private void highlight(float a, float press) {
        int n = apps.size();
        float pos = focus.position();
        int floor = (int) Math.floor(pos);
        int i = Math.floorMod(floor, n + 3);
        float t = pos - floor;
        if (i == n + 2) {
            slab(centre(i), 1, a * (1 - t), press);
            slab(centre(0), n == 0 ? 1 : 0, a * t, press);
        } else {
            slab(mix(centre(i), centre(i + 1), t), clamp(i + t - n + 1), a, press);
        }
    }

    /** Only the narrower utility icons need a change in outline width. */
    private void slab(float cx, float tool, float a, float press) {
        float w = mix(138, 88, tool), h = 96 - 4 * tool - 6 * press;
        float x = cx - w / 2, y = 796 - h / 2, radius = 25 - 3 * tool;
        rect(x, y, w, h, radius, alpha(0xff081724, (night ? .70f : .56f) * a));
        edge(x, y, w, h, radius, alpha(WHITE, (night ? .76f : .82f) * a), 2);
    }

    /** Anchor each mark by its visible ink, independent of transparent padding in the source bitmap. */
    private void logos(float a) {
        for (int i = 0; i < apps.size(); i++) {
            DockApps.App app = apps.get(i);
            float bw = app.inkWidth / (app.ink[2] - app.ink[0]);
            float bh = bw * DockApps.LOGO_H / DockApps.LOGO_W;
            blit(
                    app.logos[1],
                    centre(i) - (app.ink[0] + app.ink[2]) / 2 * bw,
                    796 - (app.ink[1] + app.ink[3]) / 2 * bh,
                    bw,
                    bh,
                    a);
        }
    }

    private void dock(float a, float press) {
        if (a <= 0) return;
        c.save();
        c.translate(0, 60 * (1 - a));
        Rect r = PictureRoll.DOCK;
        blit(current != null ? current.dock : fallbackDock, r.left, r.top, r.width(), r.height(), a);
        // The same smoked glass as the music pill; by night a darker inset, inside the baked rim.
        if (night)
            rect(
                    r.left + 2,
                    r.top + 2,
                    r.width() - 4,
                    r.height() - 4,
                    PictureRoll.DOCK_R - 1,
                    alpha(0xff071320, .26f * a));
        details(a);
        line(488, 758, 488, 834, alpha(WHITE, .26f * a), 2);
        line(1441, 758, 1441, 834, alpha(WHITE, .26f * a), 2);
        highlight(a, press);
        logos(a);
        for (int i = 0; i < 3; i++) blit(tools[i], centre(apps.size() + i) - 49, 754, 98, 83, a);
        c.restore();
    }

    // ---- the gallery -----------------------------------------------------------------------------

    /** One print of the carousel. The centre one is the full picture; side prints turn away as they recede. */
    private void print(int id, float offset, float t, float opacity) {
        float dist = Math.abs(offset);
        Bitmap b;
        if (dist > .86f) b = roll.preview(id);
        else if (id == photo && current != null) b = current.art;
        else if (id == oldPhoto && previous != null) b = previous.art;
        else {
            PictureRoll.Print loaded = roll.get(id);
            b = loaded != null ? loaded.art : roll.preview(id);
        }
        card(b, id == photo ? current : id == oldPhoto ? previous : roll.get(id), offset, t, opacity);
    }

    /**
     * Draws one card of a carousel at {@code offset} from the centre; {@code half}, when it holds {@code b}, lends its
     * half-size copy to a card drawn at half size or less.
     */
    private void card(Bitmap b, PictureRoll.Print half, float offset, float t, float opacity) {
        float dist = Math.abs(offset), q = clamp(dist);
        if (b == null || opacity <= 0 || dist >= 2.2f) return;
        float width = mix(1920, 940 - 485 * q - 84 * Math.max(0, dist - 1), t);
        // A print at half size or less samples the half-size copy: a quarter of the texels to filter.
        if (width <= 1000 && half != null && half.art == b && b.getWidth() == PictureRoll.W) b = half.medium;
        float x = 960 + Math.signum(offset) * t * (q * 746 + Math.max(0, dist - 1) * 472);
        float y = mix(540, 444 + 24 * q, t);
        float h = width * .5625f;
        if (x + width / 2 < 0 || x - width / 2 > 1920) return;
        float angle = Math.signum(offset) * q * t;
        float d = angle * h * .093f;
        float a = opacity * (1 - .33f * q);
        if (q < .98f && t > .72f) blit(printShade, x - width * .72f, y + h * .21f, width * 1.44f, h * .59f, t * a);
        c.save();
        c.translate(x, y);
        if (dist > .0001f) {
            quad[0] = -width / 2;
            quad[1] = -h / 2 - d;
            quad[2] = width / 2;
            quad[3] = -h / 2 + d;
            quad[4] = width / 2;
            quad[5] = h / 2 - d;
            quad[6] = -width / 2;
            quad[7] = h / 2 + d;
            perspective.setPolyToPoly(bounds, 0, quad, 0, 4);
            c.concat(perspective);
            c.scale(1 / width, 1 / h);
            c.translate(width / 2, h / 2);
        }
        blit(b, -width / 2, -h / 2, width, h, a);
        edge(-width / 2, -h / 2, width, h, 0, alpha(WHITE, (.76f - .42f * q) * a * t), 2.2f);
        if (q < .8f) {
            float shine = (1 - q) * t;
            line(-width * .42f, -h / 2, width * .42f, -h / 2, alpha(WHITE, .58f * shine), 2.4f);
        }
        c.restore();
    }

    /** Pulls back from the full picture into the carousel, browses in depth, and opens the chosen print in place. */
    private void film(float t, long now) {
        float travel = clamp((now - browseAt) / 445f);
        float progress = 1 - (1 - travel) * (1 - travel) * (1 - travel) * (1 - travel);
        float dx = direction * (1 - progress);
        Bitmap backdrop = current != null ? current.backdrop : null;
        Bitmap oldBackdrop = previous != null ? previous.backdrop : null;
        if (oldBackdrop != null && travel < 1) blit(oldBackdrop, 0, 0, 1920, 1080, 1);
        if (t < .6f) {
            // The opaque centre print covers most of the stage early in the pull-back: skip what it hides.
            float inset = 490 * t;
            c.save();
            c.clipOutRect(inset + 2, 180 * t + 2, 1918 - inset, 1078 - 372 * t);
            blit(backdrop, 0, 0, 1920, 1080, 1);
            c.restore();
        } else blit(backdrop, 0, 0, 1920, 1080, travel < 1 ? progress : 1);
        float chrome = smooth((t - .55f) / .45f);
        for (int j = -2; j <= 2; j++) {
            if (j == 0 || Math.abs(j + dx) < .5f) continue;
            print(roll.at(photo + j), j + dx, t, chrome);
        }
        print(photo, dx, t, 1);
        if (Math.abs(dx) > .5f) {
            int j = dx > 0 ? -1 : 1;
            print(roll.at(photo + j), j + dx, t, chrome);
        }
        if (chrome <= 0) return;
        Context ctx = getContext();
        text(ctx.getString(R.string.home_gallery), 99, 113, 54, 4, alpha(WHITE, chrome), false, -.037f);
        text(counter, 1719, 110, 32, 4, alpha(WHITE, .94f * chrome), true, .03f);
        rect(1621, 132, 196, 3, 2, alpha(WHITE, .22f * chrome));
        rect(1621, 132, Math.max(6, 196f * (photo + 1) / roll.count()), 3, 2, alpha(WHITE, .92f * chrome));
        float clear = chrome * smooth((progress - .24f) / .76f);
        String label = roll.caption(photo, "title"), description = roll.caption(photo, "line");
        text(
                label,
                960,
                805 + 20 * (1 - progress),
                fit(label, 58, 4, -.028f, 1570),
                4,
                alpha(WHITE, clear),
                true,
                -.028f);
        text(description, 960, 862, fit(description, 30, 3, .002f, 1570), 3, alpha(WHITE, clear * .89f), true, .002f);
        int fg = alpha(WHITE, chrome * .91f);
        cue(479, 972, true, chrome);
        cue(479, 996, false, chrome);
        text(ctx.getString(R.string.home_skip_five), 509, 993, 26, 4, fg, false, 0);
        rect(825, 947, 272, 75, 37, alpha(WHITE, .15f * chrome));
        edge(825, 947, 272, 75, 37, alpha(WHITE, .33f * chrome), 1.5f);
        edge(855, 967, 54, 35, 11, fg, 1.8f);
        text("OK", 882, 993, 20, 5, fg, true, .04f);
        text(ctx.getString(R.string.home_set_picture), 926, 993, 26, 4, fg, false, 0);
        backGlyph(1314, 985, fg);
        text(ctx.getString(R.string.home_cancel), 1362, 993, 26, 4, fg, false, 0);
    }

    /**
     * The screensaver overview: the same pull-back and depth as the gallery, over three cards. The gallery's card is
     * the picture on screen; Atlas and Drift show stills, and OK grows the chosen card back to full screen.
     */
    private void lineup(float t, long now) {
        float travel = clamp((now - browseAt) / 445f);
        float progress = 1 - (1 - travel) * (1 - travel) * (1 - travel) * (1 - travel);
        float dx = direction * (1 - progress);
        blit(current.backdrop, 0, 0, 1920, 1080, 1);
        float chrome = smooth((t - .55f) / .45f);
        for (int j = 0; j < scenes.length; j++) {
            if (j != sceneAt) sceneCard(j, j - sceneAt + dx, t, chrome);
        }
        sceneCard(sceneAt, dx, t, 1);
        if (chrome <= 0) return;
        Context ctx = getContext();
        int scene = scenes[sceneAt];
        text(ctx.getString(R.string.scenes_title), 99, 113, 54, 4, alpha(WHITE, chrome), false, -.037f);
        text((sceneAt + 1) + " / " + scenes.length, 1719, 110, 32, 4, alpha(WHITE, .94f * chrome), true, .03f);
        float clear = chrome * smooth((progress - .24f) / .76f);
        String label = ctx.getString(Scenes.title(scene)), description = ctx.getString(Scenes.line(scene));
        text(label, 960, 805 + 20 * (1 - progress), 58, 4, alpha(WHITE, clear), true, -.028f);
        text(description, 960, 862, 30, 3, alpha(WHITE, clear * .89f), true, .002f);
        int fg = alpha(WHITE, chrome * .91f);
        rect(570, 947, 272, 75, 37, alpha(WHITE, .15f * chrome));
        edge(570, 947, 272, 75, 37, alpha(WHITE, .33f * chrome), 1.5f);
        edge(600, 967, 54, 35, 11, fg, 1.8f);
        text("OK", 627, 993, 20, 5, fg, true, .04f);
        text(ctx.getString(R.string.scenes_open), 671, 993, 26, 4, fg, false, 0);
        backGlyph(1080, 985, fg);
        text(ctx.getString(R.string.home_cancel), 1128, 993, 26, 4, fg, false, 0);
    }

    private void sceneCard(int index, float offset, float t, float opacity) {
        int scene = scenes[index];
        if (scene == Scenes.GALLERY) card(current.art, current, offset, t, opacity);
        else card(scenePreviews[scene], null, offset, t, opacity);
    }

    // ---- the ambient page ------------------------------------------------------------------------

    private void caption(float a) {
        if (a <= 0 || photo < 0) return;
        String name = roll.caption(photo, "title"), line = roll.caption(photo, "line");
        p.setShadowLayer(12, 0, 3, 0x99020b11);
        text(name, 107, 937, fit(name, 43, 4, -.025f, 715), 4, alpha(WHITE, a), false, -.025f);
        text(line, 109, 986, Math.min(26, fit(line, 29, 3, 0, 715)), 3, alpha(WHITE, .92f * a), false, 0);
        p.clearShadowLayer();
    }

    /** Says what OK and Back do here, and that Info opens the gallery. */
    private void hints(float a) {
        Context ctx = getContext();
        int fg = alpha(WHITE, .91f * a);
        float x = 876;
        if (target != DOCK) {
            edge(x, 937, 59, 40, 12, alpha(WHITE, .45f * a), 2);
            text("OK", x + 29, 966, 21, 5, fg, true, .01f);
            text(ctx.getString(R.string.home_hint_apps), x + 75, 966, 27, 4, fg, false, 0);
        } else {
            backGlyph(x, 958, fg);
            text(ctx.getString(R.string.home_hint_picture), x + 46, 966, 27, 4, fg, false, 0);
        }
        x = 1066;
        rect(x, 927, 192, 60, 30, alpha(WHITE, .12f * a));
        edge(x, 927, 192, 60, 30, alpha(WHITE, .24f * a), 1.4f);
        stroke(fg, 2);
        c.drawCircle(x + 37, 957, 15, p);
        dot(x + 37, 950, 1.9f, fg);
        line(x + 37, 956, x + 37, 965, fg, 2.8f);
        text(ctx.getString(R.string.home_gallery), x + 67, 966, 27, 4, fg, false, 0);
    }

    /** The weather pill, top right; Up goes where its chevron points. Hidden without a fresh reading. */
    private void weather(float a) {
        if (a <= 0 || reading == null) return;
        Rect r = PictureRoll.WEATHER;
        blit(current != null ? current.weather : fallbackWeather, r.left, r.top, r.width(), r.height(), a);
        c.saveLayerAlpha(r.left, r.top, r.right, r.bottom, Math.round(255 * a));
        glyphs.draw(c, reading.code, reading.day, r.left + 50, r.top + 41, 50); // centred over the music pill's art
        c.restore();
        float temp = fahrenheit ? reading.tempC * 9 / 5 + 32 : reading.tempC;
        text(Math.round(temp) + "°", r.left + 89, r.top + 55, 40, 4, alpha(WHITE, a), false, -.035f);
        String label = Weather.label(reading.code);
        text(
                label,
                r.left + 176,
                r.top + 52,
                fit(label, 28, 4, 0, r.width() - 256),
                4,
                alpha(WHITE, .92f * a),
                false,
                0);
        cue(r.right - 42, r.top + 40, true, a); // the chevron lines up with the music pill's, 42 px in
    }

    /** The music pill, bottom right: the track while one is up, else a shortcut to the gallery. */
    private void player(float a, float seconds) {
        if (a <= 0) return;
        Rect r = PictureRoll.MUSIC;
        float x = r.left, y = r.top;
        blit(current != null ? current.music : fallbackMusic, x, y, r.width(), r.height(), a);
        cue(x + 362, y + 48, false, a);
        if (trackTitle != null) {
            if (!artCovered) blit(trackArt, x + 16, y + 14, 67, 67, a);
            float tx = trackArt != null ? x + 99 : x + 30, end = x + 280;
            String artist = trackArtist == null ? "" : trackArtist;
            float room = end - tx;
            float titleOver = Math.max(0, width(trackTitle, 28, 5, -.015f) - room);
            float artistOver = Math.max(0, width(artist, 21, 3, 0) - room);
            long t = SystemClock.uptimeMillis() - marqueeAt - Marquee.REST_MS;
            // A paused track rests at its start: the pill then draws nothing that moves, so Home stops redrawing.
            if (!playing) t = -1;
            long titleSpan = Marquee.span(titleOver, MARQUEE_PX_PER_S);
            c.save();
            c.clipRect(tx - 2, y, end, y + r.height());
            marqueeLine(trackTitle, tx, y + 41, 28, 5, -.015f, alpha(WHITE, a), end, titleOver, t);
            marqueeLine(artist, tx + 1, y + 69, 21, 3, 0, alpha(WHITE, .86f * a), end, artistOver, t - titleSpan);
            c.restore();
            for (int i = 0; i < 4; i++) {
                float h = playing ? 8 + 8 * (1 + sin(seconds * (3 + i * .24) + i)) : 6;
                rect(x + 300 + i * 8, y + 47 - h / 2, 4, h, 2, alpha(0xfff7dcac, a));
            }
        } else {
            blit(current != null ? current.preview : null, x + 18, y + 17, 110, 62, a);
            Context ctx = getContext();
            text(ctx.getString(R.string.home_gallery), x + 149, y + 45, 30, 4, alpha(WHITE, a), false, -.018f);
            int count = roll == null ? 0 : roll.count();
            text(
                    ctx.getString(R.string.home_pictures, count),
                    x + 150,
                    y + 72,
                    21,
                    3,
                    alpha(WHITE, .87f * a),
                    false,
                    0);
        }
    }

    /** By night a low blue-black veil softens the picture and the white glass together. */
    @Override
    public void draw(Canvas canvas) {
        super.draw(canvas);
        if (night) canvas.drawColor(0x39051220);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        c = canvas;
        canvas.drawColor(0xff05090d);
        canvas.save();
        canvas.scale(getWidth() / 1920f, getHeight() / 1080f);
        long now = SystemClock.uptimeMillis();
        if (target == DOCK && !holding && now - touched > DOCK_IDLE_MS) go(HOME);
        if (running && target == HOME && now >= deadline && roll != null && roll.count() > 1) {
            deadline = now + gallerySeconds * 1000;
            picture(photo + 1, true);
        }
        float dt = Math.min(48, now - last);
        last = now;
        float seconds = (now % 600000) / 1000f;
        boolean focusing = focus.advance(now);
        float pressAge = (now - pressed) / 282f;
        float press = pressAge < 1 ? sin(Math.PI * Math.max(0, pressAge)) : 0; // sin(π) is 1e-16, not 0
        show = clamp(show + dt * (target == DOCK ? 1 / 213f : -1 / 255f));
        float u = clamp((now - motion) / 805f);
        float v = smooth(u);
        float f = smooth((now - slide) / (automatic ? 925f : 400f));
        gallery = mix(sourceGallery, target == GALLERY || target == SCENES ? 1 : 0, v);
        if (gallery > 0 && current != null) {
            if (stage == SCENES) lineup(gallery, now);
            else film(gallery, now);
        } else if (launching <= -2 && scenePreviews[-2 - launching] != null) {
            blit(scenePreviews[-2 - launching], 0, 0, 1920, 1080, 1);
        } else if (current != null) {
            if (f < 1 && previous != null) blit(previous.art, 0, 0, 1920, 1080, 1);
            blit(current.art, 0, 0, 1920, 1080, f);
        }
        long age = now - revealed;
        float chrome = Math.max(show, (1 - smooth((age - CHROME_MS) / (float) CHROME_FADE_MS)) * ease(age / 240f));
        float note = 1 - smooth((now - captionAt - CAPTION_MS) / 550f);
        long told = now - trackAt;
        float tune = told < 0 || told > TRACK_MS + 550 ? 0 : ease(told / 400f) * (1 - smooth((told - TRACK_MS) / 550f));
        long pinAge = now - pinAt;
        float pin = smooth(pinAge / (float) PIN_FADE_MS);
        if (!pinned) pin = 1 - pin;
        float info = Math.max(chrome, pin);
        float a = 1 - smooth(gallery * 3.8f);
        boolean animating = u < 1 || now - browseAt < 480 || pinAge < PIN_FADE_MS;
        // The earliest moment something changes while nothing moves: a fade starting, the dock timing out.
        long next = Long.MAX_VALUE;
        if (gallery <= .265f && launching == -1) {
            if (a > 0) {
                caption(a * Math.max(note, pin) * smooth(f));
                if (chrome > 0) hints(a * chrome);
                dock(smooth(show) * a, press);
            }
            clock(a);
            if (a * info > 0) {
                text(dayText, 105, 117, 36, 4, alpha(WHITE, a * info), false, -.01f);
                text(dateText, 107, 159, 29, 3, alpha(WHITE, a * info * .89f), false, 0);
            }
            weather(info * a);
            float solo = target == HOME ? tune : 0;
            c.save();
            if (solo > info) c.translate(0, 26 * (1 - solo)); // alone, the pill rises into place and sinks away
            player(Math.max(info, solo) * a, seconds);
            c.restore();
            animating |= show > 0 && show < 1
                    || press > 0
                    || f < 1
                    || focusing
                    || Math.max(info, solo) * a > 0 && playing && trackTitle != null;
            if (solo > 0 && (told < 400 || told >= TRACK_MS)) animating = true;
            else if (solo > 0) next = Math.min(next, trackAt + TRACK_MS);
            if (age < 240 || age >= CHROME_MS && age < CHROME_MS + CHROME_FADE_MS) animating = true;
            else if (age < CHROME_MS) next = revealed + CHROME_MS;
            long shown = now - captionAt;
            if (shown >= CAPTION_MS && shown < CAPTION_MS + 600) animating = true;
            else if (shown < CAPTION_MS) next = Math.min(next, captionAt + CAPTION_MS);
        }
        canvas.restore();
        c = null;
        removeCallbacks(wake);
        if (animating) {
            postInvalidateOnAnimation();
            return;
        }
        if (target == DOCK && !holding) next = Math.min(next, touched + DOCK_IDLE_MS + 16);
        if (running && target == HOME) next = Math.min(next, deadline);
        if (running || target == HOME) next = Math.min(next, now + 60001 - System.currentTimeMillis() % 60000);
        if (next != Long.MAX_VALUE) postDelayed(wake, Math.max(16, next - now));
    }
}
