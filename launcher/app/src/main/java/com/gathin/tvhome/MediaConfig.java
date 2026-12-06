package com.gathin.tvhome;

import android.content.Context;
import android.content.res.Resources;

import org.json.JSONObject;

/**
 * The now_playing keys: config.xml defaults overlaid by the theme's config.json, beside {@link GalleryConfig}.
 */
final class MediaConfig {
    /** The Now playing card on Home (needs the MediaListenerService grant). */
    final boolean nowPlaying;
    /** The small Now playing card in the gallery. */
    final boolean nowPlayingGallery;
    /** Seconds the card stays after playback pauses or stops. */
    final int lingerSeconds;
    /** Back on Home within this many minutes of a pause, the card shows again for a moment. */
    final int recentMinutes;
    /** With gallery_idle: minutes idle on Home before the gallery while music plays (0 = the normal idle time). */
    final int galleryIdleMinutesPlaying;
    /** The Home card's look: "glass" (frosted card) or "bare" (art and text only, like the gallery's). */
    final boolean bare;
    /** now_playing_rule_top: the Home card laid out like the gallery's, its progress rule on top. */
    boolean ruleTop;

    private MediaConfig(boolean nowPlaying, boolean gallery, int linger, int recent, int idlePlaying, boolean bare) {
        this.bare = bare;
        this.nowPlaying = nowPlaying;
        this.nowPlayingGallery = gallery;
        this.lingerSeconds = linger;
        this.recentMinutes = recent;
        this.galleryIdleMinutesPlaying = idlePlaying;
    }

    boolean any() {
        return nowPlaying || nowPlayingGallery;
    }

    static MediaConfig load(Context ctx) {
        Resources res = ctx.getResources();
        JSONObject json = Config.overlay(ctx);
        MediaConfig mc = parse(json, res.getBoolean(R.bool.now_playing), res.getBoolean(R.bool.now_playing_gallery),
                res.getInteger(R.integer.now_playing_linger_seconds), res.getInteger(R.integer.now_playing_recent_minutes),
                res.getInteger(R.integer.gallery_idle_minutes_playing), res.getString(R.string.now_playing_style));
        mc.ruleTop = json != null ? bool(json, "now_playing_rule_top", res.getBoolean(R.bool.now_playing_rule_top))
                : res.getBoolean(R.bool.now_playing_rule_top);
        return mc;
    }

    static MediaConfig parse(JSONObject json, boolean card, boolean gallery, int linger, int recent, int idlePlaying,
                             String style) {
        if (json != null) {
            card = bool(json, "now_playing", card);
            gallery = bool(json, "now_playing_gallery", gallery);
            linger = integer(json, "now_playing_linger_seconds", linger, 0, 3600);
            recent = integer(json, "now_playing_recent_minutes", recent, 0, 240);
            idlePlaying = integer(json, "gallery_idle_minutes_playing", idlePlaying, 0, 240);
            style = json.optString("now_playing_style", style);
        }
        return new MediaConfig(card, gallery, Math.max(0, linger), Math.max(0, recent), Math.max(0, idlePlaying),
                "bare".equalsIgnoreCase(style == null ? "" : style.trim()));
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
