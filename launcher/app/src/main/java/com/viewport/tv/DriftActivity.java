package com.viewport.tv;

import static android.opengl.GLES30.*;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.*;
import android.os.Bundle;
import android.view.KeyEvent;
import java.io.*;
import java.nio.*;
import java.util.Random;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Offline orbital flight. The GL thread owns simulation and rendering. */
public class DriftActivity extends Activity implements GLSurfaceView.Renderer {
    GLSurfaceView view;
    DriftRadar radar;
    DriftRadio radio;
    float bass, mids, treble, hue;
    final float[] lamps = {.3f, .86f, 1, .6f, .6f, 1, .8f, .95f, 1};
    volatile int keys;
    static final double C = 299792.458;
    static final double[] DRIVE = {0, .001, .01, .1, .5};
    volatile int gear = 1;
    volatile boolean align;
    boolean held;
    int blast, sparks, lock;
    // Planet, ocean, lava, crater, glacier, geyser and inhabited worlds, in km.
    final double[] radius = {60268, 2575, 1780, 1380, 2140, 1130, 2930};
    final double[] bodies = new double[21];
    final float[] moons = new float[24];
    final double[][] start = {
        {0, 0, 0},
        {0, 0, 0},
        {-29000, -12700, -158000},
        {-232000, 33000, -140000},
        {210000, -72000, -261000},
        {-98000, -21700, -223000},
        {-176000, 92000, 414000}
    };

    /** Circular paths on distinct inclined planes. Mean motion scales with orbital radius. */
    void positions() {
        bodies[0] = 87000 - sx;
        bodies[1] = 16700 - sy;
        bodies[2] = 245000 - sz;
        double phase = seconds * 2 * Math.PI / (382 * 3600.) - .46;
        double co = 1221870 * Math.cos(phase), si = 1221870 * Math.sin(phase);
        bodies[3] = bodies[0] + .96794 * si + .05077 * co;
        bodies[4] = bodies[1] + .25117 * si - .19561 * co;
        bodies[5] = bodies[2] + .97937 * co;
        for (int i = 2; i < 7; i++) {
            double[] v = start[i];
            double r = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
            double angle = seconds * Math.sqrt(37931000 / (r * r * r));
            double u = Math.cos(angle), w = Math.sin(angle) * r / Math.hypot(v[0], v[2]);
            bodies[i * 3] = bodies[0] + u * v[0] + w * v[2];
            bodies[i * 3 + 1] = bodies[1] + u * v[1];
            bodies[i * 3 + 2] = bodies[2] + u * v[2] - w * v[0];
        }
    }

    float crash = -1;
    final Random random = new Random();
    double sx, sy, sz, seconds;
    float thrust;
    static final float ROCK_KM = 75;
    float t, x, y, z, dx, dy, bank;
    int backdrop, rocks, count, hull, halo, vertices;
    int[] arrays = new int[3];
    float[] rotation = new float[16], camera = new float[9];
    float[] heading = new float[16];
    float[] seeds;
    boolean[] inside = new boolean[560];
    int points;
    android.widget.TextView score;
    long last;

