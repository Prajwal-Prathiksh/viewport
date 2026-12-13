package com.viewport.weather;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The one request this app makes: Open-Meteo's forecast for rounded coordinates. Nothing else is sent: no key, no
 * identifier, no cookie. Blocking; the provider calls it on its worker thread.
 */
final class OpenMeteo {
    static final String HOST = "api.open-meteo.com";
    private static final int TIMEOUT_MS = 10_000;
    private static final int MAX_BYTES = 64 * 1024;

    private OpenMeteo() {}

    /**
     * The forecast URL, local time and Celsius: the conditions now, the next 25 hours and the next 7 days, only the
     * fields the launcher draws. One request serves both the weather line (/current) and the weather level (/forecast).
     */
    static String url(double lat, double lon) {
        return String.format(
                Locale.ROOT,
                "https://" + HOST + "/v1/forecast?latitude=%.2f&longitude=%.2f"
                        + "&current=temperature_2m,apparent_temperature,weather_code,is_day"
                        + "&hourly=temperature_2m,weather_code,is_day&forecast_hours=25"
                        + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset"
                        + "&timezone=auto&forecast_days=7&temperature_unit=celsius",
                Policy.round(lat),
                Policy.round(lon));
    }

    /** A reply as a reading, stamped with now and the coordinates asked for. */
    static Reading parse(String body, double lat, double lon, long now) throws JSONException {
        JSONObject reply = new JSONObject(body);
        if (reply.optBoolean("error", false)) throw new JSONException(reply.optString("reason", "error"));
        JSONObject current = reply.getJSONObject("current");
        JSONObject daily = reply.getJSONObject("daily");
        float temp = (float) current.getDouble("temperature_2m");
        int code = current.getInt("weather_code");
        boolean day = current.getInt("is_day") == 1;
        float high = first(daily.getJSONArray("temperature_2m_max"), temp);
        float low = first(daily.getJSONArray("temperature_2m_min"), temp);
        return new Reading(temp, code, high, low, day, now, Policy.round(lat), Policy.round(lon));
    }

    /** Today's value, or the fallback when the array is empty or holds null. */
    private static float first(JSONArray a, float fallback) {
        if (a.length() == 0 || a.isNull(0)) return fallback;
        double v = a.optDouble(0, Double.NaN);
        return Double.isNaN(v) ? fallback : (float) v;
    }

    /** The reply body for these coordinates; parse it with {@link #parse}. */
    static String fetch(double lat, double lon) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url(lat, lon)).openConnection();
        try {
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "viewport-weather");
            int status = c.getResponseCode();
            if (status != 200) throw new IOException("HTTP " + status);
            try (InputStream in = c.getInputStream()) {
                return read(in);
            }
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0; ) {
            out.write(buf, 0, n);
            if (out.size() > MAX_BYTES) throw new IOException("reply too large");
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
