package com.viewport.tv;

import android.content.Context;
import android.content.res.Resources;

import org.json.JSONObject;

import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * The gallery keys (wallpaper_blur, dock_buttons, gallery_*, input_labels): config.xml defaults overlaid by the
 * theme's config.json. Kept out of {@link Config} so the fork's keys stay in one file.
 */
final class GalleryConfig {
    final int wallpaperBlur;
    final int wallpaperDim;
    final boolean dockButtons;
    final boolean galleryMode;
    final int gallerySeconds;
    final boolean galleryIdle;
    /** gallery_weather: Up climbs to the forecast, and the slideshow visits it by itself. */
    boolean weather;
    /** Automatic picture changes between visits, and a visit's length in picture intervals. */
    int weatherEvery, weatherPictures;
    final boolean calmMotion;
    /** gallery_fit "cover": every picture fills the screen (cropped, a little above centre), never banded. */
    final boolean cover;
    /** gallery_legibility: a shade behind the gallery's text, as deep as the picture is bright (gallery.json lum/hi). */
    boolean legibility;
    /** liquid_glass: the dock band and the Now playing card drawn as clear glass (LiquidGlass). */
    boolean liquidGlass;
    /** wallpaper_blur_baked: Home's blur is painted into each picture once, never a live effect. */
    boolean blurBaked;
    /** gallery_light_pass: a soft band of light crosses the picture now and then (LightPass). */
    boolean lightPass;
    /** gallery_glass_clock: the gallery's clock as large glass digits (GlassClock). */
    boolean glassClock;
    /** liquid_glass_adaptive: the glass follows the picture behind it (GlassBackdrop). */
    boolean liquidGlassAdaptive;
    /** liquid_glass_shine: the top light drifts towards the focused item along the dock. */
    boolean liquidGlassShine;
    /** Port label ("HDMI 4") to {tag, device}; either may be empty. */
    final Map<String, String[]> inputLabels;

    private GalleryConfig(int wallpaperBlur, int wallpaperDim, boolean dockButtons, boolean galleryMode,
                          int gallerySeconds, boolean galleryIdle, boolean calmMotion, Map<String, String[]> inputLabels,
                          boolean cover) {
        this.cover = cover;
        this.wallpaperBlur = wallpaperBlur;
        this.wallpaperDim = wallpaperDim;
        this.dockButtons = dockButtons;
        this.galleryMode = galleryMode;
        this.gallerySeconds = gallerySeconds;
        this.galleryIdle = galleryIdle;
        this.calmMotion = calmMotion;
        this.inputLabels = inputLabels;
    }

    static GalleryConfig load(Context ctx) {
        Resources res = ctx.getResources();
        JSONObject json = Config.overlay(ctx);
        GalleryConfig g = parse(json, res.getInteger(R.integer.wallpaper_blur), res.getBoolean(R.bool.dock_buttons),
                res.getBoolean(R.bool.gallery_mode), res.getInteger(R.integer.gallery_seconds),
                res.getBoolean(R.bool.gallery_idle), res.getBoolean(R.bool.gallery_calm_motion),
                res.getString(R.string.input_labels), res.getString(R.string.gallery_fit));
        g.weatherSettings(json, res.getBoolean(R.bool.gallery_weather),
                res.getInteger(R.integer.gallery_weather_every), res.getInteger(R.integer.gallery_weather_pictures));
        g.legibility = json != null ? bool(json, "gallery_legibility", res.getBoolean(R.bool.gallery_legibility))
                : res.getBoolean(R.bool.gallery_legibility);
        g.glassClock = json != null ? bool(json, "gallery_glass_clock", res.getBoolean(R.bool.gallery_glass_clock))
                : res.getBoolean(R.bool.gallery_glass_clock);
        g.lightPass = json != null ? bool(json, "gallery_light_pass", res.getBoolean(R.bool.gallery_light_pass))
                : res.getBoolean(R.bool.gallery_light_pass);
        g.blurBaked = json != null ? bool(json, "wallpaper_blur_baked", res.getBoolean(R.bool.wallpaper_blur_baked))
                : res.getBoolean(R.bool.wallpaper_blur_baked);
        g.liquidGlass = json != null ? bool(json, "liquid_glass", res.getBoolean(R.bool.liquid_glass))
                : res.getBoolean(R.bool.liquid_glass);
        g.liquidGlassAdaptive = g.liquidGlass && (json != null
                ? bool(json, "liquid_glass_adaptive", res.getBoolean(R.bool.liquid_glass_adaptive))
                : res.getBoolean(R.bool.liquid_glass_adaptive));
        g.liquidGlassShine = g.liquidGlass && (json != null
                ? bool(json, "liquid_glass_shine", res.getBoolean(R.bool.liquid_glass_shine))
                : res.getBoolean(R.bool.liquid_glass_shine));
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

    /** Merge the optional theme over the built-in gallery defaults. */
    static GalleryConfig parse(JSONObject json, int blur, boolean dockButtons, boolean gallery, int seconds,
                               boolean idle, boolean calm, String labelsText, String fit) {
        int dim = 0;
        JSONObject labels = null;
        try {
            if (!labelsText.trim().isEmpty()) labels = new JSONObject(labelsText);
        } catch (Exception ignored) {
            // no labels
        }
        if (json != null) {
            blur = integer(json, "wallpaper_blur", blur, 0, 150);
            dim = integer(json, "wallpaper_dim", 0, 0, 90);
            dockButtons = bool(json, "dock_buttons", dockButtons);
            gallery = bool(json, "gallery_mode", gallery);
            seconds = integer(json, "gallery_seconds", seconds, 30, 600);
            idle = bool(json, "gallery_idle", idle);
            calm = bool(json, "gallery_calm_motion", calm);
            JSONObject l = json.optJSONObject("input_labels");
            if (l != null) labels = l;
            fit = json.optString("gallery_fit", fit);
        }
        return new GalleryConfig(Math.max(0, blur), dim, dockButtons, gallery, Math.max(30, Math.min(600, seconds)),
                idle, calm, inputLabels(labels), "cover".equalsIgnoreCase(fit == null ? "" : fit.trim()));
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
                out.put(key.trim().toLowerCase(java.util.Locale.ROOT), new String[]{tag, device});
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