    public void onCreate(Bundle b) {
        super.onCreate(b);
        for (int t = 0; t < decoding.length; t++) decoding[t] = Scenes.decode(this, asset(t));
        view = new GLSurfaceView(this);
        view.setEGLContextClientVersion(3);
        view.getHolder().setFixedSize(1280, 720);
        Matrix.setIdentityM(heading, 0);
        syncMs = NowPlayingActivity.syncMs(this);
        restore();
        radar = new DriftRadar(this);
        radio = new DriftRadio(this);
        view.setRenderer(this);
        setContentView(view);
        int width = getResources().getDisplayMetrics().widthPixels;
        android.widget.FrameLayout.LayoutParams panel = new android.widget.FrameLayout.LayoutParams(
                width * 516 / 1920, width * 396 / 1920, android.view.Gravity.LEFT | android.view.Gravity.BOTTOM);
        panel.leftMargin = width / 60;
        panel.bottomMargin = width / 64;
        addContentView(radar, panel);
        android.widget.FrameLayout.LayoutParams audio = new android.widget.FrameLayout.LayoutParams(
                width * 624 / 1920, width * 192 / 1920, android.view.Gravity.LEFT | android.view.Gravity.TOP);
        audio.leftMargin = width / 160;
        audio.topMargin = width / 180;
        addContentView(radio, audio);
        prompt = new android.widget.TextView(this);
        prompt.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, width / 71f);
        prompt.setTextColor(0xffb3f6ff);
        prompt.setLetterSpacing(.07f);
        prompt.setPadding(32, 13, 32, 13);
        android.graphics.drawable.GradientDrawable plate = new android.graphics.drawable.GradientDrawable();
        plate.setColor(0xe0061829);
        plate.setCornerRadius(30);
        plate.setStroke(2, 0x884bd9f8);
        prompt.setBackground(plate);
        prompt.setVisibility(android.view.View.INVISIBLE);
        android.widget.FrameLayout.LayoutParams nav = new android.widget.FrameLayout.LayoutParams(
                -2, -2, android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
        nav.topMargin = width / 44;
        addContentView(prompt, nav);
        score = new android.widget.TextView(this);
        score.setTextColor(0xffe1effa);
        score.setTextSize(16);
        score.setLetterSpacing(.10f);
        score.setShadowLayer(5, 0, 2, 0xff000000);
        score.setPadding(64, 44, 64, 0);
        score.setText(String.format(java.util.Locale.ROOT, "NEAR MISSES   %03d", points));
        addContentView(
                score,
                new android.widget.FrameLayout.LayoutParams(
                        -2, -2, android.view.Gravity.TOP | android.view.Gravity.END));
    }

    protected void onPause() {
        Scenes.resumed(false);
        Scenes.snapshot(this, Scenes.DRIFT, view);
        radio.stop();
        view.onPause();
        save(); // after view.onPause, which waits for the GL thread to stop, so the state is one frame's
        keys = 0;
        super.onPause();
    }

    protected void onResume() {
        super.onResume();
        Scenes.resumed(true);
        radio.start();
        view.onResume();
    }

    protected void onDestroy() {
        radio.music.close();
        radio.colours.shutdownNow();
        super.onDestroy();
    }

    public boolean dispatchKeyEvent(KeyEvent e) {
        if (Scenes.overviewKey(this, e)) return true;
        if (radio.key(e)) return true;
        int k = e.getKeyCode();
        boolean down = e.getAction() == 0;
        if (k == 23 || k == 66) {
            if (down && e.getRepeatCount() == 0) {
                int action = shown;
                held = action != 0;
                if (held)
                    view.queueEvent(() -> {
                        if (crash >= 0) return;
                        if (action < 0 && orbit == -action) depart();
                        else if (action > 0 && orbit == 0 && approach() == action) capture(action);
                    });
            }
            if (down && e.getRepeatCount() > 0 && !held) {
                held = true;
                align = true;
            }
            if (!down && !held)
                view.queueEvent(() -> {
                    if (crash < 0 && orbit == 0) gear = (gear + 1) % DRIVE.length;
                });
            return true;
        }
        if (k < 19 || k > 22) return super.dispatchKeyEvent(e);
        int bit = 1 << (k - 19);
        keys = down ? keys | bit : keys & ~bit;
        return true;
    }

    String file(String name) throws IOException {
        try (InputStream in = getAssets().open("drift/" + name);
                java.util.Scanner s = new java.util.Scanner(in).useDelimiter("\\A")) {
            return s.next();
        }
    }

