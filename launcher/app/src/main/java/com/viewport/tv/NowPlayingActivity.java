package com.viewport.tv;

import android.app.Activity;
import android.app.AppOpsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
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
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * now_playing_scene: the full-screen Now playing scene, opened by OK on Home's Now playing card. The cover flies out
 * of the card's art while the scene fades in over Home (the window is translucent); Back or Home flies it back into
 * the card. Everything on screen is drawn by {@link NowPlayingRenderer}, in one of three designs: Orbit, Tide and
 * Prism.
 *
 * Remote: Up or Back returns to Home, Down cycles the design (kept in preferences), Left and Right seek, OK plays or
 * pauses, holding OK opens the visual-sync control (kept in preferences), Channel Up and Down skip tracks.
 *
 * Privacy: the spectrum comes from a Visualizer on the output mix, which Android files under RECORD_AUDIO.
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

    private static final String PREFS = "now_playing_scene", SYNC_MS = "sync_ms", DESIGN = "design";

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
    /** Builds each track's sleeve, lettering and palette off the main and GL threads. */
    private final ExecutorService loader = Executors.newSingleThreadExecutor();

    private GLSurfaceView surface;
    private Visualizer vis;
    private MediaController controller;
    private AudioManager audio;
    private boolean closing, covered;

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override
        public void onMetadataChanged(MediaMetadata m) {
            applyMeta(m);
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState s) {
            gl.state = s;
        }

        @Override
        public void onSessionDestroyed() {
            close();
        }
    };

    /** The music stream's volume, polled: volume keys never reach the app, and the Visualizer's data is normalised. */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            int step = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            boolean quiet = step == 0 || audio.isStreamMute(AudioManager.STREAM_MUSIC);
            // Most travel in the low steps of the TV's 100-step scale, where it is usually listened to.
            gl.output = quiet ? 0 : (float) (1.48 * step / (step + 4.8));
            main.postDelayed(this, 100);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        gl = new NowPlayingRenderer(this, prefs().getInt(DESIGN, 0));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        audio = getSystemService(AudioManager.class);
        gl.delayMs = prefs().getInt(SYNC_MS, 60);
        float[] from = getIntent().getFloatArrayExtra(EXTRA_FROM);
        if (from != null && from.length == 4) {
            // Screen pixels to the scene's 1920x1080 design pixels.
            float k = 1920f / getResources().getDisplayMetrics().widthPixels;
            gl.flyFrom(from[0] * k, from[1] * k, from[2] * k, from[3] * k);
        }
        gl.onFirstFrame = () -> setCovered(true);
        // Once open, the scene is made opaque: while it is translucent, SurfaceFlinger composites Home under it on the
        // GPU every frame, as two 4K layers, and on this TV the spectrum then misses frames. Opaque, Home stops (as for
        // any app in front, but keeping its focus: TileRefresh.onStopUnderScene) and the scene is a single layer the
        // display scales without the GPU.
        gl.onEntered = () -> {
            if (!closing && Build.VERSION.SDK_INT >= 30) setTranslucent(false);
        };

        surface = new GLSurfaceView(this);
        surface.setEGLContextClientVersion(3);
        // An alpha channel, so Home shows through the scene while it fades in and out.
        surface.setEGLConfigChooser(8, 8, 8, 8, 0, 0);
        surface.getHolder().setFormat(PixelFormat.TRANSLUCENT);
        surface.setPreserveEGLContextOnPause(true);
        surface.setRenderer(gl);
        surface.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        setContentView(surface);
        surface.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        attachSession(getIntent().getStringExtra(EXTRA_PACKAGE));
        startVisualizer();
        // Until it has been found once, the sync control introduces itself.
        if (!prefs().getBoolean("sync_found", false))
            main.postDelayed(
                    () -> {
                        if (!closing && !syncOpen) gl.toast("HOLD OK FOR VISUAL SYNC");
                    },
                    1800);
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
        loader.shutdownNow();
        setCovered(false);
        super.onDestroy();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The visual sync the owner set here (60 ms unless changed), which Drift's lights follow too. */
    static int syncMs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(SYNC_MS, 60);
    }

    private void setCovered(boolean c) {
        if (c == covered) return;
        covered = c;
        if (host != null) host.artCovered(c);
    }

    /** Back puts the sync control away first, then returns to Home. */
    @Override
    public void onBackPressed() {
        if (syncOpen) closeSync();
        else close();
    }

    /** Flies the cover back into the Home card; the window goes once it has landed. */
    private void close() {
        if (closing) return;
        closing = true;
        // Home starts drawing again under the flight back; the scene stays nearly opaque for its first frames.
        if (Build.VERSION.SDK_INT >= 30) setTranslucent(true);
        gl.close(() -> {
            setCovered(false);
            // One more frame for Home to draw its art before this window, with the cover on top of it, goes.
            main.postDelayed(
                    () -> {
                        finish();
                        overridePendingTransition(0, 0);
                    },
                    32);
        });
    }

    /** OK held this long opens the visual-sync control instead of playing or pausing on release. */
    private static final long HOLD_OK_MS = 650;
    /** The sync control closes by itself after this long without a key. */
    private static final long SYNC_IDLE_MS = 5000;

    private long okDownAt = -1;
    private boolean okHeld, syncOpen;
    /** Where a run of seeks is heading: later presses add to it, so a slow session update can't pull it back. */
    private long seekTarget = -1, seekHeldSince;

    private final Runnable syncTimeout = this::closeSync;
    private final Runnable seekSettled = () -> seekTarget = -1;

    /**
     * Up and Back return to Home, the mirror of Down from Home. Down cycles the designs, once per press. Left and
     * Right seek in the track, faster the longer they are held. OK plays or pauses on release; held, or Info and
     * Menu, it opens the visual-sync control, where Left and Right move the spectrum's delay against the sound.
     */
    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (closing) return true;
        boolean first = e.getRepeatCount() == 0;
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER
                || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
        if (ok) {
            if (first) {
                okDownAt = e.getDownTime();
                okHeld = false;
            } else if (!okHeld && okDownAt >= 0 && e.getEventTime() - okDownAt >= HOLD_OK_MS) {
                okHeld = true;
                if (syncOpen) closeSync();
                else openSync();
            }
            return true;
        }
        if (syncOpen) return syncKey(code, first) || super.onKeyDown(code, e);
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
                if (first) close();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (first) nextDesign();
                return true;
            case KeyEvent.KEYCODE_INFO:
            case KeyEvent.KEYCODE_MENU:
                if (first) openSync();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                seekKey(code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ? 1 : -1, e);
                return true;
            default:
                break;
        }
        if (controller == null) return super.onKeyDown(code, e);
        switch (code) {
            case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                if (first) controller.getTransportControls().skipToNext();
                return true;
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                if (first) controller.getTransportControls().skipToPrevious();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (first) playPause();
                return true;
            default:
                return super.onKeyDown(code, e);
        }
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER
                || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
        if (!ok) return super.onKeyUp(code, e);
        boolean tap = okDownAt >= 0 && !okHeld && !e.isCanceled();
        okDownAt = -1;
        if (closing || !tap) return true;
        if (syncOpen) closeSync();
        else playPause();
        return true;
    }

    private void playPause() {
        if (controller == null) return;
        if (gl.playing()) controller.getTransportControls().pause();
        else controller.getTransportControls().play();
    }

    private void nextDesign() {
        int n = NowPlayingRenderer.DESIGNS.length;
        int design = Math.floorMod(gl.variant + 1, n);
        gl.variant = design;
        gl.toast(NowPlayingRenderer.DESIGNS[design].toUpperCase(java.util.Locale.ROOT) + "   " + (design + 1) + " / "
                + n);
        prefs().edit().putInt(DESIGN, design).apply();
    }

    // ---- seeking ----

    /**
     * ±10 s a press. A held key repeats after 450 ms, every 250 ms, and moves 30 s at a time after 1.8 s. The
     * target never leaves the track; a stream that can't seek says so once per press.
     */
    private long lastSeekAt;

    private void seekKey(int dir, KeyEvent e) {
        long now = SystemClock.uptimeMillis();
        if (e.getRepeatCount() == 0) seekHeldSince = now;
        else {
            long held = now - seekHeldSince;
            if (held < 450 || now - lastSeekAt < 250) return;
        }
        lastSeekAt = now;
        PlaybackState st = controller == null ? null : controller.getPlaybackState();
        MediaMetadata meta = controller == null ? null : controller.getMetadata();
        long duration = meta == null ? 0 : meta.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (st == null || (st.getActions() & PlaybackState.ACTION_SEEK_TO) == 0 || duration <= 0) {
            if (e.getRepeatCount() == 0) gl.toast("SEEKING UNAVAILABLE");
            return;
        }
        long from = seekTarget >= 0 ? seekTarget : position(st);
        long step = now - seekHeldSince >= 1800 ? 30_000 : 10_000;
        seekTarget = Math.max(0, Math.min(duration - 1000, from + dir * step));
        controller.getTransportControls().seekTo(seekTarget);
        gl.toast(clock(seekTarget) + "  /  " + clock(duration));
        main.removeCallbacks(seekSettled);
        main.postDelayed(seekSettled, 1200);
    }

    /** The session's position now: its last report moved on by the playback speed while playing. */
    private static long position(PlaybackState st) {
        long pos = st.getPosition();
        if (st.getState() == PlaybackState.STATE_PLAYING) {
            pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
        }
        return Math.max(0, pos);
    }

    private static String clock(long ms) {
        long s = ms / 1000;
        return s / 60 + ":" + String.format(java.util.Locale.ROOT, "%02d", s % 60);
    }

    // ---- visual sync ----

    private void openSync() {
        syncOpen = true;
        showSync();
        prefs().edit().putBoolean("sync_found", true).apply();
    }

    private void showSync() {
        gl.hold("\u2039   VISUAL SYNC   " + gl.delayMs + " MS   \u203A");
        main.removeCallbacks(syncTimeout);
        main.postDelayed(syncTimeout, SYNC_IDLE_MS);
    }

    /** Left and Right move the delay 20 ms (0 to 600); Down, Back, Info and Menu put the control away. */
    private boolean syncKey(int code, boolean first) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                gl.delayMs = Math.max(0, Math.min(600, gl.delayMs + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 20 : -20)));
                showSync();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_INFO:
            case KeyEvent.KEYCODE_MENU:
                if (first) closeSync();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (first) {
                    closeSync();
                    close();
                }
                return true;
            default:
                return false;
        }
    }

    /** Saves the delay; the message fades by itself. */
    private void closeSync() {
        if (!syncOpen) return;
        syncOpen = false;
        main.removeCallbacks(syncTimeout);
        prefs().edit().putInt(SYNC_MS, gl.delayMs).apply();
        gl.toast("VISUAL SYNC   " + gl.delayMs + " MS");
    }

    // ---- the session ----

    /** Follows {@code pkg}'s session, else the playing one (Spotify first); without one the scene closes at once. */
    private void attachSession(String pkg) {
        try {
            List<MediaController> list = getSystemService(MediaSessionManager.class)
                    .getActiveSessions(new ComponentName(this, MediaListenerService.class));
            for (MediaController c : list) {
                if (c.getPackageName().equals(pkg)) {
                    controller = c;
                    break;
                }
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
        applyMeta(controller.getMetadata());
    }

    /** Each new recording replaces the scene's track once its sleeve is built; refreshes of the same one are dropped. */
    private void applyMeta(MediaMetadata m) {
        if (m == null) return;
        loader.execute(() -> {
            NowPlayingTrack track = new NowPlayingTrack(this, m);
            if (!track.matches(gl.next)) gl.next = track;
        });
    }

    // ---- the equalizer ----

    /**
     * The permission is granted and its app-op is ignore (as build-and-install leaves it) or foreground (as Android
     * resets it at boot); errored or default means it was turned off, so the equalizer stays off.
     */
    private boolean audioAllowed() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            return false;
        AppOpsManager ops = getSystemService(AppOpsManager.class);
        if (ops == null) return false;
        int mode = Build.VERSION.SDK_INT >= 29
                ? ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_RECORD_AUDIO, Process.myUid(), getPackageName())
                : ops.checkOpNoThrow(AppOpsManager.OPSTR_RECORD_AUDIO, Process.myUid(), getPackageName());
        // A foreground mode is reported as allowed while this activity is in front.
        return mode == AppOpsManager.MODE_IGNORED
                || mode == AppOpsManager.MODE_FOREGROUND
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
            vis.setDataCaptureListener(
                    new Visualizer.OnDataCaptureListener() {
                        @Override
                        public void onWaveFormDataCapture(Visualizer v, byte[] w, int rate) {}

                        @Override
                        public void onFftDataCapture(Visualizer v, byte[] fft, int rate) {
                            gl.fft(fft);
                        }
                    },
                    Visualizer.getMaxCaptureRate(),
                    false,
                    true);
            vis.setEnabled(true);
        } catch (RuntimeException t) {
            Log.w(TAG, "visualizer", t);
        }
    }

    /** The intent that opens the scene with the cover flying out of {@code from}: {cx, cy, size, corner} in screen pixels. */
    static Intent intent(Context ctx, String pkg, float[] from) {
        return new Intent(ctx, NowPlayingActivity.class)
                .putExtra(EXTRA_PACKAGE, pkg)
                .putExtra(EXTRA_FROM, from);
    }

    /** The intent that opens the scene from a view showing the art: the cover flies out of it. */
    static Intent intent(Context ctx, String pkg, View art) {
        int[] at = new int[2];
        art.getLocationOnScreen(at);
        float w = art.getWidth() * art.getScaleX();
        float r =
                Math.min(10 * ctx.getResources().getDisplayMetrics().density, art.getWidth() * 0.12f) * art.getScaleX();
        return new Intent(ctx, NowPlayingActivity.class)
                .putExtra(EXTRA_PACKAGE, pkg)
                .putExtra(EXTRA_FROM, new float[] {at[0] + w / 2, at[1] + art.getHeight() * art.getScaleY() / 2, w, r});
    }
}
