package com.gathin.tvhome;

import android.content.Context;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * weather: the second line under Home's date, "[icon] 14°  CLEAR  ·  H 18°  L 9°". The launcher has no network and
 * never will: the reading comes from another app's ContentProvider ({@link #AUTHORITY}), or, while the looks are being
 * decided, from sample data (weather_sample). No reading, or one older than three hours, hides the line.
 */
final class Weather {
    static final String AUTHORITY = "com.gathin.tvweather.provider";
    private static final Uri URI = Uri.parse("content://" + AUTHORITY + "/current");
    private static final long STALE_MS = 3 * 60 * 60_000L, REFRESH_MS = 10 * 60_000L, CYCLE_MS = 8_000L;

    /** One reading, in Celsius. */
    static final class Reading {
        final float tempC, highC, lowC;
        final int code;
        final boolean day;
        final long updatedAt;

        Reading(float tempC, int code, float highC, float lowC, boolean day, long updatedAt) {
            this.tempC = tempC;
            this.code = code;
            this.highC = highC;
            this.lowC = lowC;
            this.day = day;
            this.updatedAt = updatedAt;
        }
    }

    /** Where readings come from; never the network. */
    interface Source {
        /** The latest reading, or null. Called off the main thread. */
        Reading read();
    }

    /**
     * The weather app's provider: columns temp_c, code (WMO), high_c, low_c, is_day, updated_at. Asked for the chosen
     * city ({@code ?lat=&lon=}); without one, the helper uses the last place it was asked for.
     */
    static final class ProviderSource implements Source {
        private final Context ctx;
        volatile double lat = Double.NaN, lon = Double.NaN;

        ProviderSource(Context ctx) {
            this.ctx = ctx.getApplicationContext();
        }

        @Override
        public Reading read() {
            try (Cursor c = ctx.getContentResolver().query(uri(lat, lon), null, null, null, null)) {
                if (c == null || !c.moveToFirst()) return null;
                long at = c.getLong(c.getColumnIndexOrThrow("updated_at"));
                if (at < 100_000_000_000L) at *= 1000;   // seconds or milliseconds
                return new Reading(c.getFloat(c.getColumnIndexOrThrow("temp_c")), c.getInt(c.getColumnIndexOrThrow("code")),
                        c.getFloat(c.getColumnIndexOrThrow("high_c")), c.getFloat(c.getColumnIndexOrThrow("low_c")),
                        c.getInt(c.getColumnIndexOrThrow("is_day")) != 0, at);
            } catch (RuntimeException e) {
                return null;   // not installed, or a bad row
            }
        }
    }

    /** The provider's URI for a place: {@code content://…/current?lat=51.477&lon=-0.005}, or the bare one for none. */
    static Uri uri(double lat, double lon) {
        if (Double.isNaN(lat) || Double.isNaN(lon)) return URI;
        return URI.buildUpon().appendQueryParameter("lat", String.format(Locale.ROOT, "%.3f", lat))
                .appendQueryParameter("lon", String.format(Locale.ROOT, "%.3f", lon)).build();
    }

    /** Sample data for designing the looks (weather_sample): a fixed code, or every condition in turn ("cycle"). */
    static final class SampleSource implements Source {
        /** {WMO code, is_day} for each icon the cycle shows. */
        static final int[][] CYCLE = {{0, 1}, {0, 0}, {2, 1}, {2, 0}, {3, 1}, {45, 1}, {53, 1}, {63, 1}, {73, 1}, {95, 1}};
        private final String code;
        private int step = -1;
        /** The city for day or night (launcher settings); NaN: a fixed sample is the day icon. */
        volatile double lat = Double.NaN, lon = Double.NaN;

        SampleSource(String code) {
            this.code = code == null ? "" : code.trim();
        }

        boolean cycles() {
            return "cycle".equalsIgnoreCase(code);
        }

