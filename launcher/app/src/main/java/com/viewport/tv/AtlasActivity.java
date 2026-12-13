package com.viewport.tv;

import static android.opengl.GLES30.*;
import static java.lang.Math.*;

import android.app.Activity;
import android.graphics.*;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.os.Bundle;
import android.view.*;
import java.io.*;
import java.util.concurrent.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;
import org.json.*;

/** Offline travel reel. Only the GL thread owns time, navigation and texture uploads. */
public class AtlasActivity extends Activity implements GLSurfaceView.Renderer {
    AtlasSoundtrack music;
    GLSurfaceView view;
    Hud hud;
    File dir;
    Place[] places;
    final ExecutorService decoder = Executors.newSingleThreadExecutor();
    int earth, photo, index;
    int[] tex = new int[12];
    float[] frame = new float[9];
    float time, elapsed, fromLat, fromLon, lat, lon, duration = 1.4f, age;
    boolean settling, holding;
    static final float STEP = 5.6f, IDLE = 18;
    float idle, phase, arrival, initialLat, initialLon, tourFade;
    int reel, origin, heldPlace;
    int[] itinerary, prints;

    /** Two prints per pass keep longer albums from stalling the flight. */
    void sequence() {
        int rounds = 0;
        for (Place q : places) rounds = max(rounds, (q.pics.length() + 1) / 2);
        int size = places.length * rounds * 2;
        itinerary = new int[size];
        prints = new int[size];
        for (int j = 0; j < size; j++) {
            int stop = (j / 2) % places.length;
            itinerary[j] = stop;
            prints[j] = (j / (places.length * 2) * 2 + j % 2) % places[stop].pics.length();
        }
    }
    /** Preserve the visible print on unit 11 until the destination's first AVIF is ready. */
    void holdPrint() {
        int visible = frameAt(phase > STEP - .85f ? 1 : 0);
        int src = visible % 6;
        if (!loaded[src] || (holding && tourFade < .5f)) return;
        heldPlace = itinerary[visible];
        int unit = 5 + src, tmp = tex[11];
        tex[11] = tex[unit];
        tex[unit] = tmp;
        glActiveTexture(GL_TEXTURE11);
        glBindTexture(GL_TEXTURE_2D, tex[11]);
        glActiveTexture(GL_TEXTURE0 + unit);
        glBindTexture(GL_TEXTURE_2D, tmp);
        holding = true;
    }
    /** Begin a fresh two-photo visit. Navigation never changes the side-by-side framing. */
    void visit(int next) {
        if (!album) holdPrint();
        album = false;
        ticket++;
        resetFrames();
        initialLat = lat;
        initialLon = lon;
        arrival = 0;
        phase = 0;
        idle = 0;
        tourFade = 0;
        int offset = wrap(next - itinerary[reel], places.length);
        reel = wrap(reel - reel % 2 + 2 * offset, itinerary.length);
        origin = reel;
        fly(next);
        queueFrames();
        hud.sync();
    }
    /** Only warm the next few slots. The GL thread discards stale work after a jump. */
    void queueFrames() {
        int token = ticket;
        for (int i = 0; i < 5; i++) {
            int j = wrap(reel + i, itinerary.length), slot = j % 6;
            if (cache[slot] == j) continue;
            cache[slot] = j;
            loaded[slot] = false;
            String file = places[itinerary[j]].pics.optString(prints[j]);
            decoder.execute(() -> {
                if (token != ticket) return;
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 2;
                Bitmap b = BitmapFactory.decodeFile(new File(dir, "gallery/" + file).getPath(), options);
                if (b != null)
                    view.queueEvent(() -> {
                        if (token != ticket || cache[slot] != j) {
                            b.recycle();
                            return;
                        }
                        upload(5 + slot, b);
                        loaded[slot] = true;
                    });
            });
        }
    }

    int frameAt(int offset) {
        return wrap(reel + offset, itinerary.length);
    }

    float pow3(float x) {
        return x * x * x;
    }

