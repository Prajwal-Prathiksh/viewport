package com.viewport.tv;

import static android.opengl.GLES30.*;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLUtils;
import android.util.Log;
import java.io.*;

/** Composites three scrolling cloud layers over a baked sky on the GL thread. */
final class WeatherSky {
    private final AssetManager assets;
    private final int[] textures = new int[5];
    private static final int CLOUD_W = 960, CLOUD_H = 540;
    private int target, present, stars, displayWidth, displayHeight;
    private int drift, night, shimmer;
    private static final long MAX_STEP_NS = 50_000_000L;
    private long last, tick;
    /** Seconds of motion shown so far, the time base of every drift, twinkle, particle and strike. */
    private double clock;

    private final int[] intervals = new int[1200];
    private int count;
    volatile WeatherScene scene = WeatherScene.CLEAR;
    private WeatherScene previous;
    private int sky, fall, code, zenith, horizon, contrast, flash, tile, kind, time;
    private final java.util.Random random = new java.util.Random();
    private double strike, next, echo;
    private float origin, width;
    private boolean visible;

    WeatherSky(AssetManager assets) {
        this.assets = assets;
    }

    /** Compile once per context and preserve diagnostics for TV driver failures. */
    private static int compile(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        int[] ok = new int[1];
        glGetShaderiv(shader, GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException(glGetShaderInfoLog(shader));
        return shader;
    }

    /** Retain only the linked executable on the driver. */
    private int program(String vertex, String fragment) {
        int p = glCreateProgram();
        int v = compile(GL_VERTEX_SHADER, Shaders.load(assets, "weather_" + vertex, "")),
                f = compile(GL_FRAGMENT_SHADER, Shaders.load(assets, "weather_" + fragment, ""));
        glAttachShader(p, v);
        glAttachShader(p, f);
        glLinkProgram(p);
        glDeleteShader(v);
        glDeleteShader(f);
        int[] ok = new int[1];
        glGetProgramiv(p, GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException(glGetProgramInfoLog(p));
        return p;
    }

    /** One seed per instance gives rain and snow stable depth and independent phases. */
    private void seeds() {
        int n = 0;
        for (WeatherScene s : WeatherScene.values()) n = Math.max(n, s.count);
        java.nio.FloatBuffer data = java.nio.ByteBuffer.allocateDirect(n * 16)
                .order(java.nio.ByteOrder.nativeOrder())
                .asFloatBuffer();
        while (data.hasRemaining()) data.put(random.nextFloat());
        data.flip();
        int[] vbo = new int[1];
        glGenBuffers(1, vbo, 0);
        glBindBuffer(GL_ARRAY_BUFFER, vbo[0]);
        glBufferData(GL_ARRAY_BUFFER, n * 16, data, GL_STATIC_DRAW);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 4, GL_FLOAT, false, 16, 0);
        glVertexAttribDivisor(0, 1);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
    }

    /** Cache both programs and the four shared textures on the GL thread. */
    void create() {
        try {
            fall = program("fall.vert", "fall.frag");
            kind = glGetUniformLocation(fall, "kind");
            time = glGetUniformLocation(fall, "time");
            seeds();
            present = program("sky.vert", "present.frag");
            glUseProgram(present);
            glUniform1i(glGetUniformLocation(present, "field"), 3);
            stars = glGetUniformLocation(present, "stars");
            shimmer = glGetUniformLocation(present, "shimmer");
            sky = program("sky.vert", "sky.frag");
            glUseProgram(sky);
            drift = glGetUniformLocation(sky, "drift");
            night = glGetUniformLocation(sky, "night");
            code = glGetUniformLocation(sky, "code");
            zenith = glGetUniformLocation(sky, "zenith");
            horizon = glGetUniformLocation(sky, "horizon");
            contrast = glGetUniformLocation(sky, "contrast");
            flash = glGetUniformLocation(sky, "flash");
            tile = glGetUniformLocation(sky, "tile");
            glUniform1i(glGetUniformLocation(sky, "clouds"), 1);
            glUniform1i(glGetUniformLocation(sky, "bolt"), 2);
            glGenTextures(5, textures, 0);
            upload(0, "day.webp");
            upload(1, "night.webp");
            glActiveTexture(GL_TEXTURE1);
            upload(2, "volume.webp");
            glActiveTexture(GL_TEXTURE2);
            upload(3, "bolt.webp");
            cloudTarget();
            glActiveTexture(GL_TEXTURE0);
            glDisable(GL_DITHER);
            clock = 0;
            tick = 0;
            last = 0;
            previous = null;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Bilinear reconstruction is confined to the sky. Stars and precipitation retain display resolution. */
    private void cloudTarget() {
        glActiveTexture(GL_TEXTURE3);
        glBindTexture(GL_TEXTURE_2D, textures[4]);
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, CLOUD_W, CLOUD_H);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        int[] buffer = new int[1];
        glGenFramebuffers(1, buffer, 0);
        target = buffer[0];
        glBindFramebuffer(GL_FRAMEBUFFER, target);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, textures[4], 0);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException("Cloud framebuffer unavailable");
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
    }

    /** Only the horizontal axis tiles. */
    private void upload(int index, String name) throws IOException {
        try (InputStream in = assets.open("weather/" + name)) {
            Bitmap bitmap = BitmapFactory.decodeStream(in);
            glBindTexture(GL_TEXTURE_2D, textures[index]);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0);
            bitmap.recycle();
        }
    }

