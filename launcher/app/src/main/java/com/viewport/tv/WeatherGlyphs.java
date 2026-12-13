package com.viewport.tv;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/** Weather glyphs drawn from paths, so they stay sharp at any size; main thread only (shared paints and paths). */
final class WeatherGlyphs {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path tmp = new Path();

    WeatherGlyphs() {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
    }

    /** Draws the glyph for a WMO code centred on (cx, cy), fitting a square of side s. */
    void draw(Canvas c, int code, boolean day, float cx, float cy, float s) {
        switch (GlassWeatherIcon.group(code)) {
            case GlassWeatherIcon.CLEAR:
                if (day) sun(c, cx, cy, s * 0.5f);
                else moon(c, cx, cy, s * 0.42f);
                break;
            case GlassWeatherIcon.PARTLY:
                if (day) sun(c, cx - s * 0.16f, cy - s * 0.14f, s * 0.36f);
                else moon(c, cx - s * 0.14f, cy - s * 0.16f, s * 0.3f);
                cloud(c, cx + s * 0.06f, cy + s * 0.1f, s * 0.78f, 0xFFF4F7FB, 0xFFC9D3E0);
                break;
            case GlassWeatherIcon.CLOUDY:
                if (!day) moon(c, cx + s * .20f, cy - s * .18f, s * .30f);
                else cloud(c, cx + s * 0.12f, cy - s * 0.1f, s * 0.6f, 0xFF9AA6B6, 0xFF6E7A8C);
                cloud(c, cx - s * 0.04f, cy + s * 0.06f, s * 0.86f, 0xFFE9EEF4, 0xFFB4BFCD);
                break;
            case GlassWeatherIcon.FOG:
                cloud(c, cx, cy - s * 0.14f, s * 0.78f, 0xFFDDE3EA, 0xFFA9B4C2);
                stroke.setShader(null);
                stroke.setColor(0xCCE6ECF2);
                stroke.setStrokeWidth(s * 0.06f);
                for (int i = 0; i < 3; i++) {
                    float y = cy + s * (0.2f + i * 0.11f), off = (i % 2 == 0 ? -1 : 1) * s * 0.06f;
                    c.drawLine(cx - s * 0.34f + off, y, cx + s * 0.34f + off, y, stroke);
                }
                break;
            case GlassWeatherIcon.DRIZZLE:
            case GlassWeatherIcon.RAIN: {
                boolean heavy = GlassWeatherIcon.group(code) == GlassWeatherIcon.RAIN;
                cloud(
                        c,
                        cx,
                        cy - s * 0.12f,
                        s * 0.84f,
                        heavy ? 0xFFC4CEDB : 0xFFE3E9F0,
                        heavy ? 0xFF7F8B9C : 0xFFA7B2C1);
                stroke.setShader(null);
                stroke.setColor(0xFF6EC1FF);
                stroke.setStrokeWidth(s * (heavy ? 0.06f : 0.05f));
                int n = 3;
                for (int i = 0; i < n; i++) {
                    float x = cx + (i - 1) * s * 0.22f, y = cy + s * 0.2f + (i % 2) * s * 0.06f;
                    float len = heavy ? s * 0.16f : s * 0.07f;
                    c.drawLine(x + len * 0.35f, y, x, y + len, stroke);
                }
                break;
            }
            case GlassWeatherIcon.SNOW:
                cloud(c, cx, cy - s * 0.12f, s * 0.84f, 0xFFEFF3F8, 0xFFB9C4D2);
                fill.setShader(null);
                fill.setColor(0xFFFFFFFF);
                for (int i = 0; i < 3; i++) {
                    float x = cx + (i - 1) * s * 0.22f, y = cy + s * 0.26f + (i % 2) * s * 0.07f;
                    flake(c, x, y, s * 0.07f);
                }
                break;
            case GlassWeatherIcon.THUNDER:
                cloud(c, cx, cy - s * 0.12f, s * 0.86f, 0xFF8E97A8, 0xFF4E5668);
                path.reset();
                path.moveTo(cx + s * 0.04f, cy + s * 0.02f);
                path.lineTo(cx - s * 0.12f, cy + s * 0.26f);
                path.lineTo(cx - s * 0.01f, cy + s * 0.26f);
                path.lineTo(cx - s * 0.08f, cy + s * 0.46f);
                path.lineTo(cx + s * 0.14f, cy + s * 0.18f);
                path.lineTo(cx + s * 0.02f, cy + s * 0.18f);
                path.close();
                fill.setShader(
                        new LinearGradient(0, cy, 0, cy + s * 0.46f, 0xFFFFE27A, 0xFFFFA43B, Shader.TileMode.CLAMP));
                c.drawPath(path, fill);
                break;
        }
    }

    /** Rounded rays keep the smallest hourly glyph distinct from a dot. */
    private void sun(Canvas c, float cx, float cy, float r) {
        stroke.setShader(null);
        stroke.setColor(0xFFFFC94D);
        stroke.setStrokeWidth(r * 0.12f);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            c.drawLine(cx + cos * r * 0.68f, cy + sin * r * 0.68f, cx + cos * r * 0.9f, cy + sin * r * 0.9f, stroke);
        }
        fill.setShader(new RadialGradient(
                cx - r * 0.15f, cy - r * 0.15f, r * 0.55f, 0xFFFFE58A, 0xFFFFAE34, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 0.48f, fill);
    }

    /** Cut the crescent out of the disc so the sky shows through. */
    private void moon(Canvas c, float cx, float cy, float r) {
        path.reset();
        path.addCircle(cx, cy, r, Path.Direction.CW);
        tmp.reset();
        tmp.addCircle(cx + r * 0.55f, cy - r * 0.4f, r * 0.85f, Path.Direction.CW);
        path.op(tmp, Path.Op.DIFFERENCE);
        fill.setShader(
                new LinearGradient(cx - r, cy - r, cx + r, cy + r, 0xFFF6F1DC, 0xFFC9C3E8, Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
    }

    /** A cloud of width w whose body is centred on (cx, cy), shaded from top to bottom. */
    private void cloud(Canvas c, float cx, float cy, float w, int top, int bottom) {
        float h = w * 0.3f;
        path.reset();
        path.addRoundRect(
                cx - w * 0.46f, cy - h * 0.1f, cx + w * 0.46f, cy + h, h * 0.55f, h * 0.55f, Path.Direction.CW);
        tmp.reset();
        tmp.addCircle(cx - w * 0.16f, cy, w * 0.2f, Path.Direction.CW);
        path.op(tmp, Path.Op.UNION);
        tmp.reset();
        tmp.addCircle(cx + w * 0.12f, cy - w * 0.06f, w * 0.27f, Path.Direction.CW);
        path.op(tmp, Path.Op.UNION);
        fill.setShader(new LinearGradient(0, cy - w * 0.33f, 0, cy + h, top, bottom, Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
    }

    /** Three crossing strokes stay visible at hourly size. */
    private void flake(Canvas c, float x, float y, float r) {
        stroke.setShader(null);
        stroke.setColor(Color.WHITE);
        stroke.setStrokeWidth(r * 0.32f);
        for (int i = 0; i < 3; i++) {
            double a = Math.PI / 3 * i + Math.PI / 2;
            float dx = (float) Math.cos(a) * r, dy = (float) Math.sin(a) * r;
            c.drawLine(x - dx, y - dy, x + dx, y + dy, stroke);
        }
    }
}
