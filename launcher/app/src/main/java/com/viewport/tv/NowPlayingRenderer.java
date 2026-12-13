package com.viewport.tv;

import static android.opengl.GLES30.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.session.PlaybackState;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.HashMap;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Everything in the Now playing scene, on one GL timeline in 1920x1080 design pixels: the atmosphere at quarter
 * resolution, then one of three spectrum designs (Orbit, a tilted ring of filaments; Tide, a sheet of silk beside the
 * cover; Prism, glass fins on either side), the sleeve, the lettering and the progress rail at display resolution.
 * Down cross-fades to the next design; a track change morphs the cover, the lettering and the palette.
 *
 * The window is translucent: the atmosphere's alpha carries the scene's fade over Home, and the cover flies from the
 * Home card's art ({@link #flyFrom}) and back into it ({@link #close}). Runs on the GLSurfaceView's render thread; the
 * volatile fields and the setters are written from the main and visualizer threads.
 */
final class NowPlayingRenderer implements GLSurfaceView.Renderer {
    static final String[] DESIGNS = {"ORBIT", "TIDE", "PRISM"};
    private static final int BANDS = 64, ROWS = 48;
    private static final long ENTER_MS = 1000, EXIT_MS = 700, TOAST_MS = 2100;
    private static final float CORNER = 22;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    volatile NowPlayingTrack next;
    volatile PlaybackState state;
    volatile int variant;
    /** 0..~1.2 from the TV's volume: the Visualizer's data is normalised, so loudness has to come from here. */
    volatile float output;
    /** How far the spectrum is held back to meet the sound: a soundbar plays the mix later than Android hands it over. */
    volatile int delayMs;
    /** Posted to the main thread once the cover is drawn over the Home card's art. */
    volatile Runnable onFirstFrame;
    /** Posted to the main thread once the scene is fully open and opaque, so Home behind it can stop being drawn. */
    volatile Runnable onEntered;

    private volatile Runnable onClosed;
    private volatile long closeAt;
    private volatile float[] from;
    private volatile String toast;
    private volatile long toastAt;
    private volatile boolean held;

    private float gain;
    private final float[][] rows = new float[ROWS][BANDS];
    private final long[] rowAt = new long[ROWS];
    private int head;
    private final float[] bands = new float[BANDS], raw = new float[BANDS], peak = new float[BANDS];
    private final float[] filtered = new float[BANDS];
    private final float[] colors = new float[6];
    private final int[] art = new int[2], words = new int[2];
    private int outgoing, style, width, height, layer, atmosphere, label, index;
    private Prog prism, air, blit, flow, face, type, rail, badge;
    private NowPlayingTrack current, previous;
    private long start, last, change, switched = -5000, audioAt;
    private float time, energy, alive, mode, fade, light;
    /**
     * Milliseconds of play since the current track came up, the clock long lines scroll by (see {@link Marquee}):
     * it stands still while paused, so a paused line holds where it is. After a pass, title then artist, the lines
     * rest {@link #MARQUEE_AGAIN_MS} and scroll again.
     */
    private float marquee;

    private static final float MARQUEE_PX_PER_S = 60;
    private static final long MARQUEE_AGAIN_MS = 12000;
    private final float[] titleScroll = new float[4], artistScroll = new float[4];
    private String toastShown;
    private boolean firstShown, enteredPosted, closedPosted;

    NowPlayingRenderer(Context context, int design) {
        this.context = context;
        variant = style = outgoing = Math.floorMod(design, DESIGNS.length);
    }

    /** Main thread, before the first frame: the Home card's art, in design pixels, that the cover flies out of. */
    void flyFrom(float cx, float cy, float size, float corner) {
        from = new float[] {cx, cy, size / 2, corner};
    }

    /** Main thread: flies the cover back and fades the scene out; {@code done} runs on the main thread after. */
    void close(Runnable done) {
        onClosed = done;
        closeAt = SystemClock.elapsedRealtime();
    }

    /** Main thread: a short message in the top-right corner, such as the design's name or the sync delay. */
    void toast(String text) {
        long now = SystemClock.elapsedRealtime();
        // A message replacing one still on screen keeps it lit instead of fading in again.
        boolean shown = toast != null && now - toastAt < 1400;
        toastAt = shown ? now - 200 : now;
        toast = text;
        held = false;
    }