        @Override
        public synchronized Reading read() {
            int wmo;
            // A fixed sample is the day icon by day and the night one (moon) between sunset and sunrise at the city.
            boolean day = Double.isNaN(lat) || !new GalleryTone(GalleryTone.AUTO, 0, 0, 0, lat, lon)
                    .night(java.time.ZonedDateTime.now());
            if (cycles()) {
                step = (step + 1) % CYCLE.length;
                wmo = CYCLE[step][0];
                day = CYCLE[step][1] == 1;
            } else {
                try {
                    wmo = code.isEmpty() ? 1 : Integer.parseInt(code);
                } catch (NumberFormatException e) {
                    wmo = 1;
                }
            }
            return new Reading(14f, wmo, 18f, 9f, day, System.currentTimeMillis());
        }
    }

    // ---- config ----

    static final class Cfg {
        final boolean on, sample;
        final String sampleCode, units;

        Cfg(boolean on, boolean sample, String sampleCode, String units) {
            this.on = on;
            this.sample = sample;
            this.sampleCode = sampleCode;
            this.units = units;
        }

        static Cfg load(Context ctx) {
            Resources res = ctx.getResources();
            return parse(Config.overlay(ctx), res.getBoolean(R.bool.weather), res.getBoolean(R.bool.weather_sample),
                    res.getString(R.string.weather_sample_code), res.getString(R.string.weather_units));
        }

        static Cfg parse(JSONObject json, boolean on, boolean sample, String code, String units) {
            if (json != null) {
                on = json.optBoolean("weather", on);
                sample = json.optBoolean("weather_sample", sample);
                Object c = json.opt("weather_sample_code");
                if (c instanceof Number || c instanceof String) code = String.valueOf(c);
                units = json.optString("weather_units", units);
            }
            units = "F".equalsIgnoreCase(units == null ? "" : units.trim()) ? "F" : "C";
            return new Cfg(on, sample, code, units);
        }
    }

    // ---- the line ----

    final LinearLayout view;
    private final ImageView icon;
    private final GlassWeatherIcon glyph = new GlassWeatherIcon();
    private final TextView text;
    private final Cfg cfg;
    private final ProviderSource provider;
    private final SampleSource sample;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable refresh = this::refresh;
    private final Runnable onChange;
    private boolean started;
    /** The helper says it has a new reading (it fetches in the background after a query): read it again. */
    private final ContentObserver observer = new ContentObserver(handler) {
        @Override
        public void onChange(boolean selfChange) {
            if (started) handler.post(refresh);
        }
    };
    private boolean observing;
    private final Context ctx;
    private String units;
    private Reading lastShown;