    void cruise(float dt) {
        if (loaded[reel % 6]) {
            float before = tourFade;
            tourFade = min(1, tourFade + dt * 1.3f);
            if (holding && before < .5f && tourFade >= .5f) hud.sync();
            if (tourFade >= 1) holding = false;
            if (!settling && (phase < STEP - 1.75f || loaded[frameAt(1) % 6])) phase += dt;
        }
        if (settling) {
            elapsed += dt;
            float f = ease(elapsed / duration);
            Place q = places[index];
            lat = mix(fromLat, q.lat, f);
            lon = fromLon + f * (float) atan2(sin(q.lon - fromLon), cos(q.lon - fromLon));
            orient();
            if (f >= 1) {
                settling = false;
                initialLat = lat;
                initialLon = lon;
            }
            return;
        }
        if (phase >= STEP) {
            reel = frameAt(1);
            phase -= STEP;
            queueFrames();
        }
        float clock = phase + (reel % 2) * STEP;
        // Cross a destination on a slow eastward drift, easing into the next leg without a zoom.
        int start = reel - reel % 2;
        Place here = places[itinerary[start]];
        int step = clock < STEP ? -2 : 2;
        Place other = places[itinerary[wrap(start + step, itinerary.length)]];

        float f = (clock - STEP) / STEP;
        float delta = (float) atan2(sin(other.lon - here.lon), cos(other.lon - here.lon));
        // Share the same midpoint between adjacent legs. Longer ocean crossings ease around each stop, and close
        // neighbours keep moving without a zoom or reversal.
        float size = abs(delta);
        float flight = .5f * mix(abs(f), pow3(abs(f)), min(.96f, size * 2.3f));
        float x = here.lon + delta * flight;
        float y = mix(here.lat, other.lat, flight) + .027f * (float) sin(PI * f);
        if (start == origin && clock < STEP && arrival < STEP + 1) {
            x = here.lon;
            y = here.lat + .014f * (float) sin(PI * f);
        }
        arrival += dt;
        float enter = ease(arrival / 2.8f);
        lat = mix(initialLat, y, enter);
        lon = initialLon + enter * (float) atan2(sin(x - initialLon), cos(x - initialLon));
        orient();
        int next = itinerary[frameAt(phase > STEP - .83f ? 1 : 0)];
        if (next != index) {
            index = next;
            hud.sync();
        }
    }

    /** Each place's neighbour in the four remote directions, sized once places.json is read. */
    int[][] exits;

    volatile boolean album;
    int focus;
    float fade;
    long last, repeat;
    final int[] cache = new int[6];
    final boolean[] loaded = new boolean[6];
    volatile int ticket;

    int slot(int i) {
        return wrap(i, min(6, places[index].pics.length()));
    }

    int wrap(int i, int n) {
        return (i % n + n) % n;
    }

    static class Place {
        String title, region;
        float lat, lon;
        JSONArray pics;

