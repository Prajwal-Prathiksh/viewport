package com.viewport.tv;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.ActivityManager;
import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import java.util.concurrent.Executor;

/**
 * The weather above Home: {@code gallery} is the view it rises from (Home's picture), inserted under it in {@code root}.
 * One opening owns this level. Up queries the helper on a worker before attaching any graphics. The
 * photograph glides down and away, uncovering a sky that is already moving; the instruments arrive after the gallery
 * clock leaves. Automatic visits halve the travel and take longer to settle. Down reverses the same path from its
 * current position. Home keeps its picture, decoder and timer throughout. All state except the provider read
 * belongs to the main thread.
 */
final class WeatherLevel {
    private static final Uri URI = Uri.parse("content://" + Weather.AUTHORITY + "/forecast");
    private final Handler main = new Handler(Looper.getMainLooper());
    private final FrameLayout root;
    private final View gallery;
    private final HomePrefs prefs;
    private final Look look;
    private final WeatherCycle cycle;
    private final Executor worker;
    private final Runnable pause, resume;
    private final boolean supported, motion;
    private final Runnable descend = this::down;
    private final Runnable refresh = this::query;
    private final Runnable timeout = this::finish;
    private final ContentObserver observer = new ContentObserver(main) {
        @Override
        public void onChange(boolean selfChange) {
            if (observing) query();
        }
    };
    private final Look.Listener tint = this::dim;
    private FrameLayout layer;
    private WeatherSurface sky;
    private WeatherPanel panel;
    private View shade;
    private ValueAnimator glide;
    private boolean active, automatic, returning, observing;
    private String format;
    private int generation;
    private float progress;

    WeatherLevel(
            FrameLayout root,
            View gallery,
            HomePrefs prefs,
            Look look,
            GalleryConfig config,
            Executor worker,
            Runnable pause,
            Runnable resume) {
        this.root = root;
        this.gallery = gallery;
        this.prefs = prefs;
        this.look = look;
        this.worker = worker;
        this.pause = pause;
        this.resume = resume;
        cycle = new WeatherCycle(config.weatherEvery, config.weatherPictures, config.gallerySeconds);
        ActivityManager manager = root.getContext().getSystemService(ActivityManager.class);
        supported = config.weather
                && prefs != null
                && manager != null
                && manager.getDeviceConfigurationInfo().reqGlEsVersion >= 0x30000;
        motion = config.spatialMotion();
    }

    boolean active() {
        return active;
    }
    /** Called only after the incoming picture has actually settled. */
    void changed(String clockFormat) {
        if (cycle.changed()) open(true, clockFormat);
    }

    /** Hold the slide while the query is pending so a timed change cannot race a manual climb. */
    void open(boolean timed, String clockFormat) {
        if (!supported || active) return;
        active = true;
        automatic = timed;
        format = clockFormat;
        pause.run();
        main.postDelayed(timeout, 6000);
        query();
    }

    /** Read the same place as Home, without retaining the provider's location columns. */
    private Forecast read(Uri address) {
        try (Cursor c = root.getContext().getContentResolver().query(address, null, null, null, null)) {
            if (c == null || !c.moveToFirst()) return null;
            return new Forecast(
                    c.getString(c.getColumnIndexOrThrow("json")), c.getLong(c.getColumnIndexOrThrow("updated_at")));
        } catch (Exception ignored) {
            return null; // An older helper may expose only the Home reading.
        }
    }

    /** Generation checks discard results that arrive after Down, Home or a newer notification. */
    private void query() {
        if (!active || returning) return;
        main.removeCallbacks(refresh);
        int request = ++generation;
        Uri address = Weather.uri(prefs.lat(), prefs.lon())
                .buildUpon()
                .path("/forecast")
                .build();
        worker.execute(() -> {
            Forecast forecast = read(address);
            main.post(() -> {
                if (request != generation) return;
                long now = System.currentTimeMillis();
                if (forecast == null || !forecast.fresh(now)) {
                    down();
                    return;
                }
                if (layer == null) attach(forecast);
                else {
                    panel.show(forecast);
                    sky.scene(forecast.scene);
                }
                if (active && !returning) {
                    main.postDelayed(refresh, Math.min(600_000L, forecast.updatedAt + Forecast.MAX_AGE - now));
                }
            });
        });
    }