    /** @param onChange runs when the line appears, disappears or changes (the top band re-aligns). */
    Weather(Context ctx, Cfg cfg, TextView dateStyle, Runnable onChange) {
        this.cfg = cfg;
        this.onChange = onChange;
        this.ctx = ctx.getApplicationContext();
        units = cfg.units;
        float density = ctx.getResources().getDisplayMetrics().density;
        provider = new ProviderSource(ctx);
        sample = cfg.sample ? new SampleSource(cfg.sampleCode) : null;
        view = new LinearLayout(ctx);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setClipChildren(false);
        view.setClipToPadding(false);
        icon = new ImageView(ctx);
        icon.setImageDrawable(glyph);
        // The glyph is 22dp; its glow reaches past that, so the view is 8dp bigger on every side (padding) and the
        // margins take the same back: the glyph sits where it did, and the glow is no longer cut at the view's edge.
        int size = Math.round(22 * density), room = Math.round(8 * density);
        icon.setPadding(room, room, room, room);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(size + 2 * room, size + 2 * room);
        ilp.setMarginEnd(Math.round(8 * density) - room);
        ilp.setMarginStart(Math.round(-2 * density) - room);   // the glyph's own padding: its cloud lines up with the date
        ilp.topMargin = -room;
        ilp.bottomMargin = -room;
        view.addView(icon, ilp);
        text = new TextView(ctx);
        text.setSingleLine(true);
        text.setIncludeFontPadding(false);
        text.setAllCaps(true);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, dateStyle.getTextSize() * 0.93f);
        text.setLetterSpacing(dateStyle.getLetterSpacing());
        text.setTypeface(dateStyle.getTypeface());
        text.setTextColor(0x8CFFFFFF);   // the date's style, dimmer
        view.addView(text, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        view.setBaselineAlignedChildIndex(1);
        view.setVisibility(View.GONE);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    /** Launcher settings' city: the reading is for it, and the sample's icon follows its sunrise and sunset. */
    void setPlace(double lat, double lon) {
        boolean moved = Double.compare(lat, provider.lat) != 0 || Double.compare(lon, provider.lon) != 0;
        provider.lat = lat;
        provider.lon = lon;
        if (sample != null) {
            moved |= Double.compare(lat, sample.lat) != 0 || Double.compare(lon, sample.lon) != 0;
            sample.lat = lat;
            sample.lon = lon;
        }
        if (started && moved) refresh();
    }

    /** Launcher settings: "C" or "F", redrawn at once. */
    void setUnits(String u) {
        units = "F".equalsIgnoreCase(u) ? "F" : "C";
        if (started && lastShown != null) show(lastShown);
    }

    TextView text() {
        return text;
    }

    void start() {
        if (started) return;
        started = true;
        try {
            ctx.getContentResolver().registerContentObserver(URI, true, observer);
            observing = true;
        } catch (RuntimeException e) {
            observing = false;   // the helper is missing: the line stays hidden, or shows the sample
        }
        refresh();
    }

    void stop() {
        started = false;
        handler.removeCallbacks(refresh);
        if (observing) {
            try {
                ctx.getContentResolver().unregisterContentObserver(observer);
            } catch (RuntimeException ignored) {
                // already gone
            }
            observing = false;
        }
    }

    void close() {
        stop();
        worker.shutdownNow();
    }

    private void refresh() {
        handler.removeCallbacks(refresh);
        if (!started) return;
        worker.execute(() -> {
            Reading r = provider.read();
            if (r == null && sample != null) r = sample.read();
            Reading got = r;
            handler.post(() -> show(got));
        });
        handler.postDelayed(refresh, sample != null && sample.cycles() ? CYCLE_MS : REFRESH_MS);
    }

    private void show(Reading r) {
        if (!started) return;
        lastShown = r;
        boolean fresh = r != null && System.currentTimeMillis() - r.updatedAt < STALE_MS;
        int was = view.getVisibility();
        if (fresh) {
            glyph.set(GlassWeatherIcon.group(r.code), r.day);
            String line = deg(r.tempC) + "  " + label(r.code) + "  ·  H " + deg(r.highC) + "  L " + deg(r.lowC);
            text.setText(line);
            view.setContentDescription(line);
            view.setVisibility(View.VISIBLE);
        } else {
            view.setVisibility(View.GONE);
        }
        if (was != view.getVisibility() || fresh) onChange.run();
    }

    /** "14°": the units key decides the scale; the degree sign alone reads cleaner than "14°C". */
    private String deg(float c) {
        float v = "F".equals(units) ? c * 9f / 5f + 32f : c;
        return String.format(Locale.ROOT, "%d°", Math.round(v));
    }

    static String label(int wmo) {
        switch (GlassWeatherIcon.group(wmo)) {
            case GlassWeatherIcon.CLEAR: return "Clear";
            case GlassWeatherIcon.PARTLY: return wmo == 1 ? "Mostly clear" : "Partly cloudy";
            case GlassWeatherIcon.CLOUDY: return "Cloudy";
            case GlassWeatherIcon.FOG: return "Fog";
            case GlassWeatherIcon.DRIZZLE: return "Drizzle";
            case GlassWeatherIcon.RAIN: return "Rain";
            case GlassWeatherIcon.SNOW: return "Snow";
            default: return "Thunderstorm";
        }
    }
}