    /** Called on the GL thread when the output surface changes size. */
    void resize(int w, int h) {
        displayWidth = w;
        displayHeight = h;
    }

    /** Supply normalised channels for the deck gradient. */
    private void tint(int location, int rgb) {
        glUniform3f(location, (rgb >> 16) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f);
    }

    /** Storms start quietly, then alternate interior flashes with branching strikes and occasional echoes. */
    private void lightning(double t, boolean entering) {
        if (entering || t >= next) {
            strike = entering ? t + 2 : t;
            next = strike + 2.0 + random.nextDouble() * 3.0;
            echo = random.nextFloat() < .27f ? strike + .38 + random.nextDouble() * .22 : Double.POSITIVE_INFINITY;
            origin = entering ? .425f : .325f + random.nextFloat() * .23f;
            visible = entering || random.nextFloat() < .63f;
            width = (entering || random.nextBoolean() ? 1 : -1) * (2.2f + random.nextFloat() * .55f);
            int id = random.nextInt(4);
            glUniform2f(tile, id % 2, id / 2);
        }
        double age = t - strike;
        if (t >= echo) {
            age = t - echo;
            if (strike != echo) {
                strike = echo;
                origin += .045f;
                width = -width;
                visible = true;
            }
        }
        float pulse = 0;
        if (age >= 0 && age < 1.1) {
            pulse = (float) (.84 * Math.exp(-age * 22));
            if (age >= .115) pulse += Math.exp(-Math.max(0, age - .19) * 6.4);
        }
        glUniform4f(flash, pulse, origin, visible ? pulse * pulse : 0, width);
    }

    /**
     * GL thread. Starts a run of moving frames. The sky's clock advances only between frames that are actually
     * drawn, so clouds never leap ahead to catch up with time spent in the held first buffer, and that buffer stays
     * out of the render interval sample.
     */
    void beginTiming() {
        last = 0;
        tick = 0;
    }

    /** Seed positions stay on the GPU. Only time and the flash envelope change each frame. */
    void draw() {
        long now = System.nanoTime();
        WeatherScene mode = scene;
        // A late frame advances the motion by at most one long frame, so a stall shows as a pause, never a jump.
        if (tick != 0) clock += Math.min(now - tick, MAX_STEP_NS) * 1e-9;
        tick = now;
        double t = clock;
        glUseProgram(sky);
        if (previous != mode) {
            glBindTexture(GL_TEXTURE_2D, textures[mode.night ? 1 : 0]);
            glUniform1i(night, mode.night ? 1 : 0);
            glUniform1i(code, mode.code);
            tint(zenith, mode.top);
            tint(horizon, mode.bottom);
            glUniform1f(contrast, mode.contrast);
            glUniform4f(flash, 0, 0, 0, 0);
        }
        if (mode.code == 95) lightning(t, previous != mode);
        glUniform3f(drift, (float) (t * mode.speed / 460 % 1), (float) (t * mode.speed / 265 % 1), (float)
                (t * mode.speed / 172 % 1));
        glBindFramebuffer(GL_FRAMEBUFFER, target);
        glViewport(0, 0, CLOUD_W, CLOUD_H);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(0, 0, displayWidth, displayHeight);
        glUseProgram(present);
        glUniform1i(stars, mode.night && mode.code <= 3 ? 1 : 0);
        glUniform2f(shimmer, (float) Math.sin(t * 1.8) * .48f, (float) Math.cos(t * 1.23) * .48f);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        if (mode.count > 0) {
            glUseProgram(fall);
            glUniform1i(kind, mode.particles);
            glUniform1f(time, (float) t);
            glEnable(GL_BLEND);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, mode.count);
            glDisable(GL_BLEND);
        }
        if (last == 0 || previous != mode) count = 0;
        else if (count < intervals.length) {
            intervals[count++] = (int) ((now - last) / 1000);
            if (count == intervals.length) report(mode);
        }
        previous = mode;
        last = now;
    }

    /** One report per scene measures render starts including swap waits, not GPU execution time. */
    private void report(WeatherScene mode) {
        long total = 0;
        int late = 0;
        for (int us : intervals) {
            total += us;
            if (us > 25000) late++;
        }
        java.util.Arrays.sort(intervals);
        Log.i(
                "Viewport.Weather",
                "scene=" + mode + " frames=" + count + " fps=" + count * 1e6 / total + " over25ms=" + late + " p90us="
                        + intervals[1079] + " p99us=" + intervals[1187]);
    }
}