    int program(String vs, String fs) {
        int id = glCreateProgram();
        for (int stage : new int[] {GL_VERTEX_SHADER, GL_FRAGMENT_SHADER}) {
            int sh = glCreateShader(stage);
            glShaderSource(sh, stage == GL_VERTEX_SHADER ? vs : fs);
            glCompileShader(sh);
            int[] ok = {0};
            glGetShaderiv(sh, GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) throw new Error(glGetShaderInfoLog(sh));
            glAttachShader(id, sh);
            glDeleteShader(sh);
        }
        glLinkProgram(id);
        int[] ok = {0};
        glGetProgramiv(id, GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new Error(glGetProgramInfoLog(id));
        return id;
    }

    void upload(float[] a) {
        FloatBuffer f = ByteBuffer.allocateDirect(a.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        f.put(a).rewind();
        int[] id = {0};
        glGenBuffers(1, id, 0);
        glBindBuffer(GL_ARRAY_BUFFER, id[0]);
        glBufferData(GL_ARRAY_BUFFER, a.length * 4, f, GL_STATIC_DRAW);
    }
    /** A closed irregular sphere with flat normals shared by all instances. */
    void field() {
        Random rnd = new Random(124);
        float[][][] grid = new float[9][13][3];
        for (int j = 0; j <= 8; j++)
            for (int i = 0; i <= 12; i++) {
                double a = i * Math.PI / 6, b = j * Math.PI / 8;
                float r = .74f + .38f * rnd.nextFloat();
                grid[j][i] = (i == 12 || ((j == 0 || j == 8) && i > 0))
                        ? grid[j][0]
                        : new float[] {
                            (float) (r * Math.cos(a) * Math.sin(b)),
                            (float) (.75 * r * Math.cos(b)),
                            (float) (r * Math.sin(a) * Math.sin(b))
                        };
            }
        float[] mesh = new float[8 * 12 * 36];
        int o = 0;
        for (int j = 0; j < 8; j++)
            for (int i = 0; i < 12; i++)
                for (int k = 0; k < 2; k++) {
                    float[] a = grid[j + k][i + k], b = grid[j + k][i + 1 - k], c = grid[j + 1 - k][i + k];
                    float[] n = new float[3];
                    for (int h = 0; h < 3; h++) {
                        int u = (h + 1) % 3, v = (h + 2) % 3;
                        n[h] = (b[u] - a[u]) * (c[v] - a[v]) - (b[v] - a[v]) * (c[u] - a[u]);
                    }
                    float len = android.opengl.Matrix.length(n[0], n[1], n[2]);
                    if (len < .0001) continue;
                    for (float[] point : new float[][] {a, b, c}) {
                        for (float f : point) mesh[o++] = f;
                        for (float f : n) mesh[o++] = f / len;
                    }
                }
        count = o / 6;
        upload(mesh);
        for (int i = 0; i < 2; i++) {
            glEnableVertexAttribArray(i);
            glVertexAttribPointer(i, 3, GL_FLOAT, false, 24, i * 12);
        }
        seeds = new float[4 * 560];
        for (int i = 0; i < seeds.length; ) {
            seeds[i++] = 100 * rnd.nextFloat();
            seeds[i++] = 100 * rnd.nextFloat();
            seeds[i++] = 100 * rnd.nextFloat();
            seeds[i++] = i < 1100 ? .11f + 1.53f * (float) Math.pow(rnd.nextFloat(), 3) : .045f;
        }
        upload(seeds);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 4, GL_FLOAT, false, 16, 0);
        glVertexAttribDivisor(2, 1);
    }

    /** The sky's six cube faces, then the nebula cloud, decoding since onCreate; each is used once. */
    @SuppressWarnings("unchecked")
    private final java.util.concurrent.Future<Bitmap>[] decoding = new java.util.concurrent.Future[7];

    private static String asset(int t) {
        return "drift/" + (t < 6 ? "face" + t : "cloud") + ".jpg";
    }

    /** Texture {@code t}: the decode started in onCreate if still unused, else a fresh one, as a resumed GL context
     * reloads everything. GL thread. */
    private Bitmap texture(int t) throws Exception {
        java.util.concurrent.Future<Bitmap> started = decoding[t];
        decoding[t] = null;
        if (started != null) return started.get();
        try (InputStream in = getAssets().open(asset(t))) {
            return BitmapFactory.decodeStream(in);
        }
    }

    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        try {
            backdrop = program(
                    "#version 300 es\nout vec2 p;void main(){p=vec2(gl_VertexID==1?3.:-1.,gl_VertexID==2?3.:-1.);gl_Position=vec4(p,0,1);}",
                    file("sky.frag"));
            blast = program(
                    "#version 300 es\nout vec2 p;void main(){p=vec2(gl_VertexID==1?3.:-1.,gl_VertexID==2?3.:-1.);gl_Position=vec4(p,0,1);}",
                    file("blast.frag"));
            sparks = program(file("spark.vert"), file("spark.frag"));
            rocks = program(file("rock.vert"), file("rock.frag"));
            glUseProgram(backdrop);
            int unit = 0;
            for (String name : new String[] {"sky", "cloud"}) {
                int[] id = {0};
                glGenTextures(1, id, 0);
                glActiveTexture(GL_TEXTURE0 + unit);
                int target = unit == 0 ? GL_TEXTURE_CUBE_MAP : GL_TEXTURE_2D;
                glBindTexture(target, id[0]);
                for (int face = 0; face < (unit == 0 ? 6 : 1); face++) {
                    Bitmap bmp = texture(unit == 0 ? face : 6);
                    GLUtils.texImage2D(unit == 0 ? GL_TEXTURE_CUBE_MAP_POSITIVE_X + face : target, 0, bmp, 0);
                    bmp.recycle();
                }
                glGenerateMipmap(target);
                glUniform1i(glGetUniformLocation(backdrop, name), unit++);
            }
            glGenVertexArrays(3, arrays, 0);
            glBindVertexArray(arrays[0]);
            field();
            hull = program(file("hull.vert"), file("hull.frag"));
            halo = program(file("hull.vert"), file("glow.frag"));
            try (DataInputStream in = new DataInputStream(getAssets().open("drift/" + "hull.bin"))) {
                byte[] bytes = new byte[in.available()];
                in.readFully(bytes);
                float[] data = new float[bytes.length / 4];
                ByteBuffer.wrap(bytes)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .asFloatBuffer()
                        .get(data);
                vertices = data.length / 4;
                mesh(1, data);
            }
            mesh(2, new float[] {-.49f, .012f, -1.03f, 5, .49f, .012f, -1.03f, 5});
            glBindVertexArray(0);
            last = System.nanoTime();
        } catch (Exception | Error ex) {
            // Drift runs in the launcher's process: a crash here would also take down Home and the remote's helper.
            android.util.Log.e("DriftActivity", "flight setup failed", ex);
            runOnUiThread(this::finish);
        }
    }