    /** Main thread: a message that stays until {@link #toast} replaces it, for a control that is open. */
    void hold(String text) {
        long now = SystemClock.elapsedRealtime();
        if (!held && !(toast != null && now - toastAt < 1400)) toastAt = now;
        toast = text;
        held = true;
    }

    boolean playing() {
        PlaybackState s = state;
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    /**
     * Visualizer thread: keeps one row of logarithmic band peaks, stamped, in a short ring that {@link #envelope}
     * reads {@link #delayMs} behind. No waveform or capture buffer leaves the callback.
     */
    synchronized void fft(byte[] data) {
        int end = Math.min(380, data.length / 2);
        float[] row = rows[head];
        for (int i = 0; i < BANDS; i++) {
            int lo = (int) Math.pow(end, i / (double) BANDS);
            int hi = Math.min(end, Math.max(lo + 1, (int) Math.pow(end, (i + 1) / (double) BANDS)));
            int power = 0;
            for (int k = lo * 2; k < hi * 2; k += 2)
                power = Math.max(power, data[k] * data[k] + data[k + 1] * data[k + 1]);
            row[i] = (float) Math.log1p(power);
        }
        rowAt[head] = SystemClock.elapsedRealtime();
        head = (head + 1) % ROWS;
    }

    /**
     * The newest row at least {@link #delayMs} old, spatially filtered so isolated bins don't flicker, with a quick
     * attack and a longer release; silence (no row in 350 ms) settles everything to rest.
     */
    private synchronized void envelope(long now, float dt, boolean live) {
        long due = now - delayMs;
        for (int n = 1; n <= ROWS; n++) {
            int i = Math.floorMod(head - n, ROWS);
            if (rowAt[i] != 0 && rowAt[i] <= due) {
                System.arraycopy(rows[i], 0, raw, 0, BANDS);
                audioAt = rowAt[i] + delayMs;
                break;
            }
        }
        float sum = 0;
        float attack = 1 - (float) Math.exp(-dt * 16), decay = 1 - (float) Math.exp(-dt * 4.8);
        for (int i = 0; i < BANDS; i++) {
            float x = (raw[Math.max(0, i - 2)]
                            + raw[Math.max(0, i - 1)]
                            + 2 * raw[i]
                            + raw[Math.min(BANDS - 1, i + 1)]
                            + raw[Math.min(BANDS - 1, i + 2)])
                    / 6;
            peak[i] = Math.max(x, peak[i] * (1 - .26f * dt));
            float goal = live && now - audioAt < 350 ? Math.max(0, (x - .5f) / Math.max(2.5f, peak[i] - .5f)) : 0;
            goal *= goal;
            bands[i] += (goal - bands[i]) * (goal > bands[i] ? attack : decay);
            sum += bands[i];
        }
        for (int i = 0; i < BANDS; i++) {
            float total = 0;
            for (int j = -4; j <= 4; j++) total += bands[Math.max(0, Math.min(BANDS - 1, i + j))] * (5 - Math.abs(j));
            filtered[i] = total * gain / 25;
        }
        energy += (sum * gain / BANDS - energy) * Math.min(1, dt * 7);
    }

    /** All GL resources are recreated together after a context loss; the entry does not replay. */
    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        String q = source("quad.vert");
        air = new Prog(q, source("nowplaying_air.frag"));
        blit = new Prog(q, source("nowplaying_blit.frag"));
        prism = new Prog(source("nowplaying_prism.vert"), source("nowplaying_prism.frag"));
        flow = new Prog(source("nowplaying_flow.vert"), source("nowplaying_flow.frag"));
        type = new Prog(q, source("nowplaying_type.frag"));
        face = new Prog(q, source("nowplaying_face.frag"));
        rail = new Prog(q, source("nowplaying_rail.frag"));
        badge = new Prog(q, source("nowplaying_label.frag"));
        buffer(floats(new float[] {0, 0, 1, 0, 0, 1, 1, 1}));
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, 0);
        for (int i = 0; i < 2; i++) {
            art[i] = texture();
            words[i] = texture();
        }
        label = texture();
        toastShown = null;
        atmosphere = texture();
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 480, 270, 0, GL_RGBA, GL_UNSIGNED_BYTE, null);
        int[] names = new int[1];
        glGenFramebuffers(1, names, 0);
        layer = names[0];
        glBindFramebuffer(GL_FRAMEBUFFER, layer);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, atmosphere, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        current = null;
        glClearColor(0, 0, 0, 0);
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int w, int h) {
        width = w;
        height = h;
    }

    /** The previous pair stays resident until the new sleeve and both text layouts are uploaded. */
    private void swap(NowPlayingTrack card, long now) {
        previous = current;
        current = card;
        index = 1 - index;
        upload(art[index], card.art);
        upload(words[index], card.words);
        change = now;
        marquee = 0;
        if (previous == null) {
            previous = card;
            change -= 2000;
            if (start == 0) start = now;
        }
    }

    /** Sets the lettering's scroll uniforms for {@code row}; the outgoing track's lines rest at their start. */
    private void scrollText(int row) {
        float titleOver = current.over[2 * row], artistOver = current.over[2 * row + 1];
        long titleSpan = Marquee.span(titleOver, MARQUEE_PX_PER_S);
        long pass = titleSpan + Marquee.span(artistOver, MARQUEE_PX_PER_S);
        long t = (long) marquee - Marquee.REST_MS;
        if (pass > 0 && t >= pass) t = (t - pass) % (pass + MARQUEE_AGAIN_MS) - MARQUEE_AGAIN_MS;
        Marquee.at(t, titleOver, MARQUEE_PX_PER_S, titleScroll);
        Marquee.at(t - titleSpan, artistOver, MARQUEE_PX_PER_S, artistScroll);
        glUniform2f(type.u("uBox"), NowPlayingTrack.BOX_LEFT[row], NowPlayingTrack.BOX_RIGHT[row]);
        glUniform4f(type.u("uOver"), titleOver, artistOver, previous.over[2 * row], previous.over[2 * row + 1]);
        glUniform4fv(type.u("uTitle"), 1, titleScroll, 0);
        glUniform4fv(type.u("uArtist"), 1, artistScroll, 0);
    }

    private static float smooth(float x) {
        x = Math.max(0, Math.min(1, x));
        return x * x * (3 - 2 * x);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** The session's timestamp, advanced locally, so the pin never waits for a playback-state callback. */
    private float position(long now) {
        PlaybackState s = state;
        if (s == null || current.duration <= 0) return 0;
        long dt = s.getLastPositionUpdateTime() > 0 && s.getState() == PlaybackState.STATE_PLAYING
                ? now - s.getLastPositionUpdateTime()
                : 0;
        return Math.max(0, Math.min(1, (s.getPosition() + dt * s.getPlaybackSpeed()) / current.duration));
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        long now = SystemClock.elapsedRealtime();
        NowPlayingTrack card = next;
        long closing = closeAt;
        float exit = closing == 0 ? 0 : smooth((now - closing) / (float) EXIT_MS);
        if (card == null || exit >= 1) {
            glClear(GL_COLOR_BUFFER_BIT);
            if (closing != 0 && !closedPosted && (card == null || exit >= 1)) {
                closedPosted = true;
                Runnable done = onClosed;
                if (done != null) main.post(done);
            }
            return;
        }
        if (card != current) swap(card, now);
        float dt = Math.min(.05f, (now - last) * .001f);
        last = now;
        boolean live = playing();
        float target = live ? output : 0;
        gain += (target - gain) * (1 - (float) Math.exp(-dt * (target > gain ? 6.5 : 8.5)));
        envelope(now, dt, live && target > 0);
        alive += ((live ? 1 : 0) - alive) * dt * 3;
        time += dt * (.15f + .85f * gain + .29f * energy);
        fade = smooth((now - change) / 1080f);
        if (live) marquee += dt * 1000;
        float flip = 4 * fade * (1 - fade);
        float entry = smooth((now - start) / (float) ENTER_MS) * (1 - exit);
        int design = variant;
        if (design != style) {
            outgoing = style;
            style = design;
            switched = now;
        }
        float move = smooth((now - switched) / 780f);
        mode = (outgoing == 1 ? 1 - move : 0) + (style == 1 ? move : 0);
        int layout = move < .5 ? outgoing : style;
        float visibility = Math.abs(move * 2 - 1);
        // A calm breath while paused, so the still scene is never frozen.
        float glow = .77f + .23f * alive + .044f * (1 - alive) * (float) Math.sin(now * .0013);
        light = entry * glow;
        for (int i = 0; i < 6; i++) {
            int shift = 16 - (i % 3) * 8;
            int a = (previous.colors[i / 3] >> shift) & 255, b = (current.colors[i / 3] >> shift) & 255;
            colors[i] = (a + (b - a) * fade) / 255f;
        }
        glDisable(GL_BLEND);
        glBindFramebuffer(GL_FRAMEBUFFER, layer);
        glViewport(0, 0, 480, 270);
        use(air, 1);
        quad(air, 0, 0, 1920, 1080);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(0, 0, width, height);
        blit.use();
        glUniform1f(blit.u("lit"), glow);
        glUniform1f(blit.u("alpha"), entry);
        bind(blit, "image", 0, atmosphere);
        quad(blit, 0, 0, 1920, 1080);

        glEnable(GL_BLEND);
        // Light adds to the colour and leaves the alpha as the atmosphere set it, so a glow never darkens Home.
        glBlendFuncSeparate(GL_ONE, GL_ONE, GL_ZERO, GL_ONE);
        if (layout == 2) {
            use(prism, light * visibility * entry);
            glUniform1f(prism.u("gain"), gain);
            glUniform1fv(prism.u("amp"), BANDS, filtered, 0);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 112);
        } else {
            // The filaments and particles are generated from gl_VertexID; the quad's 4-vertex attribute stays off so
            // these longer draws never read past its buffer.
            glDisableVertexAttribArray(0);
            use(flow, light * visibility * entry);
            glUniform1f(flow.u("gain"), gain);
            glUniform1fv(flow.u("amp"), BANDS, filtered, 0);
            glUniform1i(flow.u("variant"), layout);
            glUniform1i(flow.u("dust"), 0);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 770, 36);
            glUniform1i(flow.u("dust"), 1);
            glDrawArrays(GL_POINTS, 0, 3700);
            glEnableVertexAttribArray(0);
        }
        use(rail, light * visibility);
        glUniform1f(rail.u("amount"), position(now));
        if (layout != 1) quad(rail, 574, 929, 772, 56);
        else quad(rail, 850, 876, 918, 56);

        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        float x = 960 - 505 * mode;
        float y = 415 + 93 * mode + 60 * (1 - entry) + (float) Math.sin(time * .71) * 4;
        float r = (243 + 53 * mode) * (.9f + .1f * entry - .034f * flip - .04f * (1 - visibility));
        float corner = CORNER, opacity = entry, coverLight = light;
        float[] f = from;
        if (f != null) {
            // The cover is opaque throughout the flight and lands exactly on the card's art, so the swap is unseen.
            x = lerp(f[0], x, entry);
            y = lerp(f[1], y, entry);
            r = lerp(f[2], r, entry);
            corner = lerp(f[3], CORNER, entry);
            opacity = 1;
            coverLight = lerp(1, glow, entry);
        }
        use(face, coverLight);
        glUniform4f(face.u("box"), x, y, r, opacity);
        glUniform1f(face.u("flip"), flip);
        glUniform1f(face.u("corner"), corner);
        pair(face, art);
        quad(face, x - r - 86, y - r - 86, 2 * r + 172, 2 * r + 172);
        use(type, light * visibility * entry);
        glUniform1f(type.u("mode"), layout == 1 ? 1 : 0);
        scrollText(layout == 1 ? 1 : 0);
        pair(type, words);
        quad(type, layout != 1 ? 320 : 866, (layout != 1 ? 696 : 211) + 26 * (1 - entry), 1280, 200);
        drawToast(now, entry);
        if (!firstShown) {
            firstShown = true;
            Runnable first = onFirstFrame;
            if (first != null) main.post(first);
        }
        if (!enteredPosted && closing == 0 && entry >= 1) {
            enteredPosted = true;
            Runnable entered = onEntered;
            if (entered != null) main.post(entered);
        }
    }

    /** Rasterises the message once per change; it fades in over 200 ms and out after 1.4 s. */
    private void drawToast(long now, float entry) {
        String text = toast;
        long age = held ? Math.min(now - toastAt, 1000) : now - toastAt;
        if (text == null || age >= TOAST_MS) return;
        if (!text.equals(toastShown)) {
            Bitmap b = Bitmap.createBitmap(520, 64, Bitmap.Config.ARGB_8888);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(UiFont.get(context, R.string.font_medium));
            p.setTextSize(23);
            p.setLetterSpacing(.15f);
            p.setColor(0xdfffffff);
            p.setTextAlign(Paint.Align.RIGHT);
            new Canvas(b).drawText(text, 514, 42, p);
            upload(label, b);
            b.recycle();
            toastShown = text;
        }
        use(badge, entry * smooth(age / 200f) * (1 - smooth((age - 1400) / 600f)));
        bind(badge, "image", 0, label);
        quad(badge, 1302, 60, 520, 64);
    }

    /** One palette and phase shared by every pass. */
    private void use(Prog p, float brightness) {
        p.use();
        glUniform3fv(p.u("a"), 1, colors, 0);
        glUniform3fv(p.u("b"), 1, colors, 3);
        glUniform1f(p.u("t"), time);
        glUniform1f(p.u("energy"), energy);
        glUniform1f(p.u("mode"), mode);
        glUniform1f(p.u("lit"), brightness);
    }

    private void pair(Prog p, int[] ids) {
        bind(p, "oldArt", 0, ids[previous == current ? index : 1 - index]);
        bind(p, "newArt", 1, ids[index]);
        glUniform1f(p.u("fade"), fade);
    }

    private void bind(Prog p, String name, int unit, int id) {
        glActiveTexture(GL_TEXTURE0 + unit);
        glBindTexture(GL_TEXTURE_2D, id);
        glUniform1i(p.u(name), unit);
    }

    private void upload(int id, Bitmap bitmap) {
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, id);
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0);
    }

    private void quad(Prog p, float x, float y, float w, float h) {
        glUniform4f(p.u("uRect"), x, y, w, h);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    }

    private String source(String file) {
        return Shaders.load(context.getAssets(), file, "");
    }

    /** A compiled program with its uniform locations cached by name, so the frame loop never asks GL for one twice. */
    private static final class Prog {
        final int id;
        private final HashMap<String, Integer> loc = new HashMap<>();

        Prog(String vs, String fs) {
            id = GLES30.glCreateProgram();
            int v = shader(GLES30.GL_VERTEX_SHADER, vs), f = shader(GLES30.GL_FRAGMENT_SHADER, fs);
            GLES30.glAttachShader(id, v);
            GLES30.glAttachShader(id, f);
            GLES30.glLinkProgram(id);
            GLES30.glDeleteShader(v);
            GLES30.glDeleteShader(f);
            int[] ok = new int[1];
            GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, ok, 0);
            if (ok[0] == 0) throw new IllegalStateException("link: " + GLES30.glGetProgramInfoLog(id));
        }

        void use() {
            GLES30.glUseProgram(id);
        }

        int u(String name) {
            Integer l = loc.get(name);
            if (l == null) {
                l = GLES30.glGetUniformLocation(id, name);
                loc.put(name, l);
            }
            return l;
        }

        private static int shader(int type, String src) {
            int s = GLES30.glCreateShader(type);
            GLES30.glShaderSource(s, src);
            GLES30.glCompileShader(s);
            int[] ok = new int[1];
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) throw new IllegalStateException("shader: " + GLES30.glGetShaderInfoLog(s));
            return s;
        }
    }

    private static int texture() {
        int[] t = new int[1];
        GLES30.glGenTextures(1, t, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0]);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        return t[0];
    }

    private static void buffer(FloatBuffer data) {
        int[] b = new int[1];
        GLES30.glGenBuffers(1, b, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, b[0]);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.capacity() * 4, data, GLES30.GL_STATIC_DRAW);
    }

    private static FloatBuffer floats(float[] a) {
        FloatBuffer b = ByteBuffer.allocateDirect(a.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        b.put(a).position(0);
        return b;
    }
}
