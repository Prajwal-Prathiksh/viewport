package com.viewport.tv;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.session.PlaybackState;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.os.SystemClock;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Everything that moves in the Now playing scene, drawn by the GPU in 1920x1080 design pixels. The strings' geometry
 * is fixed: one static vertex buffer of (point, line, side) triples, whose vertex shader rebuilds every line's shape,
 * perspective and carrier wave from a history texture of spectrum rows. The backdrop is baked into a texture and
 * re-drawn only when the cover, the palette or the paused look changes.
 * Runs on the GLSurfaceView's render thread; the setters are called from the main and visualizer threads.
 */
final class NowPlayingRenderer implements GLSurfaceView.Renderer {
    static final int BANDS = 64, HIST = 48, PTS = 192;
    static final float COVER_X = 150, COVER_Y = 150, COVER = 470, TEXT_X = COVER_X + COVER + 110, PROG_Y = 560, RIGHT = 1770;

    private final float[] target = new float[BANDS];
    // Raw band levels in dB from the visualizer thread, timestamped, so the picture can be held back to meet the
    // sound: the soundbar plays the mix later than Android hands it to the Visualizer.
    private final float[][] frameDb = new float[32][BANDS];
    private final long[] frameAt = new long[32];
    private int frameN;
    private long usedAt;
    private final float[] ceil = new float[BANDS];
    private float globalCeil = 30, bassAvg, kick, meanDb;
    volatile int delayMs = 120;
    /** 0..1 from the TV's volume: the Visualizer's data is normalised, so loudness has to come from here. */
    volatile float volume = 1;
    /** A seek sent to the player and not yet confirmed: the bar shows it at once instead of jumping back. */
    volatile long previewPos = -1, previewSentAt = Long.MAX_VALUE;
    private volatile long scrubBase = -1, scrubAt;
    private volatile int scrubDir;
    private float shownF;
    /** The paused look, set from the main thread the moment OK is pressed; the scene eases into it on its own. */
    volatile boolean paused;
    private float pauseT, pauseE, sat = 1, dim = 1, bakedSat = -1;
    private double strClock;
    private long lastDrawMs;

    /** Starts a scrub from {@code base}: the position then runs on its own, faster the longer the key is held. */
    void scrub(long base, int dir) {
        scrubAt = SystemClock.uptimeMillis();
        scrubDir = dir;
        scrubBase = base;
    }

    void endScrub() { scrubBase = -1; }
    volatile PlaybackState state;
    volatile long duration;
    private volatile float[] c1 = rgb(0xFF8C7CFF), c2 = rgb(0xFF4FD1FF), c3 = rgb(0xFFFFC6E0);
    private volatile Bitmap pendingCover, pendingBlur;

    private final float[][] layer = new float[3][BANDS];
    private final FloatBuffer row = floats(PTS);
    /** The whole history on the CPU, uploaded in full each frame into the next of three textures (see draw). */
    private final FloatBuffer histCpu = floats(PTS * HIST);
    private final int[] histTex = new int[3];
    private int histIdx;
    private int head;
    private float squigAmp;
    private long changeAt = -100_000;
    private boolean hasArt, hasPrev;
    private int cur;

    private int quadVbo, strVbo, strIbo;
    private final int[] blurTex = new int[2], coverTex = new int[2];
    private Prog bg, str, cover, prog, blit, glow, meter;
    private float level;
    private int fbo, fboTex, bakedCur = -1;
    private float[] bakedC1;


    // ---- opening from the Home card, and closing back into it ----

    /** The flight: the cover leaves the Home card's art, turns once in 3D and lands as the big cover. */
    static final long OPEN_MS = 950, CLOSE_MS = 700;
    /** The Home card's art in design pixels (centre, size, corner radius); size < 0 when there is none to fly from. */
    private volatile float fromX, fromY, fromSize = -1, fromRad;
    private volatile long openAt = -1, closeAt = -1;
    private volatile Runnable onClosed;
    /** Run on the main thread once the first frame, with the cover still on the Home card's art, is drawn. */
    volatile Runnable onFirstFrame;
    private final android.os.Handler mainThread = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Where the flight starts, in the scene's 1920×1080 design pixels; main thread, before the first frame. */
    void flyFrom(float cx, float cy, float size, float radius) {
        fromX = cx;
        fromY = cy;
        fromRad = radius;
        fromSize = size;
    }

    /**
     * Plays the opening backwards from wherever it is, then runs {@code done} on the main thread (the activity
     * finishing): the cover lands on the Home card's art as this window fades to nothing.
     */
    void close(Runnable done) {
        long ms = SystemClock.uptimeMillis();
        float a = appear(ms);
        onClosed = done;
        closeAt = ms - Math.round((1 - a) * CLOSE_MS);
    }

    /** 0 (only Home showing) to 1 (the whole scene), from the open and close clocks; any thread. */
    float appear(long ms) {
        if (closeAt >= 0) return 1 - Math.min(1, Math.max(0, (ms - closeAt) / (float) CLOSE_MS));
        if (openAt < 0) return 0;
        return Math.min(1, Math.max(0, (ms - openAt) / (float) OPEN_MS));
    }

    private static float easeInOut(float t) {
        return t < 0.5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2;
    }

    /** How much of the scene shows at {@code appear}: it fades in around the middle of the flight. */
    static float fade(float appear) {
        return smooth(Math.max(0, Math.min(1, (appear - 0.12f) / 0.7f)));
    }

    /** True once the close has finished, or while nothing is flying. */
    boolean settled(long ms) {
        float a = appear(ms);
        return openAt >= 0 && (a >= 1 || a <= 0);
    }

    private static float smooth(float t) { return t * t * (3 - 2 * t); }

    // ---- inputs ----

    void fft(byte[] f) {
        int n = f.length / 2;
        for (int i = 0; i < BANDS; i++) {
            int a = (int) Math.max(1, Math.round(Math.pow(380, i / (double) BANDS)));
            int b = (int) Math.max(a + 1, Math.round(Math.pow(380, (i + 1) / (double) BANDS)));
            double sum = 0;
            for (int k = a; k < b && k < n; k++) sum = Math.max(sum, Math.hypot(f[2 * k], f[2 * k + 1]));
            db[i] = (float) (20 * Math.log10(sum + 1)) + 6f * i / BANDS;   // a gentle tilt: highs carry less energy
        }
        synchronized (frameDb) {
            int slot = frameN % frameDb.length;
            System.arraycopy(db, 0, frameDb[slot], 0, BANDS);
            frameAt[slot] = SystemClock.uptimeMillis();
            frameN++;
        }
    }

