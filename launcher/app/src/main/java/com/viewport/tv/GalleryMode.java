package com.viewport.tv;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * gallery_mode: Up from the dock (or the Info key, or idle on Home) turns Home into a full-screen art gallery, the
 * middle of one vertical axis: Home below, {@link WeatherLevel} above. Opening, the dock falls away faster than the
 * picture settles, a thin reflected edge sweeps up over Home's blurred copy of the same picture ({@link LensDissolve}),
 * and the clock and album art travel to their gallery anchors ({@link GalleryMorph}). Once it covers the screen,
 * Home's own views are made invisible so they cost nothing.
 *
 * Automatic pictures dissolve in depth: the outgoing print moves past the viewer as the next one starts its slow
 * Ken Burns drift. Left/Right step back through the pictures shown and on to new ones, the two prints sliding in
 * opposite directions; held keys use short dissolves and never queue work behind a decode. A short OK toggles the
 * captions ({@link #toggleCaption()}); holding OK toggles art only ({@link #toggleArtOnly()}). Up climbs to the
 * weather, and every few automatic pictures the level climbs there by itself ({@link WeatherCycle}). Any other key
 * (Back, Down...) reverses the opening and Home is as it was, focus included. Volume keys pass through. Calm motion
 * keeps the fades without the camera movement.
 *
 * The gallery keeps its decoded ring and its paused picture throughout a weather visit. Main thread only.
 */
final class GalleryMode {
    private static final String TAG = "Viewport.Gallery";
    private static final int IDLE = 0, ENTERING = 1, SHOWN = 2, EXITING = 3;
    private static final long CROSSFADE_MS = 1800, CAPTION_MS = 10_000;

    private final FrameLayout root;
    private final View chrome;
    private final WallpaperPlayer wallpaper;
    private final RecyclerView grid;
    private final GalleryConfig cfg;
    private String clockFormat;
    private final float density;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Two decodes at once: AVIF at screen size takes ~250 ms here, and a quick run of presses outpaces one. */
    private final ExecutorService decoder = Executors.newFixedThreadPool(2);
    private final Random random = new Random();
    private final TextView hint;
    private final Runnable onIdleEnd;
    private int screenW, screenH;

    private int state = IDLE;
    private GalleryView view;
    private WeatherLevel weather;
    private HomePrefs prefs;
    private boolean spatial, climbPending;
    private GalleryView.Slide current;
    private GalleryImages.Bag<File> bag;
    /** gallery_tone: this opening's pictures and their {lum, hi}; the bag holds those of {@link #bagTone}. */
    private List<File> allImages = new ArrayList<>();
    private Map<String, int[]> tones = new java.util.HashMap<>();
    private GalleryTone tone;
    private String bagTone;
    private Map<String, GalleryImages.Caption> captions;
    private ValueAnimator settle, fade;
    private final List<View> hidden = new ArrayList<>();
    private final List<Integer> hiddenWas = new ArrayList<>();
    /** The key whose ACTION_UP still has to be swallowed (the one that entered or left the gallery). */
    private int swallowUp = -1;
    /**
     * OK switched the captions off: pictures arrive without one until OK brings them back. Only for this visit: every
     * open starts with captions on, so a tap left over from an earlier visit never makes them look broken.
     */
    private boolean captionsOff;
    /**
     * Holding OK switched to art only: the clock and the Now playing card stay hidden, on every picture and on later
     * visits (they open as usual and fade away once the gallery has settled), until OK is held again. Kept for as
     * long as Home's activity lives.
     */
    private boolean artOnly;
    /** The current OK press: its DOWN time while held (-1 when none), and whether its hold already fired. */
    private long okDownAt = -1;
    private boolean okHoldFired;
    /** Fires the hold while OK is still down: the key helper may pass a held OK on without repeats, so time it. */
    private final Runnable okHold = this::fireOkHold;
    private static final long CHROME_FADE_MS = 600;
    private int generation;
    private final Runnable advance = this::advance;

    /**
     * @param chrome    Home's content (top bar and grid) that glides down and fades
     * @param onIdleEnd run after the gallery closes (the host restores the wallpaper rotation)
     */
    GalleryMode(FrameLayout root, View chrome, RecyclerView grid, WallpaperPlayer wallpaper, GalleryConfig cfg,
                String clockFormat, Runnable onIdleEnd) {
        this.root = root;
        this.chrome = chrome;
        this.grid = grid;
        this.wallpaper = wallpaper;
        this.cfg = cfg;
        this.clockFormat = clockFormat;
        this.onIdleEnd = onIdleEnd;
        density = root.getResources().getDisplayMetrics().density;
        hint = makeHint(root.getContext());
        root.addView(hint, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
    }

    /** Views outside {@code chrome} that glide and fade with it (the Now playing card's slot). */
    private final List<View> alsoMoved = new ArrayList<>();

    void alsoMove(View v) {
        alsoMoved.add(v);
    }

    private List<View> chromeViews() {
        List<View> all = new ArrayList<>(alsoMoved);
        all.add(0, chrome);
        if (morph != null && morph.ownsSlot()) all.removeAll(morphSlot);   // it dissolves into the gallery's card
        return all;
    }

    /**
     * Home's other views stacked above the gallery (the top shelf's title, the round dock buttons, the focus glass):
     * they fade with the chrome on the way in and come back to their own alpha on the way out.
     */
    private final List<View> above = new ArrayList<>();
    private final List<Float> aboveAlpha = new ArrayList<>();

    private void fadeAbove() {
        above.clear();
        aboveAlpha.clear();
        List<View> chromeAll = chromeViews();
        for (int i = root.indexOfChild(view) + 1; i < root.getChildCount(); i++) {
            View v = root.getChildAt(i);
            if (v == hint || chromeAll.contains(v) || morphSlot.contains(v) || v.getVisibility() != View.VISIBLE) continue;
            above.add(v);
            aboveAlpha.add(v.getAlpha());
            v.animate().cancel();
            v.animate().alpha(0f).setStartDelay(0).setDuration(300).setInterpolator(Fx.LEAVE).start();
        }
    }

    private void restoreAbove(boolean animate) {
        for (int i = 0; i < above.size(); i++) {
            View v = above.get(i);
            v.animate().cancel();
            if (animate) v.animate().alpha(aboveAlpha.get(i)).setStartDelay(200).setDuration(400).setInterpolator(Fx.ARRIVE).start();
            else v.setAlpha(aboveAlpha.get(i));
        }
        above.clear();
        aboveAlpha.clear();
    }

    /** Home's clock and card morph into the gallery's (null: they fade as before). */
    private GalleryMorph morph;
    private final List<View> morphSlot = new ArrayList<>();

    void setMorph(GalleryMorph m, View slot) {
        morph = m;
        morphSlot.clear();
        if (slot != null) morphSlot.add(slot);
    }

    boolean active() {
        return state != IDLE;
    }

    /** now_playing (null when off): the media source, for the shorter idle time and the gallery's card. */
    private NowPlaying media;
    private long playingIdleMs, lingerMs;
    private boolean mediaCard;

    /**
     * @param playingIdleMs idle time on Home before the gallery while music plays (0: the normal one)
     * @param card          show the small Now playing card in the gallery
     */
    void setMedia(NowPlaying media, long playingIdleMs, boolean card, long lingerMs) {
        this.media = media;
        this.playingIdleMs = playingIdleMs;
        this.mediaCard = card;
        this.lingerMs = lingerMs;
    }

    /** The idle delay to use now: shorter while music plays (gallery_idle_minutes_playing). */
    long idleDelayMs(long normalMs) {
        if (media != null && playingIdleMs > 0 && media.playing()) return Math.min(normalMs, playingIdleMs);
        return normalMs;
    }

    // ---- the hint above the dock ----

    private TextView makeHint(Context ctx) {
        TextView t = new TextView(ctx);
        t.setText(R.string.gallery_hint);
        t.setAllCaps(true);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        t.setLetterSpacing(0.32f);
        t.setTextColor(0x8CFFFFFF);
        t.setShadowLayer(6 * density, 0, density, 0x80000000);
        try {
            t.setTypeface(UiFont.get(ctx, R.string.font_medium));
        } catch (Exception ignored) {
            // system font
        }
        t.setCompoundDrawablesRelativeWithIntrinsicBounds(new Chevron(density, 0x8CFFFFFF), null, null, null);
        t.setCompoundDrawablePadding(Math.round(8 * density));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setFocusable(false);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        t.setAlpha(0f);
        return t;
    }

    /** Shows the hint above the dock band while the dock row has focus; hides it otherwise. */
    void updateHint(boolean dockFocused) {
        updateHint(dockFocused, R.string.gallery_hint);
    }

    private int hintText = R.string.gallery_hint;

    /**
     * The hint, shown or not, saying {@code textRes} ("Gallery", or "Now playing" while Up goes to that card first).
     * A new text crossfades: the old one fades out, the new one in, at the same place.
     */
    void updateHint(boolean dockFocused, int textRes) {
        if (state != IDLE) return;
        if (textRes != hintText) {
            hintText = textRes;
            if (hint.getAlpha() > 0.02f && dockFocused) {
                hint.animate().cancel();
                hint.setTag(1f);
                hint.animate().alpha(0f).setDuration(140).setInterpolator(Fx.LEAVE).withEndAction(() -> {
                    hint.setText(hintText);
                    hint.animate().alpha(hint.getTag() != null && (float) hint.getTag() == 1f ? 1f : 0f)
                            .setDuration(320).setInterpolator(Fx.ARRIVE).withEndAction(null).start();
                }).start();
            } else {
                hint.setText(textRes);
            }
        }
        RecyclerView.ViewHolder vh = grid.findViewHolderForAdapterPosition(0);
        View card = vh == null ? null : vh.itemView.findViewById(R.id.card);
        boolean show = dockFocused && card != null && card.getHeight() > 0;
        if (show) {
            // From the tile's layout box, not its drawn one: the focused tile is zoomed, and measuring that would move
            // the hint whenever focus enters or leaves the first tile (Up to the Now playing card, for one).
            int[] r = new int[2], c = new int[2];
            root.getLocationInWindow(r);
            ((View) card.getParent()).getLocationInWindow(c);
            float top = c[1] + card.getTop() - r[1];
            // Above the band (its padding is about a quarter of a tile), in the gap under the shelf's text.
            hint.setTranslationY(top - card.getHeight() * 0.27f - 22 * density - hint.getHeight());
        }
        float target = show ? 1f : 0f;
        if (hint.getTag() == null || (float) hint.getTag() != target) {
            hint.setTag(target);
            hint.animate().cancel();
            if (!show) hint.setText(hintText);   // a crossfade cut short never ran its end action
            hint.animate().alpha(target).setDuration(show ? 500 : 160).setInterpolator(show ? Fx.ARRIVE : Fx.LEAVE).start();
        }
    }

    /** A thin upward chevron, the hint's icon. */
    private static final class Chevron extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final int size;

        Chevron(float density, int color) {
            size = Math.round(12 * density);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, 1.2f * density));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }

        @Override
        public void draw(@NonNull Canvas canvas) {
            float w = getBounds().width(), h = getBounds().height();
            path.reset();
            path.moveTo(getBounds().left + w * 0.12f, getBounds().top + h * 0.68f);
            path.lineTo(getBounds().left + w * 0.5f, getBounds().top + h * 0.32f);
            path.lineTo(getBounds().left + w * 0.88f, getBounds().top + h * 0.68f);
            canvas.drawPath(path, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    // ---- keys ----

    /**
     * Every key on Home comes here first. Idle: the Info key opens the gallery. Open: volume and Home pass through,
     * Left/Right browse, Up climbs to the weather (after the dissolve or opening in progress), and any other key closes
     * the gallery on its press with its release swallowed, so OK does not then open the tile. While the weather is up
     * it takes every key: Down descends one level, Back closes the whole stack.
     */
    boolean handleKey(KeyEvent event, boolean enabled) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (!down && code == swallowUp) {
            swallowUp = -1;
            return true;
        }
        if (state == IDLE) {
            if (enabled && code == KeyEvent.KEYCODE_INFO) {
                if (down && event.getRepeatCount() == 0) enter(code);
                return true;
            }
            return false;
        }
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE || code == KeyEvent.KEYCODE_HOME) return false;
        if (weather != null && weather.active()) {
            if (down && event.getRepeatCount() == 0) {
                if (code == KeyEvent.KEYCODE_DPAD_DOWN) weather.down();
                if (code == KeyEvent.KEYCODE_BACK) {
                    swallowUp = code;
                    exitNow();
                }
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_UP) {
            if (down && event.getRepeatCount() == 0 && state != EXITING) {
                if (state == ENTERING || fade != null || wantIndex != shownIndex) climbPending = true;
                else weather.open(false, clockFormat);
            }
            return true;
        }
        // Left/Right browse the pictures (the Now playing card here is display-only, it never skips a track). No
        // press is ever dropped; holding the key steps at a steady pace.
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down && (state == SHOWN || state == ENTERING)) {
                climbPending = false;
                weather.browse();
                browseKey(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1, event.getRepeatCount() > 0);
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            okKey(event, down);
            return true;   // OK never closes the gallery
        }
        // Everything else closes it: Back and Down alike settle the picture on screen into Home's blurred backdrop.
        if (down && event.getRepeatCount() == 0 && state != EXITING) {
            swallowUp = code;
            exit();
        }
        return true;
    }

    // ---- enter ----

    /** Opens the gallery; {@code key} is the key that asked (its release is swallowed), or -1 (idle). */
    void enter(int key) {
        if (state != IDLE || !root.isAttachedToWindow() || root.getWidth() == 0) return;
        swallowUp = key;
        screenW = root.getWidth();
        screenH = root.getHeight();
        allImages = GalleryImages.list(root.getContext());
        captions = GalleryImages.captions(root.getContext());
        tones = tone == null && !cfg.legibility ? new java.util.HashMap<>() : GalleryImages.tones(root.getContext());
        bagTone = null;
        bag = null;
        checkTone();
        state = ENTERING;
        generation++;
        morphSettled = false;
        okDownAt = -1;
        captionsOff = false;
        hint.animate().cancel();
        hint.setAlpha(0f);
        hint.setTag(0f);
        spatial = cfg.spatialMotion();
        climbPending = false;
        view = new GalleryView(root.getContext(), clockFormat, !spatial, cfg.cover);
        weather = new WeatherLevel(root, view, prefs, look, cfg, decoder, this::pausePictures, this::resumePictures);
        if (cfg.lightPass && spatial) view.addLightPass();
        if (cfg.glassClock) view.useGlassClock();
        view.backdrop().setAlpha(0f);   // fades in; the clock and the card morph in (or fade with it)
        // Under Home's chrome, over its wallpaper: the dock and the top bar fade off above the gallery, and what shows
        // through as the gallery fades in is Home's own blurred copy of the same picture, never an empty frame.
        int under = root.indexOfChild(chrome);
        root.addView(view, under >= 0 ? under : root.getChildCount(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        boolean cardMorph = morph != null && morph.homeCardShown();
        if (media != null && mediaCard) view.addNowPlaying(new NowPlayingCard(root.getContext(), media, NowPlayingCard.MINI, lingerMs));
        if (look != null) {
            viewTint = look.tint(view);
            look.add(lookListener);
        }
        if (morph != null && spatial) morph.prepare(view, cardMorph);
        if (morph == null || !morph.morphing()) view.clock().setAlpha(0f);
        wallpaper.stop();
        File wallFile = wallpaper.displayedFile();
        if (wallpaper.bitmap() != null && wallpaper.bitmapIsSharp() && wallFile != null) {
            begin(new GalleryImages.Picture(wallpaper.bitmap(), !cfg.cover && wallpaper.displayedLetterbox(), wallFile), false);
            return;
        }
        // No sharp wallpaper bitmap (Android 11 and older keep only the blurred copy, or no wallpaper): decode one.
        File first = wallFile != null ? wallFile : bag.next(null);
        if (first == null) {
            Log.w(TAG, "no pictures for the gallery");
            exitNow();
            return;
        }
        int gen = generation;
        decoder.execute(() -> {
            GalleryImages.Picture p = GalleryImages.decode(first, screenW, screenH, cfg.cover);
            measure(p);
            handler.post(() -> {
                if (gen != generation || state != ENTERING) return;
                if (p == null) exitNow();
                else begin(p, true);
            });
        });
    }

    /** gallery_legibility: brighter pictures (gallery.json lum, or bright highlights) get a deeper shade; unknown, half. */
    /** gallery_glass_clock: the clock's frost follows this picture's colour where the clock sits (GlassBackdrop). */
    private void tintClock(GalleryImages.Picture p, long ms) {
        if (!cfg.glassClock || view == null || p == null || p.file == null) return;
        File f = p.file;
        GlassBackdrop known = GlassBackdrop.cached(f);
        if (known != null) {
            view.tintClock(known, ms);
            return;
        }
        WallpaperPlayer.BACKDROP.execute(() -> {
            GlassBackdrop b = GlassBackdrop.of(f);
            handler.post(() -> {
                if (view != null && current != null && f.equals(current.file)) view.tintClock(b, ms);
            });
        });
    }

    private void legible(GalleryImages.Picture p, long ms) {
        tintClock(p, ms);
        if (p != null && p.file != null) wallpaper.prepare(p.file);   // Home's blurred copy, ready before any close
        if (!cfg.legibility || view == null) return;
        float[] b = p.behindText;
        if (b == null) {
            // Not measured yet (the opening picture is Home's own bitmap): gallery.json's whole-picture figures for
            // now, and the measured areas as soon as they are read, off the main thread.
            int[] v = tones.get(p.name);
            float level = v == null ? 0.6f : Math.max((v[0] - 28) / 32f, (v[1] - 72) / 24f);
            view.setLegibility(level, level, ms);
            int gen = generation;
            // After the open has settled: the read-back goes through the GPU and would cost the morph frames.
            handler.postDelayed(() -> { if (gen == generation) decoder.execute(() -> {
                if (gen != generation || p.bitmap.isRecycled()) return;
                measure(p);
                handler.post(() -> {
                    if (gen == generation && view != null && current != null && current.bitmap == p.bitmap
                            && p.behindText != null) legible(p, 500);
                });
            }); }, OPEN_FADE_MS + 400);
            return;
        }
        view.setLegibility(level(b[0]), level(b[1]), ms);
    }

    /**
     * The bright end of what is behind the text (80th percentile): from 0.15 (night skies: no shade) to 0.50 (the
     * deepest). Thin white type over a busy mid-bright texture (a backlit forest, about 0.4) already needs most of it.
     */
    static float level(float p80) {
        return (p80 - 0.15f) / 0.35f;
    }

    /** On the decoder's thread: how bright the picture is behind the gallery's text. */
    private void measure(GalleryImages.Picture p) {
        if (p != null && cfg.legibility && p.behindText == null && !p.bitmap.isRecycled()) {
            p.behindText = GalleryImages.behindText(p.bitmap, screenW, screenH);
        }
    }

    private void begin(GalleryImages.Picture p, boolean owned) {
        float homeBlur = wallpaper.blur();
        float homeScale = homeBlur > 0 ? WallpaperPlayer.BLUR_SCALE : 1f;
        resetBrowsing();
        if (owned) cache.put(p.file, p);   // the cache owns every decoded picture; slides show them unowned
        current = view.addSlide(p, false, false);
        // The clock's colour at once, before its first frame (a few uniforms from the picture's cached thumbnail);
        // waiting with the shade below showed the untinted white clock through the whole opening glide.
        tintClock(p, 0);
        // The shade only once the open has settled, with the caption: during the open Home is still drawn under the
        // gallery and this TV's GPU has no room for more translucent fill (legibility measured 9% janky frames).
        int legGen = generation;
        handler.postDelayed(() -> {
            if (legGen == generation && view != null && state != EXITING && current != null && current.bitmap == p.bitmap) legible(p, 600);
        }, CAPTION_DELAY_MS);
        seq.add(p.file);
        shownIndex = wantIndex = 0;
        GalleryView.setScale(current, spatial ? homeScale : 1f);
        // Sharp from the start, never blurred frame by frame: the gallery dissolves in over Home's wallpaper
        // (LensDissolve), which is this same picture blurred and dimmed, so the un-blur is one smooth sweep.
        Fx.set(current.image, 0f, 0f);

        for (View c : chromeViews()) {
            c.animate().cancel();
            c.animate().translationY(spatial ? 56 * density : 0f).alpha(0f)
                    .setStartDelay(0).setDuration(465).setInterpolator(Fx.EASE).withLayer().start();
        }
        fadeAbove();
        LensDissolve.run(view.backdrop(), spatial, true, 60, OPEN_FADE_MS, null);
        if (morph != null && morph.morphing()) {
            view.whenPlaced(() -> {   // every part laid out where it stays, the card on its rule
                if (state == ENTERING || state == SHOWN) morph.open();
            });
        } else {
            view.clock().animate().alpha(1f).setStartDelay(200).setDuration(500).setInterpolator(Fx.EASE).start();
        }

        settle = ValueAnimator.ofFloat(0f, 1f);
        settle.setStartDelay(60);
        settle.setDuration(OPEN_FADE_MS);
        settle.setInterpolator(Fx.ARRIVE);
        GalleryView.Slide slide = current;
        if (spatial) settle.addUpdateListener(a -> {
            float remaining = 1f - (float) a.getAnimatedValue();
            GalleryView.setScale(slide, 1f + (homeScale - 1f) * remaining);
            slide.frame.setTranslationY(-screenH * (homeScale - 1f) * 0.44f * remaining);
        });
        settle.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (state != ENTERING || slide != current) return;
                state = SHOWN;
                hideHome();
                settleChrome();
                view.kenBurns(slide, interval() + CROSSFADE_MS);
                settled(false);
                if (wantIndex != shownIndex) go(BROWSE_FAST_MS, Fx.ARRIVE, false);   // pressed while it opened
                pump();
            }
        });
        settle.start();
        int gen = generation;
        // The caption last, once the picture and the moving parts have settled.
        handler.postDelayed(() -> {
            if (gen == generation && view != null && state != EXITING && !captionsOff) {
                view.showCaption(captions.get(p.name), CAPTION_MS);
            }
        }, CAPTION_DELAY_MS);
    }

    /** The open: the dissolve to the sharp picture, and the caption once everything has arrived. */
    private static final long OPEN_FADE_MS = 900, CAPTION_DELAY_MS = 1100, EXIT_FADE_MS = 700;

    private long interval() {
        long base = cfg.gallerySeconds * 1000L;
        return base - base / 10 + (long) (random.nextDouble() * base / 5);
    }

    /** Home under the layer is fully covered: invisible views are not drawn, so they cost nothing per frame. */
    /** The view that had focus on Home: hiding Home clears it, so it is given back when Home shows again. */
    private View focusedBefore;

    private void hideHome() {
        View f = root.findFocus();
        if (f != null) focusedBefore = f;
        hidden.clear();
        hiddenWas.clear();
        for (int i = 0; i < root.getChildCount(); i++) {
            View v = root.getChildAt(i);
            if (v == view) continue;
            hidden.add(v);
            hiddenWas.add(v.getVisibility());
            if (v.getVisibility() == View.VISIBLE) v.setVisibility(View.INVISIBLE);
        }
    }

    private void showHome() {
        for (int i = 0; i < hidden.size(); i++) {
            View v = hidden.get(i);
            if (v.getVisibility() == View.INVISIBLE && hiddenWas.get(i) == View.VISIBLE) v.setVisibility(View.VISIBLE);
        }
        hidden.clear();
        hiddenWas.clear();
        View f = focusedBefore;
        focusedBefore = null;
        if (f != null && f.isAttachedToWindow() && f.isShown() && !f.isFocused()) f.requestFocus();
    }

    // ---- the slideshow ----

    /** Only a completed automatic dissolve counts. Up during a dissolve takes precedence over the timer. */
    private void settled(boolean timed) {
        scheduleNext();
        if (wantIndex != shownIndex) return;
        if (climbPending) {
            climbPending = false;
            weather.open(false, clockFormat);
        } else if (timed) {
            weather.changed(clockFormat);
        }
    }

    /** Suspend the visible slide without evicting any neighbours from the decode ring. */
    private void pausePictures() {
        handler.removeCallbacks(advance);
        handler.removeCallbacks(okHold);
        okDownAt = -1;
        view.pausePicture(current, true);
    }

    /** The same picture reappears for a full interval before the slideshow continues. */
    private void resumePictures() {
        view.pausePicture(current, false);
        scheduleNext();
    }

    /** A fresh dwell starts when the picture, including any weather descent, is in place. */
    private void scheduleNext() {
        handler.removeCallbacks(advance);
        handler.postDelayed(advance, interval());
    }

    private void advance() {
        if (state != SHOWN || view == null) return;
        if (fade != null || wantIndex != shownIndex) {   // mid-change or waiting for a decode Left/Right asked for
            handler.postDelayed(advance, 2000);
            return;
        }
        if (onPictureChange != null) onPictureChange.run();
        checkTone();
        wantIndex = shownIndex + 1;
        lastDir = 1;
        go(CROSSFADE_MS, Fx.EASE, spatial);
    }

    // ---- Left / Right: one sequence, a decoded ring around the picture on screen ----

    /**
     * Every picture of this opening in order: the ones shown, then the ones queued after them (drawn from the bag
     * early so they can be decoded before they are asked for). Left walks back, Right forward; nothing is dropped.
     */
    private final List<File> seq = new ArrayList<>();
    /** The picture on screen, and the one Left/Right asked for (ahead of it while that one decodes). */
    private int shownIndex = -1, wantIndex = -1, lastDir = 1;
    private static final int SEQ_MAX = 60, AHEAD = 3, BEHIND = 1, CACHE_MAX = 6, DECODERS = 2;
    /** A single press: the quick crossfade. Presses close together, or during a change: a shorter one. */
    private static final long BROWSE_MS = 600, BROWSE_FAST_MS = 250, RAPID_MS = 700, HOLD_STEP_MS = 320;
    private long lastPressAt, lastStepAt;
    /** The change that waits for its picture's decode. */
    private long wantMs = BROWSE_MS;
    private android.view.animation.Interpolator wantCurve = Fx.ARRIVE;
    private boolean wantPull;
    /** Decoded pictures, least recently used first. The gallery recycles them; slides only show them. */
    private final java.util.LinkedHashMap<File, GalleryImages.Picture> cache = new java.util.LinkedHashMap<>(8, 0.75f, true);
    /** Pictures being decoded right now. */
    private final java.util.Set<File> inFlight = new java.util.HashSet<>();
    /** Pictures this TV could not decode (path, size and date, so a rebuilt file is tried again). */
    private static final java.util.Set<String> unreadable = new java.util.HashSet<>();
    private GalleryView.Slide fadingOut;

    private void resetBrowsing() {
        seq.clear();
        shownIndex = wantIndex = -1;
        recycleCache();
    }

    private void recycleCache() {
        for (GalleryImages.Picture p : cache.values()) {
            if (current == null || p.bitmap != current.bitmap) root.postDelayed(p.bitmap::recycle, 600);
        }
        cache.clear();
    }

    private static String key(File f) {
        return f.getPath() + "|" + f.length() + "|" + f.lastModified();
    }

    /** Left (-1) or Right (+1): never dropped. A repeat (the key held) steps at most every HOLD_STEP_MS. */
    private void browseKey(int dir, boolean repeat) {
        if (view == null || seq.isEmpty()) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (repeat && (now - lastStepAt < HOLD_STEP_MS || wantIndex != shownIndex)) return;   // holding: one steady step per interval
        if (wantIndex + dir < 0) return;   // nothing before the first picture
        if (dir > 0 && wantIndex == shownIndex) checkTone();
        boolean rapid = repeat || fade != null || now - lastPressAt < RAPID_MS || wantIndex != shownIndex;
        lastPressAt = now;
        lastStepAt = now;
        lastDir = dir;
        wantIndex += dir;
        handler.removeCallbacks(advance);
        go(rapid ? BROWSE_FAST_MS : BROWSE_MS, Fx.ARRIVE, false);
    }

    /** appearance: the palette this gallery's text, card and pictures follow (null: Day as built). */
    private Look look;
    private Look.Tint viewTint;
    private final Look.Listener lookListener = l -> {
        if (view == null) return;
        view.setPictureDim(l.pictureDim);
        view.setNightShade(l.galleryShade);
        if (view.card() != null) view.card().setLook(l);
    };
    /** Runs at each timed picture change, before the next is drawn: appearance Auto switches there. */
    private Runnable onPictureChange;

    /** Resolve the location and units at each visit so settings changes need no gallery rebuild. */
    void setLook(Look l, HomePrefs prefs) {
        this.prefs = prefs;
        look = l;
    }

    /** Launcher settings' clock: the next opening's clock, and the one on screen now. */
    void setClockFormat(String f) {
        clockFormat = f;
        if (view != null) ClockFormat.apply(view.clock(), f);
    }

    void setOnPictureChange(Runnable r) {
        onPictureChange = r;
    }

    /** Launcher settings' gallery_tone; null shows every picture. Takes effect at the next picture change. */
    void setTone(GalleryTone t) {
        tone = t;
        if (state != IDLE && t != null && tones.isEmpty()) tones = GalleryImages.tones(root.getContext());
    }

    /**
     * The tone in force now (Auto turns at sunset and sunrise): a different one than the bag's draws from a new bag,
     * and the pictures queued after the one asked for are drawn again, so the next change already follows it.
     */
    private void checkTone() {
        String now = tone == null ? GalleryTone.ALL : tone.now(System.currentTimeMillis(), java.time.ZoneId.systemDefault());
        if (now.equals(bagTone) && bag != null) return;
        bagTone = now;
        List<File> picked = tone == null ? allImages : tone.pick(allImages, File::getName, tones, now);
        bag = new GalleryImages.Bag<>(picked, random);
        int keep = Math.max(shownIndex, wantIndex) + 1;
        while (seq.size() > Math.max(0, keep)) seq.remove(seq.size() - 1);
    }

    /** Fills the sequence to {@code n} pictures past {@code index}, skipping pictures this TV cannot read. */
    private void ensureAhead(int index, int n) {
        int guard = 0;
        while (bag != null && seq.size() <= index + n && guard++ < 12) {
            File last = seq.isEmpty() ? null : seq.get(seq.size() - 1);
            File f = bag.next(last);
            if (f == null) return;
            if (unreadable.contains(key(f)) || f.equals(last)) continue;
            seq.add(f);
        }
    }

    /** Shows the picture Left/Right (or the timer) asked for: at once when decoded, else the moment it is. */
    private void go(long ms, android.view.animation.Interpolator curve, boolean pull) {
        wantMs = ms;
        wantCurve = curve;
        wantPull = pull;
        ensureAhead(wantIndex, AHEAD);
        wantIndex = Math.max(0, Math.min(wantIndex, seq.size() - 1));
        if (state == SHOWN && wantIndex != shownIndex) {
            GalleryImages.Picture p = cache.get(seq.get(wantIndex));
            if (p != null) {
                if (fade != null) fade.end();   // a change still running jumps to its end; this one starts now
                shownIndex = wantIndex;
                crossTo(p, ms, curve, pull);
            }
        }
        trimSeq();
        pump();
    }

    /** The next picture to decode: the one asked for, the two after it, the one before, then a third ahead. */
    private File nextToDecode() {
        ensureAhead(wantIndex, AHEAD);
        int[] order = {wantIndex, wantIndex + 1, wantIndex + 2, wantIndex - 1, wantIndex + 3};
        for (int i : order) {
            if (i < 0 || i >= seq.size()) continue;
            File f = seq.get(i);
            if (!cache.containsKey(f) && !inFlight.contains(f) && !unreadable.contains(key(f))) return f;
        }
        return null;
    }

    /**
     * Up to DECODERS decodes at once, each the most wanted picture at the moment it starts, so a burst of presses
     * never queues stale work.
     */
    private void pump() {
        while (inFlight.size() < DECODERS && view != null && state != IDLE && state != EXITING) {
            File f = nextToDecode();
            if (f == null) return;
            inFlight.add(f);
            decode(f);
        }
    }

    private void decode(File f) {
        int gen = generation;
        decoder.execute(() -> {
            GalleryImages.Picture p = GalleryImages.decode(f, screenW, screenH, cfg.cover);
            measure(p);
            handler.post(() -> {
                inFlight.remove(f);
                if (gen != generation || view == null || state == IDLE || state == EXITING) {
                    if (p != null) p.bitmap.recycle();
                    pump();   // a newer opening may have waited on this slot
                    return;
                }
                if (p == null) {
                    Log.w(TAG, "skipping unreadable " + f.getName());
                    unreadable.add(key(f));
                    dropFromSeq(f);
                } else {
                    cache.put(f, p);
                    trimCache();
                }
                if (wantIndex != shownIndex) go(wantMs, wantCurve, wantPull);
                else pump();
            });
        });
    }

    /** An unreadable picture leaves the sequence; the one asked for moves on in the direction of travel. */
    private void dropFromSeq(File f) {
        for (int i = seq.size() - 1; i >= 0; i--) {
            if (!seq.get(i).equals(f) || i == shownIndex) continue;
            seq.remove(i);
            if (i < shownIndex) shownIndex--;
            if (i < wantIndex || (i == wantIndex && lastDir < 0)) wantIndex--;
        }
        if (wantIndex < 0) wantIndex = 0;
    }

    /** Keeps the cache to CACHE_MAX, never letting go of a picture on screen or in the ring around it. */
    private void trimCache() {
        java.util.Set<File> keep = new java.util.HashSet<>();
        for (int i = wantIndex - BEHIND; i <= wantIndex + AHEAD; i++) if (i >= 0 && i < seq.size()) keep.add(seq.get(i));
        if (shownIndex >= 0 && shownIndex < seq.size()) keep.add(seq.get(shownIndex));
        java.util.Iterator<Map.Entry<File, GalleryImages.Picture>> it = cache.entrySet().iterator();
        while (cache.size() > CACHE_MAX && it.hasNext()) {
            Map.Entry<File, GalleryImages.Picture> e = it.next();
            android.graphics.Bitmap b = e.getValue().bitmap;
            if (keep.contains(e.getKey()) || (current != null && current.bitmap == b)
                    || (fadingOut != null && fadingOut.bitmap == b)) continue;
            it.remove();
            root.postDelayed(b::recycle, 600);   // after a frame without it
        }
    }

    /** The sequence stays at most SEQ_MAX long, trimmed from the oldest end. */
    private void trimSeq() {
        while (seq.size() > SEQ_MAX && shownIndex > 0 && wantIndex > 0) {
            seq.remove(0);
            shownIndex--;
            wantIndex--;
        }
    }

    /** Apply depth independently of the Ken Burns transform on the parent. */
    private static void plane(View image, float amount, float dx, float zoom) {
        image.setScaleX(1f + zoom * amount);
        image.setScaleY(1f + zoom * amount);
        image.setTranslationX(dx * amount);
    }

    /** The crossfade from the picture on screen to {@code p}, then its caption, Ken Burns and the next timer. */
    private void crossTo(GalleryImages.Picture p, long ms, android.view.animation.Interpolator curve, boolean pull) {
        GalleryView.Slide out = current, in = view.addSlide(p, false, true);
        legible(p, ms);
        current = in;
        fadingOut = out;
        view.hideCaption(ms < CROSSFADE_MS ? 150 : 600);
        view.quietCard(ms);   // no text glide during (or just after) a picture change
        view.kenBurns(in, interval() + ms);
        boolean browse = spatial && ms == BROWSE_MS;
        int direction = lastDir;
        float shift = screenW * 0.012f;
        fade = ValueAnimator.ofFloat(0f, 1f);
        fade.setDuration(ms);
        fade.setInterpolator(curve);
        fade.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            in.frame.setAlpha(t);
            if (pull || browse) {
                // The image moves inside its drifting frame. Overscan always covers the lateral travel.
                plane(in.image, 1f - t, browse ? direction * shift : 0f, browse ? 0.029f : 0.014f);
                plane(out.image, t, browse ? -direction * shift : 0f, browse ? 0.032f : 0.045f);
            }
        });
        fade.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                fade = null;
                fadingOut = null;
                in.frame.setAlpha(1f);
                plane(in.image, 0f, 0f, 0f);
                if (view == null) return;
                view.release(out);
                if (state != SHOWN) return;
                if (current != in) return;   // a newer change took over (it jumped this one to its end)
                if (!captionsOff) view.showCaption(captions.get(in.name), CAPTION_MS);
                settled(ms == CROSSFADE_MS);
                pump();
            }
        });
        fade.start();
    }

    /**
     * OK acts on release, a short press toggling the caption, or once held for {@link RemoteKeys#HOLD_MS}, toggling
     * art only; the release of a hold does nothing more. A press that went down before the gallery opened (its DOWN
     * never came here) is ignored.
     */
    private void okKey(KeyEvent event, boolean down) {
        boolean open = state == SHOWN || state == ENTERING;
        if (down) {
            if (event.getRepeatCount() == 0) {
                handler.removeCallbacks(okHold);
                okHoldFired = false;
                okDownAt = open ? event.getDownTime() : -1;
                if (okDownAt >= 0) handler.postDelayed(okHold, RemoteKeys.HOLD_MS);
            } else if (okDownAt >= 0 && event.getEventTime() - okDownAt >= RemoteKeys.HOLD_MS) {
                fireOkHold();
            }
            return;
        }
        handler.removeCallbacks(okHold);
        boolean tap = okDownAt >= 0 && !okHoldFired && !event.isCanceled();
        okDownAt = -1;
        okHoldFired = false;
        if (tap && open) toggleCaption();
    }

    private void fireOkHold() {
        handler.removeCallbacks(okHold);
        if (okDownAt < 0 || okHoldFired) return;
        okHoldFired = true;
        if (state == SHOWN || state == ENTERING) toggleArtOnly();
    }

    /**
     * Held OK: the clock and the Now playing card fade away, leaving the picture (captions still follow a short OK),
     * or fade back; the card only shows when something is playing. While the gallery is still opening, the fade
     * waits until it has settled ({@link #settleChrome()}), since the open's morph sets their alpha itself.
     */
    private void toggleArtOnly() {
        artOnly = !artOnly;
        if (state == SHOWN && (morph == null || !morph.morphing() || morphSettled)) fadeChrome(artOnly ? 0f : 1f);
    }

    /** The gallery's clock and the Now playing card's holder. */
    private void fadeChrome(float to) {
        if (view == null) return;
        View[] parts = {view.clock(), view.cardHolder()};
        for (View v : parts) {
            if (v == null) continue;
            v.animate().cancel();
            v.animate().alpha(to).setStartDelay(0).setDuration(CHROME_FADE_MS).setInterpolator(to == 0f ? Fx.LEAVE : Fx.EASE).start();
        }
    }

    /** Once the open (and its morph) has settled: art only, if on, takes the clock and card away. */
    private void settleChrome() {
        int gen = generation;
        long wait = morph != null && morph.morphing() ? Math.max(GalleryMorph.CLOCK_OPEN_MS, GalleryMorph.CARD_OPEN_MS) : 0;
        handler.postDelayed(() -> {
            if (gen != generation || view == null || state == EXITING) return;
            morphSettled = true;
            if (artOnly) fadeChrome(0f);
        }, wait + 400);   // a beat with the time shown before it goes
    }

    private boolean morphSettled;

    /**
     * OK on a picture: a caption on screen fades out and the next pictures arrive without one; with none on screen
     * (switched off, or faded after its {@code CAPTION_MS}) the picture's caption comes back and stays until the
     * picture changes, and the next pictures show theirs again. While the gallery is still opening, OK only flips
     * whether the first caption will appear.
     */
    private void toggleCaption() {
        if (view == null) return;
        boolean showing = view.captionShown() || (state == ENTERING && !captionsOff);
        captionsOff = showing;
        if (showing) {
            view.hideCaption(300);
        } else if (state == SHOWN && current != null && fade == null) {
            view.showCaption(captions.get(current.name), 0);
        }
    }

    // ---- exit ----

    /** Back to Home, the enter motion reversed and quicker (~600 ms). */
    void exit() {
        if (state == IDLE || state == EXITING) return;
        if (view == null || current == null || (weather != null && weather.active())) {
            exitNow();
            return;
        }
        state = EXITING;
        generation++;
        handler.removeCallbacksAndMessages(null);
        if (settle != null) settle.cancel();
        if (fade != null) fade.end();
        GalleryView.Slide slide = current;
        GalleryView.stopKenBurns(slide);
        handler.removeCallbacks(okHold);
        for (View v : new View[]{view.clock(), view.cardHolder()}) if (v != null) v.animate().cancel();
        view.freezeCard();
        view.hideCaption(150);
        view.clearLegibility(180);   // gone before Home is drawn under the gallery again
        adoptCurrent();
        showHome();   // first: the morph lands on Home's clock and card, which must be laid out and visible
        restoreAbove(true);
        boolean morphs = morph != null && morph.morphing();
        GalleryView closing = view;
        // Before the chrome's glide below, which then leaves the card slot to it. The gallery goes once they land.
        if (morphs) morph.close(() -> finish(closing));
        float homeBlur = wallpaper.blur();
        float homeScale = homeBlur > 0 ? WallpaperPlayer.BLUR_SCALE : 1f;
        float fromScale = slide.frame.getScaleX(), fromX = slide.frame.getTranslationX(), fromY = slide.frame.getTranslationY();
        float fromPan = GalleryView.pan(slide);
        // Back to Home's crop and scale while the gallery dissolves into Home's blurred copy of this picture.
        ValueAnimator soften = ValueAnimator.ofFloat(0f, 1f);
        soften.setDuration(EXIT_FADE_MS);
        soften.setInterpolator(Fx.ARRIVE);
        soften.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            GalleryView.setScale(slide, fromScale + (homeScale - fromScale) * t);
            slide.frame.setTranslationX(fromX * (1f - t));
            slide.frame.setTranslationY(fromY * (1f - t));
            GalleryView.setPan(slide, fromPan * (1f - t));   // back to Home's crop, where the pan rests
        });
        if (spatial) soften.start();
        for (View c : chromeViews()) {
            c.animate().cancel();
            c.animate().translationY(0f).alpha(1f).setStartDelay(200).setDuration(400).setInterpolator(Fx.ARRIVE)
                    .withLayer().withEndAction(() -> c.animate().setStartDelay(0)).start();
        }
        // The pictures fade under the morph; the morphing parts land on Home's own as it ends (600 ms either way).
        if (!morphs) view.clock().animate().alpha(0f).setStartDelay(200).setDuration(400).setInterpolator(Fx.EASE).start();
        if (view.cardHolder() != null && !(morphs && morph.ownsSlot())) {
            view.cardHolder().animate().alpha(0f).setStartDelay(200).setDuration(400).setInterpolator(Fx.EASE).start();
        }
        LensDissolve.run(view.backdrop(), spatial, false, 0, EXIT_FADE_MS, () -> {
            if (!morphs) finish(closing);
        });
    }

    /** At once, no motion: Home is leaving the screen (onPause) or something went wrong. */
    void exitNow() {
        if (state == IDLE) return;
        // EXITING before the cancels below: a cancelled crossfade still runs its end listener, which must not treat
        // the change as settled and climb to the weather while the stack closes.
        state = EXITING;
        climbPending = false;
        if (weather != null) weather.close();
        generation++;
        handler.removeCallbacksAndMessages(null);
        if (settle != null) settle.cancel();
        if (fade != null) fade.cancel();
        fade = null;
        for (View c : chromeViews()) {
            c.animate().cancel();
            c.setTranslationY(0f);
            c.setAlpha(1f);
        }
        adoptCurrent();
        if (morph != null) morph.reset();
        showHome();
        restoreAbove(false);
        if (view != null) LensDissolve.cancel(view.backdrop());
        finish(view);
    }

    /**
     * The picture on screen becomes Home's wallpaper: the gallery closes onto it, Home keeps it, and the next
     * gallery starts from it. Home gets the same bitmap (blurred live), so there is nothing to decode.
     */
    private void adoptCurrent() {
        if (current == null || current.file == null) return;
        wallpaper.adopt(current.file, current.bitmap, current.letterbox);
        current.owned = false;
        GalleryImages.Picture cached = cache.get(current.file);
        if (cached != null && cached.bitmap == current.bitmap) cache.remove(current.file);   // Home's now
    }

    private void finish(GalleryView v) {
        if (morph != null && v == view) morph.reset();
        if (v != null) {
            if (current != null && current.frame.getParent() != null) v.release(current);
            root.removeView(v);
        }
        if (v == view) {
            if (viewTint != null) viewTint.release();
            viewTint = null;
            weather = null;
            if (look != null) look.remove(lookListener);
            view = null;
            current = null;
            recycleCache();
            seq.clear();
            fadingOut = null;
            state = IDLE;
            onIdleEnd.run();
        }
    }

    void close() {
        exitNow();
        decoder.shutdownNow();
    }
}
