package com.viewport.tv;

import android.content.Context;
import android.content.res.Resources;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import org.json.JSONObject;

/**
 * The picture and weather keys (gallery_seconds, gallery_calm_motion, gallery_weather*, liquid_glass,
 * input_labels): config.xml defaults overlaid by the theme's config.json.
 */
final class GalleryConfig {
    /** Seconds each Home picture stays before the next, 30 to 600. */
    final int gallerySeconds;
    /** gallery_weather: Up climbs to the forecast, and the slideshow visits it by itself. */
    boolean weather;
    /** Automatic picture changes between visits, and a visit's length in picture intervals. */
    int weatherEvery, weatherPictures;
    /** gallery_calm_motion: crossfades only, for a TV that stutters. */
    final boolean calmMotion;
    /** liquid_glass: the launcher's popups drawn as clear glass (LiquidGlass). */
    boolean liquidGlass;
    /** Port label ("HDMI 4") to {tag, device}; either may be empty. */
    final Map<String, String[]> inputLabels;

    private GalleryConfig(int gallerySeconds, boolean calmMotion, Map<String, String[]> inputLabels) {
        this.gallerySeconds = gallerySeconds;
        this.calmMotion = calmMotion;
        this.inputLabels = inputLabels;
    }

    static GalleryConfig load(Context ctx) {
        Resources res = ctx.getResources();
        JSONObject json = Config.overlay(ctx);
        GalleryConfig g = parse(
                json,
                res.getInteger(R.integer.gallery_seconds),
                res.getBoolean(R.bool.gallery_calm_motion),
                res.getString(R.string.input_labels));
        g.weatherSettings(
                json,
                res.getBoolean(R.bool.gallery_weather),
                res.getInteger(R.integer.gallery_weather_every),
                res.getInteger(R.integer.gallery_weather_pictures));
        g.liquidGlass = json != null
                ? bool(json, "liquid_glass", res.getBoolean(R.bool.liquid_glass))
                : res.getBoolean(R.bool.liquid_glass);
        return g;
    }

    /** Invalid counts fall back to the resource defaults, as for gallery_seconds. */
    void weatherSettings(JSONObject json, boolean enabled, int every, int pictures) {
        weather = json == null ? enabled : bool(json, "gallery_weather", enabled);
        weatherEvery = json == null ? every : integer(json, "gallery_weather_every", every, 2, 50);
        weatherPictures = json == null ? pictures : integer(json, "gallery_weather_pictures", pictures, 1, 10);
    }

    /** All gallery planes share the same motion policy, including Home and the sky. */
    boolean spatialMotion() {
        return !calmMotion && Fx.live() && android.animation.ValueAnimator.areAnimatorsEnabled();
    }

    /** Merge the optional theme over the built-in defaults. */
    static GalleryConfig parse(JSONObject json, int seconds, boolean calm, String labelsText) {
        JSONObject labels = null;
        try {
            if (!labelsText.trim().isEmpty()) labels = new JSONObject(labelsText);
        } catch (Exception ignored) {
            // no labels
        }
        if (json != null) {
            seconds = integer(json, "gallery_seconds", seconds, 30, 600);
            calm = bool(json, "gallery_calm_motion", calm);
            JSONObject l = json.optJSONObject("input_labels");
            if (l != null) labels = l;
        }
        return new GalleryConfig(Math.max(30, Math.min(600, seconds)), calm, inputLabels(labels));
    }

    /** {"HDMI 4": {"tag": "eARC", "device": "Soundbar"}} or {"HDMI 4": "eARC"}; keys compared case-insensitively. */
    static Map<String, String[]> inputLabels(JSONObject o) {
        if (o == null) return Collections.emptyMap();
        Map<String, String[]> out = new HashMap<>();
        for (Iterator<String> it = o.keys(); it.hasNext(); ) {
            String key = it.next();
            Object v = o.opt(key);
            String tag = "", device = "";
            if (v instanceof String) {
                tag = ((String) v).trim();
            } else if (v instanceof JSONObject) {
                tag = ((JSONObject) v).optString("tag", "").trim();
                device = ((JSONObject) v).optString("device", "").trim();
            }
            if (!key.trim().isEmpty() && (!tag.isEmpty() || !device.isEmpty())) {
                out.put(key.trim().toLowerCase(java.util.Locale.ROOT), new String[] {tag, device});
            }
        }
        return out;
    }

    /** The {tag, device} for a port label such as "HDMI 4", or null. */
    String[] inputLabel(String port) {
        return port == null ? null : inputLabels.get(port.trim().toLowerCase(java.util.Locale.ROOT));
    }

    private static boolean bool(JSONObject o, String key, boolean fallback) {
        Object v = o.opt(key);
        return v instanceof Boolean ? (Boolean) v : fallback;
    }

    private static int integer(JSONObject o, String key, int fallback, int min, int max) {
        Object v = o.opt(key);
        if (!(v instanceof Number)) return fallback;
        int i = ((Number) v).intValue();
        return i < min || i > max ? fallback : i;
    }
}
