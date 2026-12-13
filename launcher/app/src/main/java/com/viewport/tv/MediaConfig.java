package com.viewport.tv;

import android.content.Context;
import android.content.res.Resources;

import org.json.JSONObject;

/**
 * The now_playing keys: config.xml defaults overlaid by the theme's config.json, beside {@link GalleryConfig}.
 */
final class MediaConfig {
    /** Home's music pill and the Now playing scene (needs the MediaListenerService grant). */
    final boolean nowPlaying;
    /** A session paused within this many minutes still counts as the track to show. */
    final int recentMinutes;

    private MediaConfig(boolean nowPlaying, int recent) {
        this.nowPlaying = nowPlaying;
        this.recentMinutes = recent;
    }

    static MediaConfig load(Context ctx) {
        Resources res = ctx.getResources();
        JSONObject json = Config.overlay(ctx);
        boolean card = res.getBoolean(R.bool.now_playing);
        int recent = res.getInteger(R.integer.now_playing_recent_minutes);
        if (json != null) {
            card = bool(json, "now_playing", card);
            recent = integer(json, "now_playing_recent_minutes", recent, 0, 240);
        }
        return new MediaConfig(card, Math.max(0, recent));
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