    /** Attach the sky below the retained instruments. A stale surface callback cannot start a later visit. */
    private void attach(Forecast forecast) {
        Context context = root.getContext();
        FrameLayout visit = new FrameLayout(context);
        layer = visit;
        sky = new WeatherSurface(
                context,
                forecast.scene,
                () -> {
                    if (layer != visit || returning) return;
                    main.removeCallbacks(timeout);
                    move(true);
                },
                () -> {
                    if (layer == visit) finish();
                });
        visit.addView(sky);
        panel = new WeatherPanel(context, format, prefs.units(), forecast);
        visit.addView(panel);
        panel.setAlpha(0f);
        shade = new View(context);
        shade.setBackgroundColor(0xff100905);
        shade.setAlpha(0f);
        visit.addView(shade);
        if (look != null) look.add(tint);
        root.addView(visit, root.indexOfChild(gallery));
        try {
            context.getContentResolver().registerContentObserver(URI, false, observer);
            observing = true;
        } catch (RuntimeException ignored) {
            finish();
        }
    }

    /** Dim the instruments and sky together, including the first buffer and lightning. */
    private void dim(Look palette) {
        shade.setAlpha(palette.galleryShade);
    }

    /** Down during preparation needs no animation. A partial climb only retraces its travelled distance. */
    void down() {
        if (!active || returning) return;
        returning = true;
        generation++;
        main.removeCallbacksAndMessages(null);
        if (progress == 0f) {
            finish();
            return;
        }
        gallery.setVisibility(View.VISIBLE);
        move(false);
    }

    /**
     * Retain both display lists during the glide. The sky animates from the first frame of the climb until the
     * layer is removed, at half rate while the photograph moves, so its clouds are already drifting as they are
     * uncovered. Start the automatic dwell only at full coverage.
     */
    private void move(boolean up) {
        cancelGlide();
        sky.glide();
        panel.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        gallery.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        glide = ValueAnimator.ofFloat(progress, up ? 1f : 0f);
        glide.setDuration(Math.round((automatic ? 900 : 780) * (up ? 1f : progress)));
        glide.setInterpolator(Fx.EASE);
        glide.addUpdateListener(a -> position((float) a.getAnimatedValue()));
        glide.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                glide = null;
                if (!up) {
                    finish();
                    return;
                }
                sky.play(true);
                gallery.setVisibility(View.INVISIBLE);
                gallery.setLayerType(View.LAYER_TYPE_NONE, null);
                panel.setLayerType(View.LAYER_TYPE_NONE, null);
                long stay = cycle.stayMillis(automatic);
                if (stay > 0) main.postDelayed(descend, stay);
            }
        });
        glide.start();
    }

    /** Separate the two text planes in time so the forecast never doubles the gallery clock. */
    private void position(float fraction) {
        progress = fraction;
        gallery.setAlpha(Math.max(0f, 1f - fraction * 1.55f));
        panel.setAlpha(Math.max(0f, (fraction - 0.56f) / 0.44f));
        if (!motion) return;
        float depth = automatic ? 0.045f : 0.10f;
        float distance = root.getHeight() * depth;
        gallery.setTranslationY(distance * fraction * 0.48f);
        gallery.setScaleX(1f + depth * fraction);
        gallery.setScaleY(1f + depth * fraction);
        panel.setTranslationY(-distance * (1f - fraction));
    }

    /** Reversals must not run the cancelled direction's completion callback. */
    private void cancelGlide() {
        if (glide == null) return;
        glide.removeAllListeners();
        glide.cancel();
        glide = null;
    }

    /** Only a descent or unavailable forecast resumes the gallery timer. */
    private void finish() {
        if (!active) return;
        close();
        resume.run();
    }

    /** Synchronous UI teardown for Home and onPause. The render thread releases its own EGL resources. */
    void close() {
        generation++;
        main.removeCallbacksAndMessages(null);
        cancelGlide();
        if (observing) {
            root.getContext().getContentResolver().unregisterContentObserver(observer);
            observing = false;
        }
        if (layer != null) {
            if (look != null) look.remove(tint);
            position(0);
            gallery.setLayerType(View.LAYER_TYPE_NONE, null);
            root.removeView(layer);
            gallery.setVisibility(View.VISIBLE);
            layer = null;
            sky = null;
            panel = null;
            shade = null;
        }
        active = false;
        returning = false;
    }
}
