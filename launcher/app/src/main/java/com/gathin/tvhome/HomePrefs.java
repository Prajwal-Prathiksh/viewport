package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;

import org.json.JSONObject;

/**
 * Launcher settings (the dock's third round button, launcher_settings_dock): the clock's 12 or 24 hours, °C or °F,
 * the city for sunrise and sunset, and the gallery's tone. config.xml gives the defaults, a theme's config.json
 * overrides them (clock_24h, weather_units, weather_city {name, lat, lon}, gallery_tone and its three limits), and
 * what the person picks in the panel is kept in the launcher's own preferences, over both.
 */
final class HomePrefs {
    static final String FILE = "launcher_settings";
    /** The preset city, and the one used when neither the theme nor the person names one. */
    static final String PRESET_NAME = "Greenwich, London";
    static final double PRESET_LAT = 51.477, PRESET_LON = -0.005;

    final boolean dockButton;
    /** The settings panel offers Appearance (launcher_settings_dock): the gallery follows it, not gallery_tone. */
    boolean appearanceOn;
    final int darkMaxLum, darkMaxHi, lightMinLum;
    /** night_palette: "ember" (built) or "moonlight" (later). */
    final String nightPalette;
    private final SharedPreferences prefs;
    /** The theme's values, which "reset" would go back to. */
    private final String themeClock, themeUnits, themeTone, themeCity, themeAppearance;
    private final double themeLat, themeLon;

    private HomePrefs(Context ctx, String clockFormat) {
        Resources res = ctx.getResources();
        JSONObject json = Config.overlay(ctx);
        prefs = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        boolean dock = res.getBoolean(R.bool.launcher_settings_dock);
        String units = res.getString(R.string.weather_units), tone = res.getString(R.string.gallery_tone);
        int dLum = res.getInteger(R.integer.gallery_dark_max_lum), dHi = res.getInteger(R.integer.gallery_dark_max_hi);
        int lLum = res.getInteger(R.integer.gallery_light_min_lum);
        String city = PRESET_NAME;
        double lat = PRESET_LAT, lon = PRESET_LON;
        String clock = clockFormat;
        String appearance = res.getString(R.string.appearance);
        String palette = res.getString(R.string.night_palette);
        if (json != null) {
            if (json.opt("launcher_settings_dock") instanceof Boolean) dock = json.optBoolean("launcher_settings_dock");
            if (json.opt("clock_24h") instanceof Boolean) clock = json.optBoolean("clock_24h") ? "24" : "12";
            units = json.optString("weather_units", units);
            tone = json.optString("gallery_tone", tone);
            appearance = json.optString("appearance", appearance);
            palette = json.optString("night_palette", palette);
            dLum = limit(json, "gallery_dark_max_lum", dLum);
            dHi = limit(json, "gallery_dark_max_hi", dHi);
            lLum = limit(json, "gallery_light_min_lum", lLum);
            JSONObject c = json.optJSONObject("weather_city");
            if (c != null && Cities.validLatLon(c.optDouble("lat", Double.NaN), c.optDouble("lon", Double.NaN))) {
                lat = c.optDouble("lat");
                lon = c.optDouble("lon");
                city = c.optString("name", "").trim();
                if (city.isEmpty()) city = Cities.coords(lat, lon);
            }
        }
        dockButton = dock;
        nightPalette = Look.MOONLIGHT.equalsIgnoreCase(palette.trim()) ? Look.MOONLIGHT : Look.EMBER;
        appearanceOn = dock;
        darkMaxLum = dLum;
        darkMaxHi = dHi;
        lightMinLum = lLum;
        themeClock = clock;
        themeUnits = "F".equalsIgnoreCase(units.trim()) ? "F" : "C";
        themeTone = GalleryTone.parse(tone);
        themeAppearance = appearance(appearance);
        themeCity = city;
        themeLat = lat;
        themeLon = lon;
    }

    static HomePrefs load(Context ctx, String clockFormat) {
        return new HomePrefs(ctx, clockFormat);
    }

    private static int limit(JSONObject o, String key, int fallback) {
        Object v = o.opt(key);
        return v instanceof Number && ((Number) v).intValue() >= 0 && ((Number) v).intValue() <= 100
                ? ((Number) v).intValue() : fallback;
    }

    /** "12", "24" or "system" (the TV's). */
    String clockFormat() {
        return prefs.getString("clock", themeClock);
    }

    void setClockFormat(String f) {
        prefs.edit().putString("clock", f).apply();
    }

    String units() {
        return prefs.getString("units", themeUnits);
    }

    void setUnits(String u) {
        prefs.edit().putString("units", "F".equals(u) ? "F" : "C").apply();
    }

    String tone() {
        return GalleryTone.parse(prefs.getString("tone", themeTone));
    }

    void setTone(String t) {
        prefs.edit().putString("tone", GalleryTone.parse(t)).apply();
    }

    String cityName() {
        return prefs.contains("lat") ? prefs.getString("city", "") : themeCity;
    }

    double lat() {
        return prefs.contains("lat") ? Double.longBitsToDouble(prefs.getLong("lat", 0)) : themeLat;
    }

    double lon() {
        return prefs.contains("lat") ? Double.longBitsToDouble(prefs.getLong("lon", 0)) : themeLon;
    }

    void setCity(String name, double lat, double lon) {
        prefs.edit().putString("city", name).putLong("lat", Double.doubleToRawLongBits(lat))
                .putLong("lon", Double.doubleToRawLongBits(lon)).apply();
    }

    static String appearance(String a) {
        String m = a == null ? "" : a.trim().toLowerCase(java.util.Locale.ROOT);
        return Look.NIGHT.equals(m) || Look.AUTO.equals(m) ? m : Look.DAY;
    }

    /** appearance: "day", "night" or "auto" (night from sunset to sunrise at the city). */
    String appearance() {
        return appearance(prefs.getString("appearance", themeAppearance));
    }

    void setAppearance(String a) {
        prefs.edit().putString("appearance", appearance(a)).apply();
    }

    /** True when Night is in force at {@code at} (Auto: between sunset and sunrise at the city). */
    boolean nightAt(long at) {
        String a = appearance();
        if (!Look.AUTO.equals(a)) return Look.NIGHT.equals(a);
        return GalleryTone.DARK.equals(galleryTone().now(at, java.time.ZoneId.systemDefault()));
    }

    /** Appearance is in use: the panel offers it, or the theme or config.xml asks for Night or Auto. */
    boolean appearanceUsed() {
        return appearanceOn || !Look.DAY.equals(appearance());
    }

    /** The gallery's filter for one side of the palette: Night's dark pictures, or all of them by day. */
    GalleryTone toneFor(boolean night) {
        return new GalleryTone(night ? GalleryTone.DARK : GalleryTone.ALL, darkMaxLum, darkMaxHi, lightMinLum, lat(), lon());
    }

    /**
     * The gallery's filter. With appearance on (anything but the theme's plain "day"), it follows it: Night shows
     * dark pictures only, Day all of them, Auto turns at sunset and sunrise. Otherwise gallery_tone, as before.
     * A folder or category filter would narrow the list before this one (both apply).
     */
    GalleryTone galleryTone() {
        String a = appearance();
        String mode = Look.NIGHT.equals(a) ? GalleryTone.DARK : Look.AUTO.equals(a) ? GalleryTone.AUTO
                : appearanceOn ? GalleryTone.ALL : tone();
        return new GalleryTone(mode, darkMaxLum, darkMaxHi, lightMinLum, lat(), lon());
    }
}
