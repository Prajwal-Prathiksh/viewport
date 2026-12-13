package com.viewport.weather;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** When to fetch, and the coordinates to fetch for. Plain Java, so the JVM tests cover it. */
final class Policy {
    /** Greenwich, London: used until a query names a place. */
    static final double DEFAULT_LAT = 51.477, DEFAULT_LON = -0.005;
    /** A reading older than this is fetched again on the next query. */
    static final long MAX_AGE_MS = 30 * 60_000L;
    /** After a failed fetch, no new one for the same place for this long. */
    static final long BACKOFF_MS = 5 * 60_000L;

    private Policy() {}

    /** Two decimals (about 1 km): enough for weather, says less about where the TV is, and caches better. */
    static double round(double v) {
        // From the decimal text, half away from zero: -0.005 is -0.01 (Math.round on v * 100 gives -0.0).
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /** Valid coordinates, or false for NaN, infinity or out of range. */
    static boolean valid(double lat, double lon) {
        return !Double.isNaN(lat)
                && !Double.isNaN(lon)
                && !Double.isInfinite(lat)
                && !Double.isInfinite(lon)
                && Math.abs(lat) <= 90
                && Math.abs(lon) <= 180;
    }

    /** A query parameter as a number, or NaN when missing or not a number. */
    static double parse(String s) {
        if (s == null) return Double.NaN;
        try {
            double v = Double.parseDouble(s.trim());
            return Double.isInfinite(v) ? Double.NaN : v;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** The cache key for rounded coordinates: "51.48,-0.01". */
    static String key(double lat, double lon) {
        return String.format(Locale.ROOT, "%.2f,%.2f", round(lat), round(lon));
    }

    /**
     * The coordinates a query is for, rounded: the query's own when both are valid, else the last ones used, else
     * the default.
     */
    static double[] place(String latParam, String lonParam, double lastLat, double lastLon) {
        double lat = parse(latParam), lon = parse(lonParam);
        if (!valid(lat, lon)) {
            lat = lastLat;
            lon = lastLon;
        }
        if (!valid(lat, lon)) {
            lat = DEFAULT_LAT;
            lon = DEFAULT_LON;
        }
        return new double[] {round(lat), round(lon)};
    }

    /** The cached reading if it is for this place, else null (another city's weather is never shown). */
    static Reading forPlace(Reading cached, double lat, double lon) {
        return cached != null && key(cached.lat, cached.lon).equals(key(lat, lon)) ? cached : null;
    }

    /**
     * Whether a query for this place should start a fetch: no reading for it, or one older than {@link #MAX_AGE_MS}
     * (or from the future, a clock change), unless a fetch for the same place failed within {@link #BACKOFF_MS}.
     */
    static boolean needsFetch(Reading cached, double lat, double lon, long now, String failedKey, long failedAt) {
        if (key(lat, lon).equals(failedKey) && now - failedAt >= 0 && now - failedAt < BACKOFF_MS) return false;
        Reading r = forPlace(cached, lat, lon);
        if (r == null) return true;
        long age = now - r.updatedAt;
        return age < 0 || age >= MAX_AGE_MS;
    }
}