    private final float[] db = new float[BANDS], pick = new float[BANDS];

    /**
     * Turns the newest frame old enough for the delay into targets. Each band is scaled against its own recent
     * peak (a slow automatic gain), so a beat stands out against the song's own loudness instead of saturating;
     * below a floor of overall level everything falls to zero, so silence or a muted stream leaves the strings flat.
     */
    private void takeAudio(boolean on) {
        long want = SystemClock.uptimeMillis() - delayMs, at = -1;
        synchronized (frameDb) {
            for (int j = 0; j < frameDb.length && j < frameN; j++) {
                int slot = (frameN - 1 - j) % frameDb.length;
                if (frameAt[slot] <= want) { at = frameAt[slot]; System.arraycopy(frameDb[slot], 0, pick, 0, BANDS); break; }
            }
        }
        if (at < 0 || at == usedAt) {
            if (!on) java.util.Arrays.fill(target, 0);
            return;
        }
        usedAt = at;
        float mean = 0, max = 0;
        for (float v : pick) { mean += v; max = Math.max(max, v); }
        mean /= BANDS;
        meanDb = mean;
        globalCeil = Math.max(max, globalCeil - 0.08f);
        float gate = Math.max(0, Math.min(1, (mean - 12f) / 8f)) * volume * (on ? 1 : 0);
        float bass = 0;
        for (int i = 0; i < BANDS; i++) {
            ceil[i] = Math.max(pick[i], Math.max(ceil[i] - 0.05f, 24f));
            float c = Math.max(ceil[i], globalCeil - 9f);
            float v = Math.max(0, Math.min(1, (pick[i] - 16f) / (c - 16f)));
            v = v * v;                      // squared: quiet bands sink, peaks stand up
            target[i] = v * gate;
            if (i < 6) bass += target[i];
        }
        bass /= 6;
        // The kick: bass rising faster than its own running average.
        kick = Math.max(kick, Math.max(0, bass - bassAvg) * 2.5f);
        bassAvg += (bass - bassAvg) * 0.15f;
    }

    private volatile Bitmap lastCover, lastBlur;

    /** Hands a new cover to the render thread; {@code blur} is its pre-blurred thumbnail. Main thread. */
    void setArt(Bitmap art, Bitmap blur) {
        lastCover = art;
        lastBlur = blur;
        int[] p = palette(art);
        c1 = rgb(p[0]);
        c2 = rgb(p[1]);
        c3 = rgb(p[2]);
        pendingBlur = blur;
        pendingCover = art;
    }

    int color1() {
        float[] c = c1;
        return Color.rgb(c[0], c[1], c[2]);
    }

    private boolean playing() {
        PlaybackState s = state;
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    long position() {
        PlaybackState s = state;
        long sb = scrubBase;
        if (sb >= 0) {
            // 12 s of track per second held for the first 1.5 s, then 40 s per second.
            float t = (SystemClock.uptimeMillis() - scrubAt) / 1000f;
            float sec = t < 1.5f ? 12 * t : 18 + 40 * (t - 1.5f);
            long d = duration;
            return Math.max(0, Math.min(d > 0 ? d - 1000 : Long.MAX_VALUE, sb + scrubDir * (long) (sec * 1000)));
        }
        long pp = previewPos;
        if (pp >= 0) {
            long sent = previewSentAt;
            // Long.MAX_VALUE: chosen but not sent yet, so it holds however long the user takes.
            if (sent == Long.MAX_VALUE) return pp;
            boolean answered = s != null && s.getLastPositionUpdateTime() >= sent;
            if (!answered && SystemClock.elapsedRealtime() < sent + 3000) return pp;
            if (pp == previewPos) previewPos = -1;
        }
        if (s == null) return 0;
        long pos = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING) {
            pos += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
        }
        long d = duration;
        return Math.max(0, Math.min(d > 0 ? d : pos, pos));
    }

    // ---- GL ----

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        bg = new Prog(QUAD_VS, BG_FS);
        str = new Prog(STR_VS, STR_FS);
        cover = new Prog(QUAD_VS, COVER_FS);
        prog = new Prog(QUAD_VS, PROG_FS);
        blit = new Prog(QUAD_VS, BLIT_FS);
        glow = new Prog(QUAD_VS, GLOW_FS);
        meter = new Prog(QUAD_VS, METER_FS);
        quadVbo = buffer(GLES30.GL_ARRAY_BUFFER, floats(new float[]{0, 0, 1, 0, 0, 1, 1, 1}), 4);

        // The strings: (point, line, side) for each vertex, two per point; indices make a quad per segment.
        FloatBuffer v = floats(HIST * PTS * 2 * 3);
        for (int i = 0; i < HIST; i++) {
            for (int x = 0; x < PTS; x++) {
                v.put(x).put(i).put(-1);
                v.put(x).put(i).put(1);
            }
        }
        v.position(0);
        ShortBuffer ix = ByteBuffer.allocateDirect(HIST * (PTS - 1) * 6 * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
        for (int i = 0; i < HIST; i++) {
            for (int x = 0; x < PTS - 1; x++) {
                short a = (short) ((i * PTS + x) * 2);
                ix.put(a).put((short) (a + 1)).put((short) (a + 2)).put((short) (a + 1)).put((short) (a + 3)).put((short) (a + 2));
            }
        }
        ix.position(0);
        strVbo = buffer(GLES30.GL_ARRAY_BUFFER, v, 4);
        strIbo = buffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ix, 2);

