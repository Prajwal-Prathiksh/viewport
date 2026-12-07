package com.viewport.tv;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AppOpsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.audiofx.Visualizer;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.util.List;

/**
 * now_playing_scene: the full-screen Now playing scene, opened by OK on Home's Now playing card. The cover flies out
 * of the card's art and turns once in 3D while the scene fades in over Home (the window is translucent); Back plays it
 * in reverse into the card. The moving parts are drawn by {@link NowPlayingRenderer}; the text sits in
 * {@link NowPlayingText} above it.
 *
 * Remote: OK plays or pauses, Left and Right seek (hold to scrub), Up and Down move the equalizer later or earlier
 * against the sound (kept in preferences), Channel Up and Down skip tracks.
 *
 * Privacy: the equalizer reads the output mix through a Visualizer, which Android files under RECORD_AUDIO.
 * build-and-install grants the permission with its app-op set to {@code ignore}, but Android resets the uid's mode to
 * {@code foreground} at every boot, and an app cannot set it back. So the guarantee that no microphone is read is the
 * code's: nothing in the launcher opens one, and CI fails a build that names AudioRecord, MediaRecorder or
 * SpeechRecognizer. The Visualizer starts unless the permission is missing or its app-op is {@code errored} or
 * {@code default}.
 */
public class NowPlayingActivity extends Activity {
    static final String TAG = "Viewport.NowPlayingScene";
    /** The session to show (a package name); the first playing one, Spotify first, when missing. */
    static final String EXTRA_PACKAGE = "package";
    /** float[]{centre x, centre y, size, corner radius} of the Home card's art, in screen pixels. */
    static final String EXTRA_FROM = "from";
    /** The Home card's glass: left, top, width, height and corner radius in screen pixels; the scene grows out of it. */
    static final String EXTRA_CARD = "card";
    private static final String PREFS = "now_playing_scene", SYNC_MS = "sync_ms";

    /** Home's side of the flight; set by MainActivity before it starts the scene, main thread only. */
    interface Host {
        /** The scene's cover is over the card's art (true) or has landed back on it (false). */
        void artCovered(boolean covered);
    }

    static Host host;

    /** The resumed scene, or null; main thread. HomeKeyService runs in this process and asks it. */
    private static NowPlayingActivity resumed;

    /** True while a scene is resumed and not already closing; main thread. */
    static boolean inFront() {
        return resumed != null && !resumed.closing;
    }

    /** The remote's Home key, caught by HomeKeyService: the same flight back into Home's card as Back. */
    static void closeFromHomeKey() {
        if (resumed != null) resumed.close();
    }

