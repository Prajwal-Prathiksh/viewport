package com.viewport.weather;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.util.Log;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * content://com.viewport.weather.provider/current[?lat=..&lon=..]: the cached reading for that place at once, or no
 * row. /forecast answers the same way with the whole Open-Meteo reply as one JSON column (hourly and daily too). A
 * missing or old reading starts one fetch in the background; when it lands, observers of both paths are told to
 * query again. Nothing runs between queries: no schedule, no service, no receiver.
 */
public final class WeatherProvider extends ContentProvider {
    static final String AUTHORITY = "com.viewport.weather.provider";
    static final Uri CURRENT = Uri.parse("content://" + AUTHORITY + "/current");
    static final Uri FORECAST = Uri.parse("content://" + AUTHORITY + "/forecast");
    static final String[] COLUMNS = {"temp_c", "code", "high_c", "low_c", "is_day", "updated_at", "lat", "lon"};
    static final String[] FORECAST_COLUMNS = {"json", "updated_at", "lat", "lon"};
    private static final String TAG = "ViewportWeather";

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "weather-fetch");
        t.setDaemon(true);
        return t;
    });
    private final Object lock = new Object();
    /** The place being fetched, or null: one fetch at a time. */
    private String inFlight;

    private SharedPreferences prefs;

    @Override
    public boolean onCreate() {
        return true;
    }

    private SharedPreferences prefs() {
        synchronized (lock) {
            if (prefs == null) {
                Context ctx = getContext();
                prefs = ctx.getSharedPreferences("weather", Context.MODE_PRIVATE);
            }
            return prefs;
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        boolean forecast = "/forecast".equals(uri.getPath());
        if (!forecast && !"/current".equals(uri.getPath())) return null;
        SharedPreferences p = prefs();
        double[] at = Policy.place(
                uri.getQueryParameter("lat"),
                uri.getQueryParameter("lon"),
                Double.longBitsToDouble(p.getLong("last_lat", Double.doubleToRawLongBits(Double.NaN))),
                Double.longBitsToDouble(p.getLong("last_lon", Double.doubleToRawLongBits(Double.NaN))));
        if (!Policy.key(at[0], at[1]).equals(p.getString("last_key", null))) {
            p.edit()
                    .putString("last_key", Policy.key(at[0], at[1]))
                    .putLong("last_lat", Double.doubleToRawLongBits(at[0]))
                    .putLong("last_lon", Double.doubleToRawLongBits(at[1]))
                    .apply();
        }
        Reading cached = load(p);
        long now = System.currentTimeMillis();
        String json = p.getString("forecast", null);
        // A reading can be cached without the reply (a helper that stored only the reading wrote it): /forecast then
        // fetches at once instead of answering no row until the reading is 30 minutes old.
        Reading checked = forecast && json == null ? null : cached;
        if (Policy.needsFetch(checked, at[0], at[1], now, p.getString("failed_key", null), p.getLong("failed_at", 0))) {
            fetch(at[0], at[1]);
        }
        Reading r = Policy.forPlace(cached, at[0], at[1]);
        MatrixCursor c;
        if (forecast) {
            c = new MatrixCursor(FORECAST_COLUMNS, 1);
            if (r != null && json != null) c.addRow(new Object[] {json, r.updatedAt, r.lat, r.lon});
        } else {
            c = new MatrixCursor(COLUMNS, 1);
            if (r != null)
                c.addRow(new Object[] {r.tempC, r.code, r.highC, r.lowC, r.day ? 1 : 0, r.updatedAt, r.lat, r.lon});
        }
        c.setNotificationUri(getContext().getContentResolver(), forecast ? FORECAST : CURRENT);
        return c;
    }

    private void fetch(double lat, double lon) {
        String key = Policy.key(lat, lon);
        synchronized (lock) {
            if (inFlight != null) return;
            inFlight = key;
        }
        worker.execute(() -> {
            SharedPreferences.Editor e = prefs().edit();
            boolean ok = false;
            try {
                String body = OpenMeteo.fetch(lat, lon);
                Reading r = OpenMeteo.parse(body, lat, lon, System.currentTimeMillis());
                save(e, r);
                e.putString("forecast", body);
                e.remove("failed_key").remove("failed_at");
                ok = true;
                Log.i(TAG, "fetched " + key + ": " + r.tempC + " C, code " + r.code);
            } catch (Exception ex) { // IOException, JSONException, or a bad reply
                e.putString("failed_key", key).putLong("failed_at", System.currentTimeMillis());
                Log.w(TAG, "fetch " + key + " failed: " + ex);
            } finally {
                e.apply(); // the in-memory copy updates now, so the re-query after notifyChange sees it
                synchronized (lock) {
                    inFlight = null;
                }
            }
            if (ok) {
                getContext().getContentResolver().notifyChange(CURRENT, null);
                getContext().getContentResolver().notifyChange(FORECAST, null);
            }
        });
    }

    private static Reading load(SharedPreferences p) {
        if (!p.contains("updated_at")) return null;
        return new Reading(
                p.getFloat("temp_c", 0),
                p.getInt("code", 0),
                p.getFloat("high_c", 0),
                p.getFloat("low_c", 0),
                p.getBoolean("is_day", true),
                p.getLong("updated_at", 0),
                Double.longBitsToDouble(p.getLong("lat", 0)),
                Double.longBitsToDouble(p.getLong("lon", 0)));
    }

    private static void save(SharedPreferences.Editor e, Reading r) {
        e.putFloat("temp_c", r.tempC)
                .putInt("code", r.code)
                .putFloat("high_c", r.highC)
                .putFloat("low_c", r.lowC)
                .putBoolean("is_day", r.day)
                .putLong("updated_at", r.updatedAt)
                .putLong("lat", Double.doubleToRawLongBits(r.lat))
                .putLong("lon", Double.doubleToRawLongBits(r.lon));
    }

    @Override
    public String getType(Uri uri) {
        return "vnd.android.cursor.item/vnd." + AUTHORITY
                + ("/forecast".equals(uri.getPath()) ? ".forecast" : ".current");
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException("read only");
    }
}