        for (int i = 0; i < histTex.length; i++) {
            histTex[i] = texture(GLES30.GL_NEAREST);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R32F, PTS, HIST, 0, GLES30.GL_RED, GLES30.GL_FLOAT, histCpu);
        }
        for (int i = 0; i < 2; i++) {
            blurTex[i] = texture(GLES30.GL_LINEAR);
            coverTex[i] = texture(GLES30.GL_LINEAR);
        }
        hasArt = hasPrev = false;
        // A texture uploaded before a lost context is gone: take the current cover again.
        if (pendingCover == null && lastCover != null) {
            pendingBlur = lastBlur;
            pendingCover = lastCover;
        }
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int w, int h) {
        GLES30.glViewport(0, 0, w, h);
        int[] id = new int[1];
        GLES30.glGenFramebuffers(1, id, 0);
        fbo = id[0];
        fboTex = texture(GLES30.GL_LINEAR);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo);
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, fboTex, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        bakedCur = -1;
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        takeArt();
        step();
        draw();
    }

    private void takeArt() {
        Bitmap c = pendingCover, b = pendingBlur;
        if (c == null || b == null) return;
        pendingCover = null;
        pendingBlur = null;
        hasPrev = hasArt;
        cur = hasArt ? 1 - cur : cur;
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, coverTex[cur]);
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, c, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, blurTex[cur]);
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, b, 0);
        hasArt = true;
        changeAt = hasPrev ? SystemClock.uptimeMillis() : -100_000;
    }

    private void step() {
        boolean on = playing();
        takeAudio(on);
        kick *= 0.86f;
        for (int l = 0; l < 3; l++) {
            float up = K[l][0], down = K[l][1];
            float[] L = layer[l];
            for (int i = 0; i < BANDS; i++) {
                float tg = on ? target[i] : 0f;
                L[i] += (tg - L[i]) * (tg > L[i] ? up : down);
            }
        }
        squigAmp += ((on ? 1f : 0f) - squigAmp) * 0.06f;
        pauseT = Math.max(0, Math.min(1, pauseT + (paused ? 1 / 40f : -1 / 22f)));
        pauseE = pauseT * pauseT * (3 - 2 * pauseT);
        // Paused, the strings keep the shape they had at the press: no new rows, so the sheet holds still.
        if (paused) return;
        // The newest strings row: bass in the middle, highs out to both sides.
        head = (head + 1) % HIST;
        // Neighbouring bands are softened into each other first, then a Catmull-Rom spline runs through them, so the
        // line is a curve rather than a polyline with a corner at every band.
        float[] L = layer[0];
        for (int i = 0; i < BANDS; i++) {
            soft[i] = 0.25f * L[Math.max(0, i - 1)] + 0.5f * L[i] + 0.25f * L[Math.min(BANDS - 1, i + 1)];
        }
        float boost = 1 + 0.7f * Math.min(1, kick);
        for (int x = 0; x < PTS; x++) {
            float band = Math.abs(x / (float) (PTS - 1) - 0.5f) * 2 * (BANDS - 1);
            int b1 = (int) band;
            float t = band - b1;
            float p0 = soft[Math.max(0, b1 - 1)], p1 = soft[b1], p2 = soft[Math.min(BANDS - 1, b1 + 1)], p3 = soft[Math.min(BANDS - 1, b1 + 2)];
            float v = 0.5f * (2 * p1 + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (-p0 + 3 * p1 - 3 * p2 + p3) * t * t * t);
            row.put(x, Math.max(0, v) * boost);
        }
    }

    private final float[] soft = new float[BANDS];

    float meanDb() { return meanDb; }

    private static final float[][] K = {{0.38f, 0.16f}, {0.28f, 0.07f}, {0.12f, 0.035f}};

    private void draw() {
        long ms = SystemClock.uptimeMillis();
        float now = (ms % 1_000_000) / 1000f;
        // The strings' carrier wave runs on its own clock, which slows to a stop as the pause look comes in.
        float dt = lastDrawMs == 0 ? 0 : Math.min(0.05f, (ms - lastDrawMs) / 1000f);
        lastDrawMs = ms;
        strClock = (strClock + dt * (1 - pauseE)) % 1_000_000;
        // Paused: colour drains to a cool silver-grey and the scene dims a little.
        sat = 1 - pauseE;
        dim = 1 - 0.5f * pauseE;
        float bass = 0;
        for (int i = 0; i < 6; i++) bass += layer[0][i];
        bass /= 6;
        long since = SystemClock.uptimeMillis() - changeAt;
        float coverT = Math.min(1, since / 1100f), coverE = coverT * coverT * (3 - 2 * coverT);
        float backT = Math.min(1, since / 1600f), backE = backT * backT * (3 - 2 * backT);
        boolean changing = hasPrev && coverT < 1;
        int prev = 1 - cur;
        float[] k1 = c1, k2 = c2, k3 = c3;
        float cx = COVER_X + COVER / 2, cy = COVER_Y + COVER / 2;
        if (openAt < 0) {
            openAt = ms;
            if (onFirstFrame != null) mainThread.post(onFirstFrame);
        }
        float a = appear(ms);
        if (closeAt >= 0 && a <= 0 && onClosed != null) {
            Runnable done = onClosed;
            onClosed = null;
            mainThread.post(done);
        }
        // The scene fades in around the middle of the flight, so the cover leaves Home before the scene covers it.
        float fade = fade(a);
        float fly = easeInOut(a);

        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDisable(GLES30.GL_BLEND);

        // The backdrop barely changes, so it is drawn into a texture only during a cover change or a new palette, and
        // every other frame just copies that texture: running the full-screen shader every frame misses 60 fps on this GPU.
        if (bakedCur != cur || bakedC1 != k1 || (hasPrev && since < 1700) || bakedSat != sat) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo);
            bg.use();
            tex(bg, "uA", 0, blurTex[hasPrev ? prev : cur]);
            tex(bg, "uB", 1, blurTex[cur]);
            GLES30.glUniform1f(bg.u("uMix"), hasPrev ? backE : 1f);
            GLES30.glUniform1f(bg.u("uRotA"), (float) Math.toRadians(4));
            GLES30.glUniform1f(bg.u("uRotB"), (float) Math.toRadians(hasPrev ? -4 + 8 * backE : 4));
            GLES30.glUniform1f(bg.u("uBack"), hasArt ? 0.45f : 0f);
            GLES30.glUniform3fv(bg.u("uC1"), 1, k1, 0);
            grade(bg);
            quad(bg, 0, 0, 1920, 1080);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
            bakedCur = cur;
            bakedC1 = k1;
            bakedSat = sat;
        }
        blit.use();
        tex(blit, "uTex", 0, fboTex);
        quad(blit, 0, 0, 1920, 1080);

        // The cover's halo, breathing with the bass.
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        if (hasArt) {
            float gr = COVER * (0.95f + 0.1f * bass);
            glow.use();
            tex(glow, "uA", 0, blurTex[hasPrev ? prev : cur]);
            tex(glow, "uB", 1, blurTex[cur]);
            GLES30.glUniform1f(glow.u("uGMix"), hasPrev ? coverE : 1f);
            GLES30.glUniform3f(glow.u("uGlow"), cx, cy, gr);
            GLES30.glUniform1f(glow.u("uGlowA"), (0.5f + 0.4f * bass) * (1 - 0.4f * pauseE));
            grade(glow);
            quad(glow, cx - gr, cy - gr, 2 * gr, 2 * gr);
        }

        // Strings, added light on light.
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE);
        // Never write into a texture the GPU may still be reading from the last frame: the driver would stall this
        // thread until that frame finished. The full 37 KB history goes into the next of three textures instead.
        for (int x = 0; x < PTS; x++) histCpu.put(head * PTS + x, row.get(x));
        histIdx = (histIdx + 1) % histTex.length;
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, histTex[histIdx]);
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, PTS, HIST, GLES30.GL_RED, GLES30.GL_FLOAT, histCpu);
        str.use();
        tex(str, "uHist", 0, histTex[histIdx]);
        GLES30.glUniform1i(str.u("uHead"), head);
        GLES30.glUniform1f(str.u("uNow"), (float) strClock);
        grade(str);
        GLES30.glUniform1f(str.u("uPause"), pauseE);
        GLES30.glUniform1f(str.u("uRise"), fade * fade);
        // While paused, a glint of light crosses the frozen sheet every 5 s, like light across glass.
        GLES30.glUniform1f(str.u("uGlint"), -500 + (ms % 4200) / 4200f * 2900);
        GLES30.glUniform3fv(str.u("uC1"), 1, k1, 0);
        GLES30.glUniform3fv(str.u("uC2"), 1, k2, 0);
        GLES30.glUniform3fv(str.u("uC3"), 1, k3, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, strVbo);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, strIbo);
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0);
        GLES30.glUniform2f(str.u("uOff"), 0, 0);
        GLES30.glUniform4f(str.u("uTint"), 0, 0, 0, -1);
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, HIST * (PTS - 1) * 6, GLES30.GL_UNSIGNED_SHORT, 0);
        // The prism fringe on the newest ten lines: a red and a blue copy a hair apart.
        int fringe = 10 * (PTS - 1) * 6;
        GLES30.glUniform2f(str.u("uOff"), 2.2f, 0.6f);
        GLES30.glUniform4f(str.u("uTint"), 1f, 0.19f, 0.31f, 0.27f);
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, fringe, GLES30.GL_UNSIGNED_SHORT, 0);
        GLES30.glUniform2f(str.u("uOff"), -2.2f, -0.6f);
        GLES30.glUniform4f(str.u("uTint"), 0.19f, 0.44f, 1f, 0.27f);
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, fringe, GLES30.GL_UNSIGNED_SHORT, 0);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0);

        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA);

        // The progress line.
        long d = duration;
        float f = d > 0 ? position() / (float) d : 0;
        // The head glides to a new position (a tap's 10 s, a new track) in about a quarter second instead of
        // jumping; in normal play the gap is under a pixel and the head simply follows.
        shownF += (f - shownF) * 0.2f;
        float hx = TEXT_X + (RIGHT - TEXT_X) * shownF;
        prog.use();
        tex(prog, "uBg", 0, fboTex);
        GLES30.glUniform4f(prog.u("uLine"), TEXT_X, PROG_Y, RIGHT, hx);
        GLES30.glUniform1f(prog.u("uNow"), now);
        GLES30.glUniform1f(prog.u("uPause"), pauseE);
        grade(prog);
        GLES30.glUniform3fv(prog.u("uC1"), 1, k1, 0);
        GLES30.glUniform3fv(prog.u("uC2"), 1, k2, 0);
        GLES30.glUniform3fv(prog.u("uC3"), 1, k3, 0);
        // The groove, the bead, their shadows and the bead's halo, which fades out HR (39 px) from the bead's centre:
        // the quad covers that radius above and below, so nothing is cut off.
        quad(prog, TEXT_X - 42, PROG_Y - 41, RIGHT - TEXT_X + 84, 82);

        // The level pill's meter: what the strings are being fed, so it falls to nothing when they go flat.
        float sum = 0;
        for (float v : layer[0]) sum += v;
        level += (Math.min(1f, sum / BANDS * 2.2f) - level) * 0.25f;
        meter.use();
        GLES30.glUniform1f(meter.u("uLevel"), level);
        grade(meter);
        GLES30.glUniform3fv(meter.u("uC1"), 1, k1, 0);
        GLES30.glUniform3fv(meter.u("uC2"), 1, k2, 0);
        float mx = NowPlayingText.LEVEL_X + 112, my = NowPlayingText.PILL_Y + 14;
        GLES30.glUniform4f(meter.u("uBox"), mx, my, 80, 20);
        quad(meter, mx, my, 80, 20);

        // Opening or closing: everything drawn so far is scaled by the fade, colour and alpha alike. The window is
        // translucent, so Home shows through what is left. The pass runs only during the flight, and the cover comes
        // after it, so the cover stays solid all the way from the Home card.
        if (fade < 1) {
            GLES30.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_CONSTANT_ALPHA);
            GLES30.glBlendColor(0, 0, 0, fade);
            blit.use();
            quad(blit, 0, 0, 1920, 1080);
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        }

        // Cover on glass: premultiplied over.
        cover.use();
        grade(cover);
        if (a < 1 && fromSize > 0) {
            float ex = fromX + (cx - fromX) * fly, ey = fromY + (cy - fromY) * fly;
            float size = fromSize + (COVER - fromSize) * fly;
            float rad = fromRad + (36 - fromRad) * fly;
            coverQuad(coverTex[cur], ex, ey, size, 1f, -1, (float) (2 * Math.PI * fly), rad, fade);
        } else {
            if (changing) coverQuad(coverTex[prev], cx, cy, COVER * (1 - 0.1f * coverE), (1 - coverE) * fade, -1, 0, -1, 1);
            coverQuad(coverTex[cur], cx, cy, COVER * (changing ? 1.08f - 0.08f * coverE : 1f) * (1 + bass * 0.015f) * (1 - 0.03f * pauseE),
                    (changing ? coverE : 1f) * fade, changing ? coverT : -1, 0, -1, 1);
        }
    }

    private void grade(Prog p) {
        GLES30.glUniform1f(p.u("uSat"), sat);
        GLES30.glUniform1f(p.u("uDim"), dim);
    }

    /**
     * One cover: {@code angle} turns it about its vertical axis (radians), {@code radius} < 0 is the scene's own
     * corner, and {@code shadow} scales its drop shadow, which fades in with the scene during the flight.
     */
    private void coverQuad(int t, float cx, float cy, float size, float alpha, float sweep, float angle, float radius,
                           float shadow) {
        float h = size / 2;
        tex(cover, "uTex", 0, t);
        tex(cover, "uBackTex", 1, blurTex[cur]);
        GLES30.glUniform3f(cover.u("uBox"), cx, cy, h);
        GLES30.glUniform1f(cover.u("uAlpha"), alpha);
        GLES30.glUniform1f(cover.u("uSweep"), sweep);
        GLES30.glUniform1f(cover.u("uHas"), hasArt ? 1 : 0);
        GLES30.glUniform1f(cover.u("uAngle"), angle);
        GLES30.glUniform1f(cover.u("uRad"), radius < 0 ? 36 * h / 235 : radius);
        GLES30.glUniform1f(cover.u("uShadow"), shadow);
        // A turned cover's near edge projects larger than the cover: up to 8/7 with the camera four covers away.
        float e = angle == 0 ? h : h * 1.15f;
        quad(cover, cx - e - 40, cy - e - 40, 2 * e + 80, 2 * e + 100);
    }

    private void quad(Prog p, float x, float y, float w, float h) {
        GLES30.glUniform4f(p.u("uRect"), x, y, w, h);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo);
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
    }

    private static void tex(Prog p, String name, int unit, int t) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t);
        GLES30.glUniform1i(p.u(name), unit);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
    }

    // ---- helpers ----

    /** A compiled program with its uniform locations cached by name, so the frame loop never asks GL for one twice. */
    private static final class Prog {
        final int id;
        private final java.util.HashMap<String, Integer> loc = new java.util.HashMap<>();

        Prog(String vs, String fs) {
            id = GLES30.glCreateProgram();
            GLES30.glAttachShader(id, shader(GLES30.GL_VERTEX_SHADER, vs));
            GLES30.glAttachShader(id, shader(GLES30.GL_FRAGMENT_SHADER, fs));
            GLES30.glLinkProgram(id);
            int[] ok = new int[1];
            GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, ok, 0);
            if (ok[0] == 0) throw new RuntimeException("link: " + GLES30.glGetProgramInfoLog(id));
        }

        void use() { GLES30.glUseProgram(id); }

        int u(String name) {
            Integer l = loc.get(name);
            if (l == null) { l = GLES30.glGetUniformLocation(id, name); loc.put(name, l); }
            return l;
        }

        private static int shader(int type, String src) {
            int s = GLES30.glCreateShader(type);
            GLES30.glShaderSource(s, src);
            GLES30.glCompileShader(s);
            int[] ok = new int[1];
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) throw new RuntimeException("shader: " + GLES30.glGetShaderInfoLog(s));
            return s;
        }
    }

    private static int texture(int filter) {
        int[] t = new int[1];
        GLES30.glGenTextures(1, t, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0]);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, filter);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, filter);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        return t[0];
    }

    private static int buffer(int target, java.nio.Buffer data, int unit) {
        int[] b = new int[1];
        GLES30.glGenBuffers(1, b, 0);
        GLES30.glBindBuffer(target, b[0]);
        GLES30.glBufferData(target, data.capacity() * unit, data, GLES30.GL_STATIC_DRAW);
        return b[0];
    }

    private static FloatBuffer floats(int n) {
        return ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    private static FloatBuffer floats(float[] a) {
        FloatBuffer b = floats(a.length);
        b.put(a).position(0);
        return b;
    }

    private static float[] rgb(int c) {
        return new float[]{Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f};
    }

    /** The cover's two most vivid, distinct hues, lifted so they glow on black, and a pale third from the first. */
    static int[] palette(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 24, 24, true);
        float bestScore = -1, secondScore = -1, bestHue = 0;
        int best = 0xFF8C7CFF, second = 0xFF4FD1FF;
        float[] hsv = new float[3];
        int[] px = new int[24 * 24];
        s.getPixels(px, 0, 24, 0, 0, 24, 24);
        for (int c : px) {
            Color.colorToHSV(c, hsv);
            float score = hsv[1] * hsv[2] * (0.3f + hsv[2]);
            if (score > bestScore) { bestScore = score; best = c; bestHue = hsv[0]; }
        }
        for (int c : px) {
            Color.colorToHSV(c, hsv);
            float d = Math.abs(hsv[0] - bestHue);
            d = Math.min(d, 360 - d);
            float score = hsv[1] * hsv[2] * (0.3f + hsv[2]) * (d > 35 ? 1f : 0.15f);
            if (score > secondScore) { secondScore = score; second = c; }
        }
        int a = lift(best, 0.8f, 0.98f), b2 = lift(second, 0.65f, 0.95f);
        float[] h = new float[3];
        Color.colorToHSV(a, h);
        h[1] *= 0.3f;
        h[2] = 1f;
        return new int[]{a, b2, Color.HSVToColor(h)};
    }

    private static int lift(int c, float minS, float minV) {
        float[] h = new float[3];
        Color.colorToHSV(c, h);
        if (h[1] > 0.12f) h[1] = Math.max(h[1], minS);
        h[2] = Math.max(h[2], minV);
        return Color.HSVToColor(h);
    }

    // ---- shaders ----

    /** The pause grade, shared by every pass: saturation toward luma, then a dim. Linear, so premultiplied colour is fine. */
    private static final String GRADE = "uniform float uSat, uDim;\n"
            + "vec3 grade(vec3 c){ return mix(vec3(dot(c, vec3(.2126,.7152,.0722))), c, uSat)*uDim; }\n";

    private static final String QUAD_VS = "#version 300 es\n"
            + "layout(location=0) in vec2 aQ;\n"
            + "uniform vec4 uRect;\n"
            + "out vec2 vP;\n"
            + "void main(){ vP = uRect.xy + aQ*uRect.zw; gl_Position = vec4(vP.x/960.0-1.0, 1.0-vP.y/540.0, 0.0, 1.0); }\n";

    /** Ten rounded bars filling left to right with the level; unlit bars stay as faint glass. Premultiplied. */
    private static final String METER_FS = "#version 300 es\n"
            + "precision mediump float;\n"
            + "in vec2 vP; out vec4 o; uniform float uLevel; uniform vec3 uC1, uC2; uniform highp vec4 uBox;\n"
            + GRADE
            + "void main(){\n"
            + "  vec2 q = vP-uBox.xy; float slot = uBox.z/10.; float i = floor(q.x/slot); float fx = q.x - i*slot;\n"
            + "  float bar = clamp(min(fx, slot-3.-fx)+.5,0.,1.);\n"
            + "  float h = 6. + 14.*(i/9.);\n"
            + "  float inY = clamp(min(q.y-(uBox.w-h), uBox.w-q.y)+.5,0.,1.);\n"
            + "  float lit = clamp(uLevel*10.-i,0.,1.);\n"
            + "  vec3 c = mix(uC2, uC1, i/9.);\n"
            + "  float a = bar*inY*mix(.2,1.,lit);\n"
            + "  o = vec4(grade(mix(vec3(1.),c,.12*lit))*a, a);\n"
            + "}\n";

    /** Copies the baked backdrop; the FBO's rows run bottom-up, hence the flip. */
    private static final String BLIT_FS = "#version 300 es\n"
            + "precision mediump float;\n"
            + "in vec2 vP; out vec4 o; uniform sampler2D uTex;\n"
            + "void main(){ o = texture(uTex, vec2(vP.x/1920., 1.-vP.y/1080.)); }\n";

    /** The cover's halo: its blurred colours, solid in the middle and gone at the edge. Premultiplied. */
    private static final String GLOW_FS = "#version 300 es\n"
            + "precision mediump float;\n"
            + "in vec2 vP; out vec4 o;\n"
            + "uniform sampler2D uA, uB; uniform float uGMix, uGlowA; uniform highp vec3 uGlow;\n"
            + GRADE
            + "void main(){\n"
            + "  vec2 r = (vP-uGlow.xy)/uGlow.z; float gd = length(r);\n"
            + "  float m = gd<.45 ? mix(1.,.6,gd/.45) : mix(.6,0.,clamp((gd-.45)/.55,0.,1.));\n"
            + "  vec2 uv = r*.5+.5;\n"
            + "  float a = uGlowA*m;\n"
            + "  o = vec4(grade(mix(texture(uA,uv).rgb, texture(uB,uv).rgb, uGMix))*a, a);\n"
            + "}\n";

    /** Backdrop (cover-cropped, zoomed 1.3x, slowly turned), the dark veil and the hue tint. */
    private static final String BG_FS = "#version 300 es\n"
            + "precision highp float;\n"
            + "in vec2 vP; out vec4 o;\n"
            + "uniform sampler2D uA, uB;\n"
            + "uniform float uMix, uRotA, uRotB, uBack;\n"
            + "uniform vec3 uC1;\n"
            + "vec3 back(sampler2D t, float r){ vec2 q=(vP-vec2(960.,540.))/(1920.*1.3); float c=cos(r), s=sin(r);"
            + "  q=mat2(c,s,-s,c)*q; return texture(t,q+.5).rgb; }\n"
            + GRADE
            + "float hash(vec2 p){ return fract(sin(dot(p, vec2(12.9898,78.233)))*43758.5453); }\n"
            + "void main(){\n"
            + "  vec3 col = mix(vec3(.008,.008,.024), mix(back(uA,uRotA), back(uB,uRotB), uMix), uBack);\n"
            + "  float x = vP.x/1920.;\n"
            + "  float sa = x<.5 ? mix(.85,.6,x*2.) : mix(.6,.72,(x-.5)*2.);\n"
            + "  col = mix(col, vec3(.02,.016,.047), sa);\n"
            + "  col = mix(col, uC1, .165*max(0., 1.-length(vP-vec2(420.,480.))/950.));\n"
            // Dither: a stretched 48 px texture bands visibly in 8-bit; half a step of noise hides it.
            + "  col = grade(col);\n"
            + "  col += (hash(vP)-.5)/255.;\n"
            + "  o = vec4(col,1.);\n"
            + "}\n";

    /**
     * One vertex of the strings. Line i is the spectrum from i frames ago: older lines are narrower and higher (the
     * sheet tilts away) and further round the carrier wave. The normal comes from the neighbouring points, so the
     * quads follow the curve and the fragment shader can draw a soft line across them.
     */
    private static final String STR_VS = "#version 300 es\n"
            + "layout(location=0) in vec3 aV;\n"
            + "uniform highp sampler2D uHist;\n"
            + "uniform int uHead;\n"
            + "uniform float uNow;\n"
            + "uniform vec3 uC1, uC2, uC3;\n"
            + "uniform vec2 uOff;\n"
            + "uniform vec4 uTint;\n"
            + "uniform float uPause, uGlint, uRise;\n"
            + "out vec4 vCol; out float vS; out float vCore; out float vGlint; out float vHalo;\n"
            + "const float N = " + (PTS - 1) + ".0, H = " + (HIST - 1) + ".0;\n"
            + "vec2 at(float x, int row, float d){\n"
            + "  float f = x/N; float h = texelFetch(uHist, ivec2(int(x), row), 0).r;\n"
            + "  float ps = 1.-.28*d;\n"
            + "  float y = 900. - d*150. + h*175.*uRise*ps*sin(3.14159265*f)*sin(uNow*1.1+d*3.4+f*9.4);\n"
            + "  return vec2(960.+(f*1920.-960.)*ps, y);\n"
            + "}\n"
            + "void main(){\n"
            + "  float i = aV.y, d = i/H; int row = (uHead - int(i) + " + HIST + ") % " + HIST + ";\n"
            + "  vec2 p = at(aV.x,row,d);\n"
            + "  vec2 t = normalize(at(min(aV.x+1.,N),row,d) - at(max(aV.x-1.,0.),row,d));\n"
            + "  float core = i<3. ? 1.1 : .7;\n"
            // The quad is the core plus room for the halo; the fringe copies are thin colour edges with no halo, so
            // their quads hug the line (wide fringe quads are the costliest pixels on the screen).
            + "  bool fr = uTint.a >= 0.;\n"
            + "  float hw = core + (fr ? 1.2 : 3.2);\n"
            + "  p += vec2(-t.y,t.x)*aV.z*hw + uOff;\n"
            + "  vS = aV.z*hw; vCore = core; vHalo = fr ? 0. : 1.;\n"
            + "  float al = pow(1.-d,1.4)*.85+.06;\n"
            + "  vec3 c = d<.35 ? mix(vec3(1.),uC3,d/.35) : mix(uC3, d<.7?uC1:uC2, (d-.35)/.65);\n"
            + "  vCol = uTint.a<0. ? vec4(c, al) : vec4(uTint.rgb, al*uTint.a);\n"
            // The glint leans with depth, so it reads as one band of light across a tilted sheet.
            + "  float gx = (p.x-uGlint-d*260.)/190.;\n"
            + "  vGlint = uPause*exp(-gx*gx)*(1.-.35*d)*2.4;\n"
            + "  gl_Position = vec4(p.x/960.-1., 1.-p.y/540., 0., 1.);\n"
            + "}\n";

    /** An anti-aliased core plus a faint halo that falls off to the quad's edge; added, never blended. */
    private static final String STR_FS = "#version 300 es\n"
            + "precision mediump float;\n"
            + "in vec4 vCol; in float vS; in float vCore; in float vGlint; in float vHalo; out vec4 o;\n"
            + GRADE
            + "void main(){ float dd = abs(vS);\n"
            + "  float q = max(0., 1.-dd/(vCore+3.2));\n"
            + "  float a = clamp(vCore+.6-dd,0.,1.) + .24*q*q*vHalo;\n"
            + "  o = vec4((grade(vCol.rgb)+vec3(.9,.95,1.)*vGlint)*(vCol.a*a), 0.); }\n";

    /** The cover in a rounded box, from its signed distance: soft shadow, picture, diagonal sheen, change sweep, rim. */
    private static final String COVER_FS = "#version 300 es\n"
            + "precision highp float;\n"
            + "in vec2 vP; out vec4 o;\n"
            + "uniform sampler2D uTex, uBackTex; uniform vec3 uBox;\n"
            + "uniform float uAlpha, uSweep, uHas, uAngle, uRad, uShadow;\n"
            + GRADE
            + "float sdBox(vec2 p, float b, float r){ vec2 q=abs(p)-b+r; return length(max(q,0.))+min(max(q.x,q.y),0.)-r; }\n"
            + "void main(){\n"
            + "  float h=uBox.z, s=2.*h, rad=uRad;\n"
            + "  vec2 p=vP-uBox.xy;\n"
            // The turn, undone per pixel: the point on the cover's plane that projects to this pixel, for a turn about
            // the vertical axis seen from D away. depth > 1 is further away, and the edges are widened by it so the
            // anti-aliasing stays one screen pixel wide.
            + "  float ca=cos(uAngle), sa=sin(uAngle), D=4.*s;\n"
            + "  float den=D*ca-p.x*sa;\n"
            + "  if (abs(den)<1e-3) { o=vec4(0.); return; }\n"
            + "  float lx=p.x*D/den, depth=(D+lx*sa)/D;\n"
            + "  if (depth<=0.) { o=vec4(0.); return; }\n"
            + "  p=vec2(lx, p.y*depth);\n"
            + "  float aa=max(1., depth/max(abs(ca),.08));\n"
            + "  vec2 q=p+h;\n"
            + "  float sd=sdBox(p,h,rad);\n"
            + "  float sh=.45*(1.-smoothstep(-20.,30.,sdBox(p-vec2(6.,24.),h,rad)))*uAlpha*uShadow*ca*ca;\n"
            + "  vec4 col=vec4(0.,0.,0.,sh);\n"
            + "  float inside=clamp(.5-sd/aa,0.,1.)*uAlpha;\n"
            // The back face: the cover's own colours, blurred and mirrored, under a little glass light.
            + "  if (ca<0.) {\n"
            + "    vec3 c=grade(texture(uBackTex,clamp(vec2(1.-q.x/s,q.y/s),0.,1.)).rgb)*.8+.06;\n"
            + "    c*=.6+.4*abs(ca);\n"
            + "    col=col*(1.-inside)+vec4(c,1.)*inside;\n"
            + "    float rb=clamp(1.75-abs(sd)/aa,0.,1.)*.35*uAlpha;\n"
            + "    o=col*(1.-rb)+vec4(rb); return;\n"
            + "  }\n"
            + "  if (inside>0.) {\n"
            + "    vec3 c = grade(uHas>.5 ? texture(uTex,clamp(q/s,0.,1.)).rgb : vec3(.13));\n"
            // Turning, it catches the light: a gloss that peaks edge-on.
            + "    c = mix(c, vec3(1.), .3*smoothstep(.35,1.,abs(sa))*(1.-q.x/s));\n"
            + "    c *= .7+.3*abs(ca);\n"
            + "    float g=(q.x+q.y)/(1.4*s);\n"
            + "    c = mix(c, vec3(1.), g<.45 ? mix(.19,.04,g/.45) : mix(.04,0.,clamp((g-.45)/.55,0.,1.)));\n"
            + "    if (uSweep>=0.) { float gs=(q.x-(-s+uSweep*3.*s)+q.y)/s;\n"
            + "      if (gs>0. && gs<1.) c = mix(c, vec3(1.), (1.-abs(gs-.5)*2.)*.33*(1.-uSweep)); }\n"
            + "    col = col*(1.-inside) + vec4(c,1.)*inside;\n"
            + "  }\n"
            + "  float gr=(q.x+q.y)/(2.*s);\n"
            + "  float rim=clamp(1.75-abs(sd)/aa,0.,1.)*(gr<.5 ? mix(.7,.1,gr*2.) : mix(.1,.3,(gr-.5)*2.))*uAlpha;\n"
            + "  o = col*(1.-rim) + vec4(rim);\n"
            + "}\n";

    /**
     * The progress bar as liquid glass: a thin glass groove (the pills' recipe at a smaller scale) holding the played
     * part in the album's colours, and the head as a glass bead that magnifies what is under it like a lens, with a lit
     * upper edge, a specular spot and a soft shadow. The groove is drawn as a function, so the bead can look through
     * it at any point; only the glass reads the backdrop, so strings beside the bar show through. Premultiplied.
     */
    private static final String PROG_FS = "#version 300 es\n"
            + "precision highp float;\n"
            + "in vec2 vP; out vec4 o;\n"
            + "uniform sampler2D uBg; uniform vec4 uLine; uniform float uNow, uPause; uniform vec3 uC1, uC2, uC3;\n"
            + GRADE
            + "const float GH=7., BR=15., HR=BR+24.;\n"
            + "float sdR(vec2 p, vec2 b, float r){ vec2 q=abs(p)-b+r; return length(max(q,0.))+min(max(q.x,q.y),0.)-r; }\n"
            + "vec3 back(vec2 p){ vec2 uv=p/vec2(1920.,1080.); uv.y=1.-uv.y; return texture(uBg,uv).rgb; }\n"
            + "float lit(vec2 t, float bottom, float ends){\n"
            + "  float v = t.y<.38 ? mix(1.,0.,t.y/.38) : (t.y<.66 ? 0. : mix(0.,bottom,(t.y-.66)/.34));\n"
            + "  float h = t.x<.3 ? mix(ends,1.,t.x/.3) : (t.x>.7 ? mix(1.,ends,(t.x-.7)/.3) : 1.);\n"
            + "  return v*h; }\n"
            + "vec3 fillCol(float x){ float g=x/1920.; return g<.5 ? mix(uC2,uC1,g*2.) : mix(uC1,uC3,(g-.5)*2.); }\n"
            // The groove and its fill at p, premultiplied over nothing: shadow outside, glass inside.
            + "vec4 groove(vec2 p){\n"
            + "  float L=uLine.x, Y=uLine.y, R=uLine.z, hx=uLine.w;\n"
            + "  vec2 gc=vec2((L+R)*.5,Y), gb=vec2((R-L)*.5+GH,GH);\n"
            + "  float sd=sdR(p-gc,gb,GH);\n"
            + "  float sl=sdR(p-gc-vec2(0.,1.5),gb,GH);\n"
            + "  float sh=max(.10*max(0.,1.-max(sl,0.)/6.), .16*clamp(1.-abs(sd-.5)/.8,0.,1.))*step(0.,sd);\n"
            + "  float cov=clamp(.5-sd,0.,1.);\n"
            + "  if (cov<=0.) return vec4(0.,0.,0.,sh);\n"
            + "  float d=-sd;\n"
            + "  vec2 t=clamp(vec2((p.x-L+GH)/(R-L+2.*GH),(p.y-Y+GH)/(2.*GH)),0.,1.);\n"
            + "  vec3 g=mix(back(p)*.8, vec3(1.), mix(.10,.04,t.y));\n"
            + "  float fsd=sdR(p-vec2((L+hx)*.5,Y), vec2(max((hx-L)*.5,0.)+4.,4.), 4.);\n"
            + "  g=mix(g, fillCol(p.x), clamp(.5-fsd,0.,1.)*.95);\n"
            + "  g=mix(g, vec3(1.), .22*max(0.,1.-d/4.)*lit(t,.5,.6));\n"
            + "  float e=clamp(1.-abs(d-.8)/.9,0.,1.);\n"
            + "  g=mix(g, vec3(1.), e*(.08+.8*lit(t,.4,.5)));\n"
            + "  return vec4(g*cov,cov)+vec4(0.,0.,0.,sh)*(1.-cov);\n"
            + "}\n"
            + "void main(){\n"
            + "  vec2 hc=vec2(uLine.w,uLine.y), v=vP-hc; float dist=length(v);\n"
            // Most of the strip is empty: away from the groove's band and the bead, stop before any glass maths.
            + "  if (abs(v.y)>GH+9. && dist>HR) { o=vec4(0.); return; }\n"
            + "  vec4 col=groove(vP);\n"
            // Under the bead's edge: its soft shadow, a faint halo in the album's colour, and a dark hairline.
            + "  if (dist>BR) {\n"
            + "    float sb=length(v-vec2(0.,3.))-BR;\n"
            + "    float a=.3*clamp(1.-max(sb,0.)/9.,0.,1.) + .18*clamp(1.-abs(dist-BR-.5)/.8,0.,1.);\n"
            + "    col=vec4(0.,0.,0.,a)+col*(1.-a);\n"
            // The halo reaches exactly zero at HR, inside the quad and the early-out, so neither leaves an edge.
            + "    float halo=.22*exp(-(dist-BR)/7.)*smoothstep(HR,BR,dist)*(1.-.6*uPause);\n"
            + "    col+=vec4(uC1*halo,halo);\n"
            + "  }\n"
            + "  if (dist<BR+.5) {\n"
            + "    float cov=clamp(BR+.5-dist,0.,1.), rr=dist/BR;\n"
            // The lens: the middle looks at a point 0.55x as far out (magnified), easing to 1x at the rim.
            + "    vec2 q=hc+v*mix(.55,1.,rr*rr);\n"
            + "    vec4 s=groove(q);\n"
            + "    vec3 b=back(q)*(1.-s.a)+s.rgb;\n"
            + "    b=mix(b, vec3(1.), .12);\n"
            + "    vec2 tt=.5+v/(2.*BR); float d=BR-dist;\n"
            + "    b=mix(b, vec3(1.), .3*max(0.,1.-d/5.)*lit(tt,.5,.5));\n"
            + "    b=mix(b, vec3(1.), clamp(1.-abs(d-1.)/1.1,0.,1.)*(.1+.85*lit(tt,.45,.5)));\n"
            + "    vec2 w=v-vec2(-5.,-6.);\n"
            + "    b+=.45*exp(-dot(w,w)/9.)*(1.-uPause*(.3+.3*sin(uNow*2.6)));\n"
            + "    col=vec4(b*cov,cov)+col*(1.-cov);\n"
            + "  }\n"
            + "  o=vec4(grade(col.rgb),col.a);\n"
            + "}\n";

}
