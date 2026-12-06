package com.viewport.tv;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * now_playing: the media session worth showing on Home and in the gallery. Reads the active sessions through
 * {@link MediaListenerService} (the owner grants it over ADB), follows each one with a MediaController callback and
 * picks the one playing, Spotify first, else the one paused last. Album art comes only from the session itself: a
 * bitmap, or a content:// or android.resource:// URI; never the network. Each track's art is scaled down and a
 * blurred tint made from it once, off the main thread, and kept until the track changes.
 *
 * Runs only between {@link #start} and {@link #stop} (Home's onStart and onStop): nothing in the background.
 */
final class NowPlaying {
    private static final String TAG = "Viewport.NowPlaying";
    static final String SPOTIFY = "com.spotify.tv.android";
    private static final int ART_PX = 160;

    /** One track as the cards show it. Bitmaps are small (ART_PX) and shared by every card. */
    static final class Track {
        final String key, pkg, title, artist;
        final long durationMs;
        Bitmap art, tint;

        Track(String key, String pkg, String title, String artist, long durationMs) {
            this.key = key;
            this.pkg = pkg;
            this.title = title;
            this.artist = artist;
            this.durationMs = durationMs;
        }
    }

    interface Listener {
        /** Something changed: the track, its art, or play/pause. Read the state back from the source. */
        void onMediaChanged();
    }

    private final Context app;
    private final MediaSessionManager msm;
    private final ComponentName listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<Listener> listeners = new ArrayList<>();
    private final List<MediaController> controllers = new ArrayList<>();
    private final List<MediaController.Callback> callbacks = new ArrayList<>();
    private final long recentMs;
    private boolean started, warned;

    private MediaController current;
    private Track track;
    private PlaybackState state;
    /** elapsedRealtime when the shown session stopped playing (or 0 while it plays). */
    private long pausedAt;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged = this::setControllers;

    NowPlaying(Context ctx, long recentMs) {
        app = ctx.getApplicationContext();
        msm = app.getSystemService(MediaSessionManager.class);
        listener = new ComponentName(app, MediaListenerService.class);
        this.recentMs = recentMs;
    }

    // ---- lifecycle ----

    void start() {
        if (started || msm == null) return;
        try {
            msm.addOnActiveSessionsChangedListener(sessionsChanged, listener, handler);
            started = true;
            setControllers(msm.getActiveSessions(listener));
            // Back on Home with something paused not long ago: show it again for a moment, OK resumes it.
            if (track != null && !playing() && state != null
                    && SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime() < recentMs) {
                pausedAt = SystemClock.elapsedRealtime();
                notifyListeners();
            }
        } catch (SecurityException e) {
            if (!warned) Log.w(TAG, "no notification listener access: cmd notification allow_listener " + listener.flattenToString());
            warned = true;
        }
    }

    void stop() {
        if (!started) return;
        started = false;
        try {
            msm.removeOnActiveSessionsChangedListener(sessionsChanged);
        } catch (RuntimeException ignored) {
            // already gone
        }
        setControllers(null);
    }

    void close() {
        stop();
        worker.shutdownNow();
    }

    void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void notifyListeners() {
        for (Listener l : new ArrayList<>(listeners)) l.onMediaChanged();
    }

    // ---- sessions ----

    private void setControllers(List<MediaController> list) {
        for (int i = 0; i < controllers.size(); i++) controllers.get(i).unregisterCallback(callbacks.get(i));
        controllers.clear();
        callbacks.clear();
        if (list != null && started) {
            for (MediaController c : list) {
                if (app.getPackageName().equals(c.getPackageName())) continue;
                MediaController.Callback cb = new MediaController.Callback() {
                    @Override public void onPlaybackStateChanged(PlaybackState s) { choose(); }
                    @Override public void onMetadataChanged(MediaMetadata m) { choose(); }
                    @Override public void onSessionDestroyed() { choose(); }
                };
                c.registerCallback(cb, handler);
                controllers.add(c);
                callbacks.add(cb);
            }
        }
        choose();
    }

    static boolean isPlaying(PlaybackState s) {
        if (s == null) return false;
        switch (s.getState()) {
            case PlaybackState.STATE_PLAYING:
            case PlaybackState.STATE_BUFFERING:
            case PlaybackState.STATE_CONNECTING:
            case PlaybackState.STATE_FAST_FORWARDING:
            case PlaybackState.STATE_REWINDING:
            case PlaybackState.STATE_SKIPPING_TO_NEXT:
            case PlaybackState.STATE_SKIPPING_TO_PREVIOUS:
            case PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM:
                return true;
            default:
                return false;
        }
    }

    /** Playing beats paused, Spotify beats other apps, then the session that changed last. */
    private void choose() {
        MediaController best = null;
        int bestScore = -1;
        long bestTime = -1;
        for (MediaController c : controllers) {
            MediaMetadata m = c.getMetadata();
            if (m == null || TextUtils.isEmpty(title(m))) continue;
            PlaybackState s = c.getPlaybackState();
            if (s != null && s.getState() == PlaybackState.STATE_ERROR) continue;
            int score = (isPlaying(s) ? 2 : 0) + (SPOTIFY.equals(c.getPackageName()) ? 1 : 0);
            long time = s == null ? 0 : s.getLastPositionUpdateTime();
            if (score > bestScore || score == bestScore && time > bestTime) {
                best = c;
                bestScore = score;
                bestTime = time;
            }
        }
        boolean wasPlaying = playing();
        current = best;
        state = best == null ? null : best.getPlaybackState();
        Track t = best == null ? null : trackOf(best);
        boolean nowPlaying = playing();
        if (nowPlaying) pausedAt = 0;
        else if (wasPlaying) pausedAt = SystemClock.elapsedRealtime();
        // First seen already paused: it stopped about when it last reported its position.
        else if (pausedAt == 0) pausedAt = Math.max(1, state == null ? 1 : state.getLastPositionUpdateTime());
        if (t == null) {
            track = null;
        } else if (track == null || !track.key.equals(t.key)) {
            track = t;
            loadArt(t, best.getMetadata());
        } else if (track.art == null) {
            loadArt(track, best.getMetadata());   // the art often arrives in a second metadata update
        }
        notifyListeners();
    }

    private static String title(MediaMetadata m) {
        String t = m.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (TextUtils.isEmpty(t)) t = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        if (TextUtils.isEmpty(t) && m.getDescription() != null && m.getDescription().getTitle() != null) {
            t = m.getDescription().getTitle().toString();
        }
        return t;
    }

    private static Track trackOf(MediaController c) {
        MediaMetadata m = c.getMetadata();
        String title = title(m);
        String artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if (TextUtils.isEmpty(artist)) artist = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        if (TextUtils.isEmpty(artist)) artist = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        if (artist == null) artist = "";
        String album = m.getString(MediaMetadata.METADATA_KEY_ALBUM);
        String key = c.getPackageName() + '\n' + title + '\n' + artist + '\n' + album;
        return new Track(key, c.getPackageName(), title, artist, Math.max(0, m.getLong(MediaMetadata.METADATA_KEY_DURATION)));
    }

    // ---- art ----

    private void loadArt(Track t, MediaMetadata m) {
        Bitmap bmp = null;
        for (String k : new String[]{MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
            bmp = m.getBitmap(k);
            if (bmp != null) break;
        }
        Uri uri = null;
        if (bmp == null) {
            for (String k : new String[]{MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI,
                    MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI}) {
                String s = m.getString(k);
                if (TextUtils.isEmpty(s)) continue;
                Uri u = Uri.parse(s);
                // Local only: the launcher has no network, and must not ask anything else to fetch for it.
                if (ContentResolver.SCHEME_CONTENT.equals(u.getScheme())
                        || ContentResolver.SCHEME_ANDROID_RESOURCE.equals(u.getScheme())) {
                    uri = u;
                    break;
                }
            }
        }
        if (bmp == null && uri == null) return;
        Bitmap source = bmp;
        Uri from = uri;
        worker.execute(() -> {
            Bitmap art = null, tint = null;
            try {
                Bitmap src = source != null ? source : decode(from);
                if (src != null) {
                    art = scale(src);
                    tint = Fx.softBlur(art, 48f);
                }
            } catch (Throwable e) {
                Log.w(TAG, "album art unreadable", e);
            }
            Bitmap a = art, b = tint;
            handler.post(() -> {
                if (a == null || track != t) return;
                t.art = a;
                t.tint = b;
                notifyListeners();
            });
        });
    }

    private Bitmap decode(Uri uri) throws java.io.IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = app.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, o);
        }
        int sample = 1;
        while (Math.min(o.outWidth, o.outHeight) / (sample * 2) >= ART_PX) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        try (InputStream in = app.getContentResolver().openInputStream(uri)) {
            return BitmapFactory.decodeStream(in, null, d);
        }
    }

    /** A square, software ARGB copy at ART_PX (centre-cropped), so softBlur can read its pixels. */
    private static Bitmap scale(Bitmap src) {
        Bitmap soft = src;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && src.getConfig() == Bitmap.Config.HARDWARE) {
            soft = src.copy(Bitmap.Config.ARGB_8888, false);
        }
        int side = Math.min(soft.getWidth(), soft.getHeight());
        Bitmap square = side == soft.getWidth() && side == soft.getHeight() ? soft
                : Bitmap.createBitmap(soft, (soft.getWidth() - side) / 2, (soft.getHeight() - side) / 2, side, side);
        Bitmap out = Bitmap.createScaledBitmap(square, ART_PX, ART_PX, true);
        if (out.getConfig() != Bitmap.Config.ARGB_8888) out = out.copy(Bitmap.Config.ARGB_8888, false);
        return out;
    }

    // ---- state for the cards ----

    Track track() {
        return track;
    }

    boolean playing() {
        return isPlaying(state);
    }

    /** elapsedRealtime when the shown track stopped playing; 0 while it plays. */
    long pausedAt() {
        return pausedAt;
    }

    /** Where playback is now, in ms, counting on from the session's last report while it plays. */
    long positionMs() {
        if (state == null) return 0;
        long pos = state.getPosition();
        if (state.getState() == PlaybackState.STATE_PLAYING) {
            pos += (long) ((SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime()) * state.getPlaybackSpeed());
        }
        long d = track == null ? 0 : track.durationMs;
        return Math.max(0, d > 0 ? Math.min(d, pos) : pos);
    }

    /** 0..1 through the track, or -1 when the session gives no duration. */
    float progress() {
        if (track == null || track.durationMs <= 0) return -1f;
        return Math.min(1f, positionMs() / (float) track.durationMs);
    }

    // ---- controls ----

    void playPause() {
        if (current == null) return;
        if (playing()) current.getTransportControls().pause();
        else current.getTransportControls().play();
    }

    /** True while a media app has a session to send controls to, playing or paused. */
    boolean hasSession() {
        return current != null;
    }

    void next() {
        if (current != null) current.getTransportControls().skipToNext();
    }

    void previous() {
        if (current != null) current.getTransportControls().skipToPrevious();
    }

    /** Opens the app that is playing: its own now-playing screen when the session names one, else its main screen. */
    boolean openApp(Context ctx) {
        if (current == null) return false;
        PendingIntent pi = current.getSessionActivity();
        if (pi != null) {
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    ActivityOptions o = ActivityOptions.makeBasic();
                    o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                    pi.send(ctx, 0, null, null, null, null, o.toBundle());
                } else {
                    pi.send();
                }
                return true;
            } catch (PendingIntent.CanceledException | RuntimeException e) {
                Log.w(TAG, "session activity refused, opening the app instead", e);
            }
        }
        String pkg = current.getPackageName();
        Intent i = ctx.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        try {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "could not open " + pkg, e);
            return false;
        }
    }
}