        Place(JSONObject o) throws Exception {
            title = o.getString("name");
            region = o.getString("region");
            lat = (float) toRadians(o.getDouble("lat"));
            lon = (float) toRadians(o.getDouble("lon"));
            pics = o.getJSONArray("pics");
        }
    }

    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        dir = getExternalFilesDir(null);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try {
            JSONArray list = new JSONArray(read(new FileInputStream(new File(dir, "places.json"))));
            places = new Place[list.length()];
            for (int i = 0; i < places.length; i++) places[i] = new Place(list.getJSONObject(i));
        } catch (Exception e) {
            finish();
            return;
        }
        // The tour picks up where it was left: the place by name, so an edited places.json still finds it.
        android.content.SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String lastPlace = prefs.getString(PREF_PLACE, null);
        int lastReel = prefs.getInt(PREF_REEL, -1);
        Place start = places[0];
        for (Place q : places) if (q.title.equals(lastPlace)) start = q;
        java.util.Arrays.sort(places, (a, b) -> Float.compare(a.lon, b.lon));
        index = java.util.Arrays.asList(places).indexOf(start);
        fromLat = lat = start.lat;
        fromLon = lon = start.lon;
        exits = new int[places.length][4];
        for (int i = 0; i < places.length; i++) for (int j = 0; j < 4; j++) exits[i][j] = neighbor(i, j);
        java.util.Arrays.fill(cache, Integer.MIN_VALUE);
        sequence();
        // The saved pass also keeps which of the place's photos were showing, if it still belongs to that place.
        reel = lastReel >= 0 && lastReel < itinerary.length && itinerary[lastReel] == index
                ? lastReel - lastReel % 2
                : 2 * index;
        origin = reel;
        initialLat = lat;
        initialLon = lon - .21f;
        for (int t = 0; t < TEXTURES.length; t++) decoding[t] = Scenes.decode(this, asset(TEXTURES[t]));
        hud = new Hud();
        music = new AtlasSoundtrack(this, hud);
        view = new GLSurfaceView(this);
        view.setEGLContextClientVersion(3);
        view.getHolder().setFixedSize(1280, 720);
        view.setRenderer(this);
        setContentView(view);
        addContentView(hud, new android.widget.FrameLayout.LayoutParams(-1, -1));
    }

    protected void onPause() {
        Scenes.resumed(false);
        if (places != null) {
            getSharedPreferences(PREFS, MODE_PRIVATE)
                    .edit()
                    .putString(PREF_PLACE, places[index].title)
                    .putInt(PREF_REEL, reel)
                    .apply();
        }
        if (view != null) Scenes.snapshot(this, Scenes.ATLAS, view);
        if (view != null) {
            music.stop();
            view.onPause();
        }
        super.onPause();
    }

    protected void onResume() {
        super.onResume();
        Scenes.resumed(true);
        if (view != null) {
            music.start();
            last = 0;
            view.onResume();
            view.queueEvent(() -> {
                if (album) visit(index);
            });
        }
    }

    protected void onDestroy() {
        if (music != null) music.close();
        decoder.shutdownNow();
        super.onDestroy();
    }

    public boolean dispatchKeyEvent(KeyEvent e) {
        if (Scenes.overviewKey(this, e)) return true;
        int k = e.getKeyCode();
        if (view == null
                || !(k >= 19 && k <= 23
                        || k == 66
                        || k == 4
                        || k == KeyEvent.KEYCODE_CHANNEL_UP
                        || k == KeyEvent.KEYCODE_CHANNEL_DOWN)) return super.dispatchKeyEvent(e);
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        long now = e.getEventTime();
        if (e.getRepeatCount() != 0 && (k > 22 || k < 19 || now - repeat < 480)) return true;
        if (k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            if (k == KeyEvent.KEYCODE_CHANNEL_UP) music.sessions.next();
            else music.sessions.previous();
            return true;
        }
        repeat = now;
        view.queueEvent(() -> {
            idle = 0;
            if (k == KeyEvent.KEYCODE_BACK) {
                if (album) visit(index);
                else runOnUiThread(this::finish);
            } else if (k == 23 || k == 66) {
                if (album) {
                    visit(index);
                    return;
                }
                focus = prints[frameAt(phase > STEP - .83f ? 1 : 0)];
                album = true;
                holding = false;
                ticket++;
                age = fade = 0;
                resetFrames();
                prepare();
                hud.sync();
            } else if (album) {
                focus += k == 22 || k == 20 ? 1 : -1;
                age = 0;
                prepare();
                hud.sync();
            } else {
                int next = exits[index][k - 19];
                if (next != index) visit(next);
            }
        });
        return true;
    }
    /** Local east and north offsets. Reject wrong-way stops and penalize diagonal detours. */
    int neighbor(int origin, int dir) {
        Place p = places[origin];
        int choice = origin;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < places.length; i++) {
            if (i == origin) continue;
            Place q = places[i];
            double gap = q.lon - p.lon;
            double e = atan2(sin(gap), cos(gap)) * cos(.5 * (q.lat + p.lat)), n = q.lat - p.lat;
            double range = hypot(e, n), along = (dir == 0 ? n : dir == 1 ? -n : dir == 2 ? -e : e);
            if (along < .51 * range) continue;
            double cost = (range + .11) * pow(range / along, 2.2);
            if (cost < best) {
                best = cost;
                choice = i;
            }
        }
        return choice;
    }

    void fly(int next) {
        fromLat = lat;
        fromLon = lon;
        index = next;
        Place p = places[next];
        double dl = atan2(sin(p.lon - lon), cos(p.lon - lon));
        double arc = hypot(dl * cos((lat + p.lat) * .5), p.lat - lat);
        duration = .48f + (float) sqrt(arc) * 1.15f;
        elapsed = 0;
        settling = arc > .00001;
    }

    String read(InputStream input) throws Exception {
        try (java.util.Scanner s = new java.util.Scanner(input, "UTF-8").useDelimiter("\\A")) {
            return s.next();
        }
    }

    int program(String vertex, String frag) throws Exception {
        int id = glCreateProgram();
        for (int stage : new int[] {GL_VERTEX_SHADER, GL_FRAGMENT_SHADER}) {
            int sh = glCreateShader(stage);
            glShaderSource(
                    sh, stage == GL_VERTEX_SHADER ? vertex : read(getAssets().open("atlas/" + frag)));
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

    /** Where the tour was left; internal storage, as place names are private. */
    private static final String PREFS = "atlas", PREF_PLACE = "place", PREF_REEL = "reel";

    /** The globe's textures, in texture-unit order. */
    private static final String[] TEXTURES = {"daymap", "nightmap", "clouds", "sky"};
    /** The textures decoding since onCreate; each is used once, as a resumed GL context reloads from the assets. */
    @SuppressWarnings("unchecked")
    private final java.util.concurrent.Future<Bitmap>[] decoding = new java.util.concurrent.Future[TEXTURES.length];

    /** The starfield is the same generated texture as one of Drift's sky faces. */
    private static String asset(String name) {
        return name.equals("sky") ? "drift/face4.jpg" : "atlas/" + name + ".jpg";
    }

    /** Texture {@code i}: the decode started in onCreate if still unused, else a fresh decode. GL thread. */
    private Bitmap texture(int i) throws Exception {
        java.util.concurrent.Future<Bitmap> started = decoding[i];
        decoding[i] = null;
        if (started != null) return started.get();
        try (InputStream in = getAssets().open(asset(TEXTURES[i]))) {
            return BitmapFactory.decodeStream(in);
        }
    }

    void upload(int i, Bitmap b) {
        glActiveTexture(GL_TEXTURE0 + i);
        glBindTexture(GL_TEXTURE_2D, tex[i]);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0);
        b.recycle();
    }

    public void onSurfaceCreated(GL10 gl, EGLConfig cfg) {
        try {
            earth = program(
                    "#version 300 es\nout vec2 uv;void main(){uv=vec2(gl_VertexID==1?2.:0.,gl_VertexID==2?2.:0.);gl_Position=vec4(uv*vec2(2,-2)+vec2(-1,1),0,1);}",
                    "earth.frag");
            photo = program(read(getAssets().open("atlas/photo.vert")), "photo.frag");
            glGenTextures(12, tex, 0);
            glUseProgram(earth);
            int i = 0;
            for (String name : TEXTURES) {
                upload(i, texture(i));
                glUniform1i(glGetUniformLocation(earth, name), i++);
            }
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            float[] lats = new float[places.length], lons = new float[places.length];
            for (int p = 0; p < places.length; p++) {
                lats[p] = (float) Math.toDegrees(places[p].lat);
                lons[p] = (float) Math.toDegrees(places[p].lon);
            }
            upload(4, Bitmap.createBitmap(AtlasMarks.draw(lats, lons, 2048), 2048, 1024, Bitmap.Config.ARGB_8888));
            glUniform1i(glGetUniformLocation(earth, "marks"), 4);
            ticket++;
            holding = false;
            resetFrames();
            if (album) prepare();
            else queueFrames();
            hud.sync();
        } catch (Exception | Error e) {
            // Atlas runs in the launcher's process: a crash here would also take down Home and the remote's helper.
            android.util.Log.e("AtlasActivity", "globe setup failed", e);
            runOnUiThread(this::finish);
        }
    }

    public void onSurfaceChanged(GL10 gl, int w, int h) {
        glViewport(0, 0, w, h);
    }
    /** Keep the previous, current and upcoming prints resident. No AVIF work during globe navigation. */
    void resetFrames() {
        java.util.Arrays.fill(cache, Integer.MIN_VALUE);
        java.util.Arrays.fill(loaded, false);
    }

    void prepare() {
        Place p = places[index];
        int n = p.pics.length(), token = ticket;
        for (int step = 0; step < min(6, n); step++) {
            int id = focus + step - (n > 6 ? 1 : 0), slot = slot(id);
            int key = wrap(id, n);
            if (cache[slot] == key) continue;
            cache[slot] = key;
            loaded[slot] = false;
            String file = p.pics.optString(wrap(id, n));
            decoder.execute(() -> {
                if (token != ticket) return;
                Bitmap b = BitmapFactory.decodeFile(new File(dir, "gallery/" + file).getPath());
                if (b != null)
                    view.queueEvent(() -> {
                        if (token != ticket || cache[slot] != key) {
                            b.recycle();
                            return;
                        }
                        upload(5 + slot, b);
                        loaded[slot] = true;
                    });
            });
        }
    }

    float ease(float v) {
        v = min(1, max(0, v));
        return v * v * (3 - 2 * v);
    }

    float mix(float a, float b, float f) {
        return a + (b - a) * f;
    }

    void orient() {
        float u = (float) sin(lon), v = (float) cos(lon), j = (float) sin(lat), k = (float) cos(lat);
        frame[0] = v;
        frame[1] = 0;
        frame[2] = -u;
        frame[3] = -j * u;
        frame[4] = k;
        frame[5] = -j * v;
        frame[6] = k * u;
        frame[7] = j;
        frame[8] = k * v;
    }

    void globe() {
        Place dest = places[index];
        float k = (float) cos(dest.lat);
        glUseProgram(earth);
        glUniform1f(glGetUniformLocation(earth, "fade"), album ? fade : 0);
        glUniform3f(
                glGetUniformLocation(earth, "target"),
                k * (float) sin(dest.lon),
                (float) sin(dest.lat),
                k * (float) cos(dest.lon));
        glUniformMatrix3fv(glGetUniformLocation(earth, "basis"), 1, false, frame, 0);
        glUniform1f(glGetUniformLocation(earth, "t"), time);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    void card(int i, float x, float y, float w, float h, float yaw, float roll, float opacity, float border) {
        int texture = i == -1 && !album ? 6 : album ? slot(i) : frameAt(i) % 6;
        if (opacity < .001f || texture != 6 && !loaded[texture]) return;
        float ratio = w / h * 9 / 16,
                zoom =
                        1
                                + .022f
                                        * (1
                                                + (float) sin(time * .29
                                                        + (album ? wrap(i, places[index].pics.length()) : frameAt(i))));
        glUseProgram(photo);
        glUniform1i(glGetUniformLocation(photo, "photo"), 5 + texture);
        glUniform2f(glGetUniformLocation(photo, "glassTime"), album ? 0 : 1, time);
        glUniform4f(glGetUniformLocation(photo, "rect"), x, y, w, h);
        glUniform4f(
                glGetUniformLocation(photo, "pose"),
                yaw,
                roll,
                opacity * (album ? fade : texture == 6 ? 1 : tourFade),
                border);
        glUniform4f(glGetUniformLocation(photo, "crop"), min(1, ratio) / zoom, min(1, 1 / ratio) / zoom, 0, 0);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    }
    /** Two side prints recede in perspective behind the centre. */
    void wheel(float f, int n) {
        for (int layer = 1; layer >= 0; layer--)
            for (int i = -1; i <= 2; i++) {
                float d = i - f;
                if ((abs(d) > .5 ? 1 : 0) != layer) continue;
                float dist = min(1, abs(d)), w = 1320 - 520 * dist;
                int id = i < 0 ? focus - 1 : focus + i;
                card(id, 960 + 910 * d, 508 + dist * 46, w, w * .5625f, -.66f * d, 0, 1, 2);
            }
    }

    void photos(float dt) {
        int n = places[index].pics.length();
        for (int j = 0; j < min(n, 2); j++) if (!loaded[slot(focus + j)]) return;
        fade = min(1, fade + dt * 2.8f);
        age += dt;
        float f = ease((age - 3.25f) / 1.45f);
        wheel(f, n);
        if (age >= 4.7f) {
            focus++;
            age = 0;
            prepare();
            hud.sync();
        }
    }
    /** Reflected glass slides glide through the same eased transition. */
    void sideBySide() {
        float f = ease(ease((phase - STEP + 1.7f) / 1.7f));
        float lift = 7 * (float) sin(time * .55f);
        if (holding) glass(-1, 0, 1, lift);
        glass(0, -f, 1 - ease(f), lift);
        glass(1, 1 - f, ease(f), lift);
    }

    void glass(int j, float d, float opacity, float lift) {
        float x = 1390 + d * 395, y = 456 + lift + abs(d) * 42, w = 889 - abs(d) * 178;
        float tilt = -.075f - d * .77f;
        card(j, x, y + w * .5625f + 12, w, w * .5625f, tilt, 0, opacity, -2);
        card(j, x, y, w, w * .5625f, tilt, 0, opacity, 1);
    }

    public void onDrawFrame(GL10 gl) {
        long now = System.nanoTime();
        float dt = last == 0 ? 0 : min(.067f, (now - last) * 1e-9f);
        last = now;
        time += dt;
        if (album) {
            idle += dt;
            if (idle >= IDLE) visit(index);
        }
        if (!album) {
            cruise(dt);
            globe();
            sideBySide();
        } else {
            glClearColor(.027f, .035f, .045f, 1);
            glClear(GL_COLOR_BUFFER_BIT);
            if (fade < 1) {
                globe();
            }
            photos(dt);
        }
    }
    /** Labels change on selection only. Pins and camera are drawn together in GL. */
    final class Hud extends View {
        final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Typeface serif = Typeface.create("serif", Typeface.NORMAL);

        int selected, pic;
        boolean open;

        Hud() {
            super(AtlasActivity.this);
        }

        synchronized void sync() {
            selected = holding && tourFade < .5f ? heldPlace : index;
            open = album;
            pic = focus;
            postInvalidateOnAnimation();
        }

        void text(Canvas c, String msg, float x, float y, float size, int color, boolean title) {
            pen.setTypeface(title ? serif : Typeface.DEFAULT);
            pen.setTextSize(size);
            pen.setLetterSpacing(title ? -.03f : .08f);
            pen.setColor(color);
            c.drawText(msg, x, y, pen);
        }

        protected synchronized void onDraw(Canvas c) {
            c.scale(getWidth() / 1920f, getHeight() / 1080f);
            Place p = places[selected];
            int white = 0xfffffaf1, muted = 0xffacc3da, cyan = 0xff88dff4;
            pen.setShadowLayer(9, 0, 2, 0xff030914);
            pen.setTextAlign(Paint.Align.LEFT);
            pen.setTextAlign(Paint.Align.RIGHT);
            if (!open) music.draw(c);
            if (open) text(c, "BACK    RETURN", 1840, 77, 23, white, false);
            if (open) {
                pen.setTextAlign(Paint.Align.LEFT);
                text(c, p.title, 81, 977, 60, white, true);
                text(c, p.region.toUpperCase(java.util.Locale.ROOT), 84, 1022, 20, muted, false);
                pen.setTextAlign(Paint.Align.RIGHT);
                text(c, (1 + wrap(pic, p.pics.length())) + "   /   " + p.pics.length(), 1836, 960, 25, cyan, false);
                text(c, "‹  ›   PHOTO", 1836, 1015, 21, muted, false);
                return;
            }
            String region = p.region.toUpperCase(java.util.Locale.ROOT);
            pen.setTextAlign(Paint.Align.CENTER);

            text(c, p.title, 1390, 849, p.title.length() > 14 ? 62 : 77, white, true);
            text(c, region, 1390, 908, 22, 0xffa2fff0, false);
        }
    }
}