    public void onSurfaceChanged(GL10 gl, int w, int h) {
        glViewport(0, 0, w, h);
    }

    void mesh(int i, float[] data) {
        glBindVertexArray(arrays[i]);
        upload(data);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 4, GL_FLOAT, false, 16, 0);
    }

    void use(int id) {
        glUseProgram(id);
        glUniform4f(glGetUniformLocation(id, "state"), t, dx, dy, bank);
        glUniformMatrix3fv(glGetUniformLocation(id, "camera"), 1, false, camera, 0);
    }

    void ship(int id, int array) {
        glBindVertexArray(arrays[array]);
        glUseProgram(id);
        glUniform1f(glGetUniformLocation(id, "age"), crash);
        glUniform4f(glGetUniformLocation(id, "music"), bass, mids, treble, hue);
        glUniform3fv(glGetUniformLocation(id, "lamps[0]"), 3, lamps, 0);
        if (id == hull) glUniformMatrix3fv(glGetUniformLocation(id, "camera"), 1, false, camera, 0);
        glUniform4f(glGetUniformLocation(id, "helm"), bank, -dx * .32f, dy * .21f, thrust);
    }
    /** Stop before a surface, including when a fast step would cross the entire moon. */
    double clearance(double a, double b, double c, double radius, double step) {
        double ahead = a * camera[6] + b * camera[7] + c * camera[8];
        if (ahead <= 0 || ahead > step + radius) return step;
        double u = a - ahead * camera[6], v = b - ahead * camera[7], w = c - ahead * camera[8];
        double h = radius * radius - u * u - v * v - w * w;
        return h <= 0 ? step : Math.min(step, Math.max(0, ahead - Math.sqrt(h) - .01));
    }

    float wrap(float a) {
        return a - 100 * Math.round(a * .01f);
    }
    /** Award one point at closest approach, without counting direct hits or camera motion. */
    void passes(float ox, float oy, float oz) {
        float a = x - ox, b = y - oy, c = z - oz, step = a * a + b * b + c * c;
        if (step < .00001f) return;
        int old = points;
        for (int i = 0; i < seeds.length; i += 4) {
            float r = seeds[i + 3];
            if (r < .085f) continue;
            float u = wrap(seeds[i] - ox), v = wrap(seeds[i + 1] - oy), w = wrap(seeds[i + 2] - oz);
            float d2 = u * u + v * v + w * w;
            if (d2 > 100) {
                inside[i / 4] = false;
                continue;
            }
            float along = (u * a + v * b + w * c) / step;
            if (along < 0 || along >= 1 || inside[i / 4]) continue;
            inside[i / 4] = true;
            float gap = (float) Math.sqrt(Math.max(0, d2 - along * along * step)) - r;
            if (gap > .42f && gap < 3.5f) points++;
        }
        if (old != points) {
            int value = points;
            score.post(() -> score.setText(String.format(java.util.Locale.ROOT, "NEAR MISSES   %03d", value)));
        }
    }
    /** Rebuild a right-handed basis to avoid drift across long flights. */
    void unit(int i) {
        float len = Matrix.length(heading[i], heading[i + 1], heading[i + 2]);
        for (int j = i; j < i + 3; j++) heading[j] /= len;
    }

    void cross(int i, int a, int b) {
        for (int j = 0; j < 3; j++) {
            int u = (j + 1) % 3, v = (j + 2) % 3;
            heading[i + j] = heading[a + u] * heading[b + v] - heading[a + v] * heading[b + u];
        }
    }
    /** Where the flight was left: internal storage, read in onCreate so Drift picks up where it was. */
    private static final String PREFS = "drift";

    /**
     * Keeps the ship's position, heading and drive, the system's clock (so the moons are where they were) and the
     * near misses. A crash or an orbit is not kept: a crashed flight starts afresh, and an orbiting ship resumes
     * in free flight at the slowest drive. Main thread, with the GL thread paused.
     */
    private void save() {
        if (crash >= 0) return;
        StringBuilder h = new StringBuilder();
        for (float f : heading) h.append(f).append(',');
        getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit()
                .putLong("x", Double.doubleToRawLongBits(sx))
                .putLong("y", Double.doubleToRawLongBits(sy))
                .putLong("z", Double.doubleToRawLongBits(sz))
                .putLong("seconds", Double.doubleToRawLongBits(seconds))
                .putString("heading", h.toString())
                .putInt("gear", orbit != 0 || gear == 0 ? 1 : gear)
                .putInt("points", points)
                .apply();
    }

    /** Restores the flight save() kept; false when there is none, and the ship starts afresh. */
    private boolean restore() {
        android.content.SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String[] h = p.getString("heading", "").split(",");
        if (h.length != 16) return false;
        try {
            for (int i = 0; i < 16; i++) heading[i] = Float.parseFloat(h[i]);
        } catch (NumberFormatException e) {
            return false;
        }
        sx = Double.longBitsToDouble(p.getLong("x", 0));
        sy = Double.longBitsToDouble(p.getLong("y", 0));
        sz = Double.longBitsToDouble(p.getLong("z", 0));
        seconds = Double.longBitsToDouble(p.getLong("seconds", 0));
        gear = p.getInt("gear", 1);
        points = p.getInt("points", 0);
        return true;
    }

    /** Start clear of the rings, facing into the system from a new longitude. */
    void respawn() {
        float angle = random.nextFloat() * 360;
        double r = 370000 + random.nextDouble() * 64000;
        sx = 87000 - r * Math.sin(Math.toRadians(angle));
        sy = 16700 + (random.nextDouble() - .5) * .32 * r;
        sz = 245000 - r * Math.cos(Math.toRadians(angle));
        Matrix.setRotateM(heading, 0, angle + random.nextFloat() * 36 - 18, 0, 1, 0);
        crash = -1;
        gear = 1;
        lock = 0;
        align = false;
        dx = dy = bank = 0;
        java.util.Arrays.fill(inside, false);
    }

    double facing(double a, double b, double c) {
        return (a * heading[8] + b * heading[9] + c * heading[10]) / Math.sqrt(a * a + b * b + c * c);
    }
    /** Turn along the short arc to the selected world. Directional input returns manual control. */
    void guide(double a, double b, double c, float dt) {
        double right = a * heading[0] + b * heading[1] + c * heading[2];
        double up = a * heading[4] + b * heading[5] + c * heading[6];
        double forward = a * heading[8] + b * heading[9] + c * heading[10];
        double side = Math.hypot(right, up);
        if (side > .00001)
            Matrix.rotateM(
                    heading,
                    0,
                    (float) Math.min(65 * dt, Math.toDegrees(Math.atan2(side, forward))),
                    (float) (-up / side),
                    (float) (right / side),
                    0);
    }
    // Positive prompts offer capture. Negative prompts identify an active orbit.
    android.widget.TextView prompt;
    volatile int shown;
    int notice, orbit;
    double range, orbitTime;
    final double[] inward = new double[3], side = new double[3];
    /** Publish only transitions. OK acts on the prompt already displayed by the UI. */
    void announce(int state) {
        if (state == notice) return;
        notice = state;
        prompt.post(() -> {
            shown = state;
            prompt.setText(
                    state == 0
                            ? ""
                            : DriftRadar.names[Math.abs(state)]
                                    + (state > 0
                                            ? "    ·    OK   AUTO ORBIT"
                                            : "    ·    IN ORBIT     /     OK   DEPART"));
            prompt.setVisibility(state == 0 ? android.view.View.INVISIBLE : android.view.View.VISIBLE);
        });
    }
    /** Allow about five seconds at cruise. Reject off-course and planet-obstructed captures. */
    int approach() {
        double best = Double.MAX_VALUE;
        int target = 0;
        for (int i = 1; i < 7; i++) {
            int j = i * 3;
            double x = bodies[j], y = bodies[j + 1], z = bodies[j + 2], r = Math.sqrt(x * x + y * y + z * z);
            if (r >= best || r - radius[i] > Math.max(28000, 5 * C * DRIVE[gear])) continue;
            double cos = facing(x, y, z);
            if (cos < .84 || r * r * (1 - cos * cos) > Math.pow(9000 + 3 * radius[i], 2)) continue;
            if (lock != 0 && lock != i + 1) continue;
            if (!clearPath(x, y, z, r, i)) continue;
            best = r;
            target = i;
        }
        return target;
    }
    /** Check the straight approach corridor for intervening bodies. */
    boolean clearPath(double x, double y, double z, double r, int target) {
        for (int i = 0; i < 7; i++)
            if (i != target) {
                double a = bodies[i * 3], b = bodies[i * 3 + 1], c = bodies[i * 3 + 2];
                double f = Math.max(0, Math.min(1, (a * x + b * y + c * z) / (r * r)));
                a -= x * f;
                b -= y * f;
                c -= z * f;
                if (a * a + b * b + c * c < Math.pow(radius[i] + 500, 2)) return false;
            }
        return true;
    }
    /** Construct a moon-relative plane through the entry point and the ship's right axis. */
    void capture(int i) {
        int j = 3 * i;
        range = Math.hypot(Math.hypot(bodies[j], bodies[j + 1]), bodies[j + 2]);
        double dot = 0;
        for (int n = 0; n < 3; n++) {
            inward[n] = bodies[j + n] / range;
            dot += inward[n] * heading[n];
        }
        double len = Math.sqrt(1 - dot * dot);
        for (int n = 0; n < 3; n++) side[n] = (heading[n] - dot * inward[n]) / len;
        orbit = i;
        orbitTime = 0;
        lock = i + 1;
        gear = 0;
        dx = dy = 0;
        align = false;
    }
    /** Ease the radius to 3.4 moon radii while accelerating into a scenic one-minute circuit. */
    void circle(float dt) {
        orbitTime += dt;
        double rest = 3.4 * radius[orbit];
        range = rest + (range - rest) * Math.exp(-dt * 1.25);
        double angle = dt * .105 * (1 - Math.exp(-orbitTime * 1.6)) * Math.min(1, rest / range);
        double cos = Math.cos(angle), sin = Math.sin(angle);
        int j = orbit * 3;
        for (int n = 0; n < 3; n++) {
            double q = inward[n];
            inward[n] = q * cos - side[n] * sin;
            side[n] = side[n] * cos + q * sin;
        }
        sx += bodies[j] - range * inward[0];
        sy += bodies[j + 1] - range * inward[1];
        sz += bodies[j + 2] - range * inward[2];
        positions();
    }
    /** Exit along the orbital tangent, with a small outward bias for clearance. */
    void depart() {
        for (int n = 0; n < 3; n++) heading[8 + n] = (float) (side[n] - .18 * inward[n]);
        unit(8);
        cross(0, 4, 8);
        unit(0);
        cross(4, 8, 0);
        orbit = lock = 0;
        gear = 1;
        align = false;
        announce(0);
    }
    /** The equalizer's bars, and the bass at the last frame (a kick is a rise through .7). GL thread. */
    final float[] bars = new float[Spectrum.BANDS];

    float kick;
    /** Now playing's visual sync, read once per visit. */
    int syncMs = 60;

    /** The tallest bar in [from, to), capped at 1 for the shaders. */
    private float loudest(int from, int to) {
        float m = 0;
        for (int i = from; i < to; i++) m = Math.max(m, bars[i]);
        return Math.min(1, m);
    }

    /** Camera trails the helm. Both passes use the same orthonormal basis. */
    public void onDrawFrame(GL10 gl) {
        long now = System.nanoTime();
        float dt = Math.min(.075f, (now - last) * 1e-9f);
        last = now;
        t += dt;
        // The trim follows the same bars as Now playing's equalizer: the loudest bar in each third of the spectrum.
        // The spectrum already shapes rise and fall, so no further smoothing.
        radio.spectrum.step(android.os.SystemClock.elapsedRealtime(), syncMs, dt, true, bars);
        bass = loudest(0, Spectrum.BANDS / 3);
        mids = loudest(Spectrum.BANDS / 3, 2 * Spectrum.BANDS / 3);
        treble = loudest(2 * Spectrum.BANDS / 3, Spectrum.BANDS);
        if (bass > .7f && kick <= .7f) hue = (hue + .147f) % 1; // a strong kick turns the trim's colour
        kick = bass;
        int[] colors = radio.palette;
        for (int j = 0; j < 9; j++) {
            float channel = ((colors[j / 3] >> ((2 - j % 3) * 8)) & 255) / 255f;
            lamps[j] += (channel - lamps[j]) * Math.min(1, dt * 4);
        }
        if (crash >= 0) {
            crash += dt;
            if (crash > 2.65f) respawn();
        }
        // Planet-relative frame. The common stellar orbit cancels from relative positions.
        seconds += dt;
        double year = seconds * 2 * Math.PI / (10756 * 86400.);
        positions();
        if (orbit > 0) circle(dt);
        int k = crash >= 0 || orbit > 0 ? 0 : keys;
        if (align && crash < 0) {
            align = false;
            dx = dy = 0;
            if (lock > 0) lock = lock % 7 + 1;
            else {
                double best = -2;
                for (int i = 0; i < 7; i++) {
                    double f = facing(bodies[i * 3], bodies[i * 3 + 1], bodies[i * 3 + 2]);
                    if (f > best) {
                        best = f;
                        lock = i + 1;
                    }
                }
            }
        }
        if (k != 0 || crash >= 0) lock = 0;
        if (lock > 0) {
            int j = 3 * (lock - 1);
            guide(bodies[j], bodies[j + 1], bodies[j + 2], dt);
        }
        float u = (k >> 3 & 1) - (k >> 2 & 1), v = (k & 1) - (k >> 1 & 1);
        dx += (u - dx) * dt * 6;
        dy += (v - dy) * dt * 6;
        int drive = crash >= 0 ? 0 : gear;
        thrust += (drive * .25f - thrust) * dt * 4;
        bank += (-dx * .72f - bank) * dt * 5;
        // Input sets angular velocity. Releasing the pad leaves the course intact.
        Matrix.rotateM(heading, 0, dx * 51 * dt, 0, 1, 0);
        Matrix.rotateM(heading, 0, -dy * 43 * dt, 1, 0, 0);
        unit(8);
        cross(0, 4, 8);
        unit(0);
        cross(4, 8, 0);
        Matrix.rotateM(rotation, 0, heading, 0, bank * 12, 0, 0, 1);
        for (int i = 0; i < 9; i++) camera[i] = rotation[i + i / 3];
        double step = C * DRIVE[drive] * dt;
        double travel = step;
        boolean impact = false;
        for (int i = 0; i < 7; i++) {
            double u0 = bodies[3 * i], v0 = bodies[3 * i + 1], w0 = bodies[3 * i + 2];
            double limit = radius[i] + (i == 0 ? 232 : 25);
            travel = clearance(u0, v0, w0, limit, travel);
            impact |= u0 * u0 + v0 * v0 + w0 * w0 < limit * limit;
        }
        if (crash < 0 && (travel < step || impact)) {
            orbit = gear = drive = lock = 0;
            crash = 0;
        }
        double a = travel * camera[6], b = travel * camera[7], c = travel * camera[8];
        sx += a;
        sy += b;
        sz += c;
        for (int i = 0; i < 7; i++) {
            bodies[3 * i] -= a;
            bodies[3 * i + 1] -= b;
            bodies[3 * i + 2] -= c;
            if (i > 0) {
                for (int j = 0; j < 3; j++) moons[4 * i - 4 + j] = (float) (bodies[3 * i + j] / 60268);
                moons[4 * i - 1] = (float) (radius[i] / 60268);
            }
        }
        float ox = x, oy = y, oz = z;
        x += a / ROCK_KM;
        y += b / ROCK_KM;
        z += c / ROCK_KM;
        if (crash < 0 && orbit == 0 && drive <= 2) passes(ox, oy, oz);
        x = wrap(x);
        y = wrap(y);
        z = wrap(z);
        announce(crash >= 0 ? 0 : orbit > 0 ? -orbit : approach());
        radar.update(now, heading, bodies, orbit > 0 ? -1 : drive, crash >= 0 ? -1 : lock);
        glClear(GL_DEPTH_BUFFER_BIT);
        glDisable(GL_DEPTH_TEST);
        glBindVertexArray(0);
        use(backdrop);
        glUniform3f(
                glGetUniformLocation(backdrop, "center"),
                (float) (bodies[0] / 60268),
                (float) (bodies[1] / 60268),
                (float) (bodies[2] / 60268));
        glUniform4fv(glGetUniformLocation(backdrop, "moons[0]"), 6, moons, 0);
        glUniform1f(glGetUniformLocation(backdrop, "year"), (float) year);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glEnable(GL_DEPTH_TEST);
        glBindVertexArray(arrays[0]);
        use(rocks);
        glUniform3f(glGetUniformLocation(rocks, "flight"), x, y, z);
        if (crash < 0 && orbit == 0 && drive <= 2) glDrawArraysInstanced(GL_TRIANGLES, 0, count, 560);
        glClear(GL_DEPTH_BUFFER_BIT);
        ship(hull, 1);
        glDrawArrays(GL_TRIANGLES, 0, vertices);
        glDisable(GL_DEPTH_TEST);
        glEnable(GL_BLEND);
        glBlendFunc(GL_ONE, GL_ONE);
        if (crash < 0) {
            ship(halo, 2);
            glDrawArrays(GL_POINTS, 0, 2);
        } else {
            glBindVertexArray(0);
            glUseProgram(blast);
            glUniform1i(glGetUniformLocation(blast, "cloud"), 1);
            glUniform1f(glGetUniformLocation(blast, "age"), crash);
            glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            glUseProgram(sparks);
            glUniform1f(glGetUniformLocation(sparks, "age"), crash);
            glBlendFunc(GL_ONE, GL_ONE);
            glDrawArrays(GL_TRIANGLES, 0, 420 * 6);
        }
        glDisable(GL_BLEND);
    }
}
