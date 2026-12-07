package com.viewport.tv;

import android.content.res.AssetManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Reads GLSL ES shaders from {@code assets/shaders/} and prepares them for the driver, which knows neither of the two
 * things the files use: a line {@code #include "name"} is replaced by that file (one level, for shared snippets such as
 * grade.glsl), and {@code defines} (e.g. {@code "#define PTS 192\n"}) go in right after the {@code #version} line, so
 * sizes stay defined once, in Java. scripts/check_shaders.py prepares them the same way and compiles them with
 * glslangValidator in CI; keep the two in step.
 */
final class Shaders {
    private Shaders() { }

    /** Any thread; a missing or unreadable file is a packaging bug, so it throws rather than drawing nothing. */
    static String load(AssetManager assets, String name, String defines) {
        StringBuilder out = new StringBuilder();
        String[] lines = read(assets, name).split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String t = line.trim();
            if (t.startsWith("#include \"") && t.endsWith("\"")) {
                out.append(read(assets, t.substring(10, t.length() - 1)));
            } else {
                out.append(line);
            }
            if (i < lines.length - 1) out.append('\n');
            if (i == 0 && t.startsWith("#version")) out.append(defines);
        }
        return out.toString();
    }

    /** One file from assets/shaders/ as it is (AGSL needs no preparing). */
    static String read(AssetManager assets, String name) {
        try (InputStream in = assets.open("shaders/" + name)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            return b.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            throw new IllegalStateException("shader " + name, e);
        }
    }
}