    private NowPlayingRenderer gl;
    private final Handler main = new Handler(Looper.getMainLooper());
    private GLSurfaceView surface;
    private NowPlayingText words;
    private Visualizer vis;
    private MediaController controller;
    private Bitmap shownArt;
    private AudioManager audio;
    private boolean closing, covered;

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { applyMeta(m); }
        @Override public void onPlaybackStateChanged(PlaybackState s) { gl.state = s; showPaused(isPaused(s)); }
        @Override public void onSessionDestroyed() { close(); }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            words.setTimes(gl.position(), gl.duration);
            int v = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            boolean muted = audio.isStreamMute(AudioManager.STREAM_MUSIC);
            // The Visualizer's data is normalised, so the loudness comes from the volume. Volume steps are about equal
            // steps in decibels: 1.5 dB a step, full height at 10 (the usual listening level), a faint ripple at 1.
            gl.volume = muted || v == 0 ? 0f : (float) Math.pow(10, 1.5 * (Math.min(v, 10) - 10) / 20.0);
            words.setVolume(v, muted);
            main.postDelayed(this, 100);
        }
    };

    /** Keeps the text's fade in step with the GL scene's while the cover flies; idle once it has settled. */
    private final Choreographer.FrameCallback fadeText = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            long ms = SystemClock.uptimeMillis();
            words.setAlpha(gl.wordsFade(gl.appear(ms)));
            if (!gl.settled(ms) || closing) Choreographer.getInstance().postFrameCallback(this);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        gl = new NowPlayingRenderer(getAssets());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        audio = getSystemService(AudioManager.class);
        gl.delayMs = prefs().getInt(SYNC_MS, 60);
        float[] from = getIntent().getFloatArrayExtra(EXTRA_FROM);
        if (from != null && from.length == 4) {
            // Screen pixels to the scene's 1920x1080 design pixels.
            float k = 1920f / getResources().getDisplayMetrics().widthPixels;
            gl.flyFrom(from[0] * k, from[1] * k, from[2] * k, from[3] * k);
        }
        float[] card = getIntent().getFloatArrayExtra(EXTRA_CARD);
        if (card != null && card.length == 5) {
            float k = 1920f / getResources().getDisplayMetrics().widthPixels;
            gl.growFrom(card[0] * k, card[1] * k, card[2] * k, card[3] * k, card[4] * k);
        }
        gl.onFirstFrame = () -> setCovered(true);

        FrameLayout root = new FrameLayout(this);
        surface = new GLSurfaceView(this);
        surface.setEGLContextClientVersion(3);
        // An alpha channel, so Home shows through the scene while it fades in and out.
        surface.setEGLConfigChooser(8, 8, 8, 8, 0, 0);
        surface.getHolder().setFormat(PixelFormat.TRANSLUCENT);
        surface.setPreserveEGLContextOnPause(true);
        surface.setRenderer(gl);
        surface.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        root.addView(surface, new FrameLayout.LayoutParams(-1, -1));
        words = new NowPlayingText(this);
        words.setSync(gl.delayMs, false);
        words.setAlpha(0);
        root.addView(words, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        attachSession(getIntent().getStringExtra(EXTRA_PACKAGE));
        startVisualizer();
        Choreographer.getInstance().postFrameCallback(fadeText);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = this;
        surface.onResume();
        main.post(tick);
    }

    @Override
    protected void onPause() {
        if (resumed == this) resumed = null;
        main.removeCallbacks(tick);
        surface.onPause();
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Left without Back (the Home button, an app on top): nothing flies back, so Home shows its art at once.
        if (!isFinishing()) finish();
        setCovered(false);
    }

    @Override
    protected void onDestroy() {
        if (vis != null) vis.release();
        if (controller != null) controller.unregisterCallback(cb);
        setCovered(false);
        super.onDestroy();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void setCovered(boolean c) {
        if (c == covered) return;
        covered = c;
        if (host != null) host.artCovered(c);
    }

    @Override
    public void onBackPressed() {
        close();
    }

    /** Flies the cover back into the Home card; the window goes once it has landed. */
    private void close() {
        if (closing) return;
        closing = true;
        main.removeCallbacks(sendSeek);
        gl.close(() -> {
            setCovered(false);
            // One more frame for Home to draw its art before this window, with the cover on top of it, goes.
            main.postDelayed(() -> {
                finish();
                overridePendingTransition(0, 0);
            }, 32);
        });
        Choreographer.getInstance().postFrameCallback(fadeText);
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (closing) return true;
        if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
            gl.delayMs = Math.max(0, Math.min(600, gl.delayMs + (code == KeyEvent.KEYCODE_DPAD_UP ? 20 : -20)));
            prefs().edit().putInt(SYNC_MS, gl.delayMs).apply();
            words.setSync(gl.delayMs, true);
            return true;
        }
        if (controller == null) return super.onKeyDown(code, e);
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (e.getRepeatCount() == 0) {
                    // The look changes at the press; the player's own state follows a moment later and agrees.
                    if (shownPaused) controller.getTransportControls().play();
                    else controller.getTransportControls().pause();
                    showPaused(!shownPaused);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                seekKey(code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1, e.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                if (e.getRepeatCount() == 0) {
                    if (code == KeyEvent.KEYCODE_CHANNEL_UP) controller.getTransportControls().skipToNext();
                    else controller.getTransportControls().skipToPrevious();
                }
                return true;
            default:
                return super.onKeyDown(code, e);
        }
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if ((code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) && scrubDir != 0) {
            long end = gl.position();
            scrubDir = 0;
            gl.previewSentAt = Long.MAX_VALUE;
            gl.previewPos = end;
            gl.endScrub();
            seekTarget = end;
            main.postDelayed(sendSeek, SETTLE_MS);
            return true;
        }
        return super.onKeyUp(code, e);
    }

    // ---- seeking ----

    /** How long the bar must rest after the last tap or release before the one seek is sent. */
    private static final long SETTLE_MS = 800;
    private long seekTarget = -1;
    private int scrubDir;
    private final Runnable sendSeek = () -> {
        if (controller == null || seekTarget < 0) return;
        controller.getTransportControls().seekTo(seekTarget);
        gl.previewSentAt = SystemClock.elapsedRealtime();
        seekTarget = -1;
    };

    /**
     * Seeking as on a phone: the song plays on where it was while the bar moves, and only once the bar has rested for
     * SETTLE_MS does a single seek go to the player. A tap moves the bar 10 s (it glides there); holding the key
     * slides it on the renderer's own clock, faster the longer it is held.
     */
    private void seekKey(int dir, int repeat) {
        if (repeat > 0) {
            if (scrubDir != 0) return;
            main.removeCallbacks(sendSeek);
            long base = seekTarget >= 0 ? seekTarget : gl.position();
            seekTarget = -1;
            scrubDir = dir;
            gl.scrub(base, dir);
            return;
        }
        long base = seekTarget >= 0 ? seekTarget : gl.position();
        long d = gl.duration;
        seekTarget = Math.max(0, Math.min(d > 0 ? d - 1000 : Long.MAX_VALUE, base + dir * 10_000L));
        gl.previewSentAt = Long.MAX_VALUE;
        gl.previewPos = seekTarget;
        words.setTimes(seekTarget, d);
        main.removeCallbacks(sendSeek);
        main.postDelayed(sendSeek, SETTLE_MS);
    }

    // ---- play and pause ----

    private boolean shownPaused;
    private ValueAnimator pauseAnim;

    /** Buffering after a play still counts as playing, so the look doesn't flicker grey while the player starts. */
    private static boolean isPaused(PlaybackState s) {
        return s == null || s.getState() == PlaybackState.STATE_PAUSED || s.getState() == PlaybackState.STATE_STOPPED
                || s.getState() == PlaybackState.STATE_NONE;
    }

    /** Eases the whole scene into or out of the paused look: grey, dimmer, the strings frozen, the text held. */
    private void showPaused(boolean p) {
        if (p == shownPaused) return;
        shownPaused = p;
        gl.paused = p;
        words.setFrozen(p);
        float from = pauseAnim == null ? (p ? 0 : 1) : (float) pauseAnim.getAnimatedValue();
        if (pauseAnim != null) pauseAnim.cancel();
        pauseAnim = ValueAnimator.ofFloat(from, p ? 1 : 0).setDuration(p ? 660 : 360);
        pauseAnim.addUpdateListener(a -> words.setPause((float) a.getAnimatedValue()));
        pauseAnim.start();
    }

    // ---- the session ----

    /** Follows {@code pkg}'s session, else the playing one (Spotify first); without one the scene closes at once. */
    private void attachSession(String pkg) {
        try {
            List<MediaController> list = getSystemService(MediaSessionManager.class)
                    .getActiveSessions(new ComponentName(this, MediaListenerService.class));
            for (MediaController c : list) {
                if (c.getPackageName().equals(pkg)) { controller = c; break; }
            }
            for (MediaController c : list) {
                if (controller == null && c.getPackageName().equals(NowPlaying.SPOTIFY)) controller = c;
            }
            if (controller == null && !list.isEmpty()) controller = list.get(0);
        } catch (SecurityException e) {
            Log.w(TAG, "no notification listener access");
        }
        if (controller == null) {
            finish();
            return;
        }
        controller.registerCallback(cb, main);
        gl.state = controller.getPlaybackState();
        showPaused(isPaused(gl.state));
        applyMeta(controller.getMetadata());
    }

    private void applyMeta(MediaMetadata m) {
        if (m == null) return;
        Bitmap art = null;
        for (String k : new String[]{MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
            art = m.getBitmap(k);
            if (art != null) break;
        }
        gl.duration = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (art != null && (shownArt == null || !art.sameAs(shownArt))) {
            shownArt = art;
            Bitmap soft = art.copy(Bitmap.Config.ARGB_8888, false);
            // The backdrop's blur: 48 px square, box-blurred three times; the GPU stretches it to the screen.
            gl.setArt(soft, Fx.softBlur(Bitmap.createScaledBitmap(soft, 384, 384, true), 41));
        }
        words.setTrack(m.getString(MediaMetadata.METADATA_KEY_TITLE), m.getString(MediaMetadata.METADATA_KEY_ARTIST),
                m.getString(MediaMetadata.METADATA_KEY_ALBUM), gl.color1());
    }

    // ---- the equalizer ----

    /**
     * The permission is granted and its app-op is ignore (as build-and-install leaves it) or foreground (as Android
     * resets it at boot); errored or default means it was turned off, so the equalizer stays off.
     */
    private boolean audioAllowed() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false;
        AppOpsManager ops = getSystemService(AppOpsManager.class);
        if (ops == null) return false;
        int mode = Build.VERSION.SDK_INT >= 29
                ? ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_RECORD_AUDIO, Process.myUid(), getPackageName())
                : ops.checkOpNoThrow(AppOpsManager.OPSTR_RECORD_AUDIO, Process.myUid(), getPackageName());
        // A foreground mode is reported as allowed while this activity is in front.
        return mode == AppOpsManager.MODE_IGNORED || mode == AppOpsManager.MODE_FOREGROUND
                || mode == AppOpsManager.MODE_ALLOWED;
    }

    private void startVisualizer() {
        if (!audioAllowed()) {
            Log.w(TAG, "equalizer off: RECORD_AUDIO not granted, or its app-op turned off (build-and-install)");
            return;
        }
        try {
            vis = new Visualizer(0);
            vis.setCaptureSize(Math.min(1024, Visualizer.getCaptureSizeRange()[1]));
            vis.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
            vis.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override public void onWaveFormDataCapture(Visualizer v, byte[] w, int rate) { }
                @Override public void onFftDataCapture(Visualizer v, byte[] fft, int rate) { gl.fft(fft); }
            }, Visualizer.getMaxCaptureRate(), false, true);
            vis.setEnabled(true);
        } catch (RuntimeException t) {
            Log.w(TAG, "visualizer", t);
        }
    }

    /**
     * The intent that opens the scene from the card whose art is {@code art}; {@code card} (its glass, with a corner
     * radius of {@code cardRadius} unscaled pixels) is where the scene grows from, or null to fade in without it.
     */
    static Intent intent(Context ctx, String pkg, View art, View card, float cardRadius) {
        int[] at = new int[2];
        art.getLocationOnScreen(at);
        float w = art.getWidth() * art.getScaleX();
        float r = Math.min(10 * ctx.getResources().getDisplayMetrics().density, art.getWidth() * 0.12f) * art.getScaleX();
        Intent i = new Intent(ctx, NowPlayingActivity.class)
                .putExtra(EXTRA_PACKAGE, pkg)
                .putExtra(EXTRA_FROM, new float[]{at[0] + w / 2, at[1] + art.getHeight() * art.getScaleY() / 2, w, r});
        if (card != null && card.getWidth() > 0) {
            int[] c = new int[2];
            card.getLocationOnScreen(c);   // includes the focus scale, as the card is drawn
            float s = card.getScaleX();
            i.putExtra(EXTRA_CARD, new float[]{c[0], c[1], card.getWidth() * s, card.getHeight() * card.getScaleY(), cardRadius * s});
        }
        return i;
    }
}
