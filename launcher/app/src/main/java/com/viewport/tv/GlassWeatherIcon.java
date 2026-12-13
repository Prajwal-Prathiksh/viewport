package com.viewport.tv;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import androidx.annotation.NonNull;

/**
 * weather: a small frosted "liquid glass" condition icon, drawn in code (no bitmaps): a translucent cloud body with a
 * soft vertical gradient, a bright specular rim along its top and a darker lower edge; a warm glowing sun or a cool
 * moon behind it; rain, drizzle and snow as glassy beads with a highlight; a softly glowing bolt. The condition tints
 * it lightly (warm clear day, cool rain, silver fog, indigo night). A soft shadow keeps it readable on bright and dark
 * wallpapers. Drawn in a 48-unit square scaled to the bounds; shaders are rebuilt only when the size or state changes.
 */
final class GlassWeatherIcon extends Drawable {
    static final int CLEAR = 0, PARTLY = 1, CLOUDY = 2, FOG = 3, DRIZZLE = 4, RAIN = 5, SNOW = 6, THUNDER = 7;

    /** The icon group for a WMO weather code. */
    static int group(int wmo) {
        if (wmo <= 0) return CLEAR;
        if (wmo <= 2) return PARTLY;
        if (wmo == 3) return CLOUDY;
        if (wmo == 45 || wmo == 48) return FOG;
        if (wmo >= 51 && wmo <= 57) return DRIZZLE;
        if (wmo >= 61 && wmo <= 67 || wmo >= 80 && wmo <= 82) return RAIN;
        if (wmo >= 71 && wmo <= 77 || wmo == 85 || wmo == 86) return SNOW;
        if (wmo >= 95) return THUNDER;
        return CLOUDY;
    }

    private int group = PARTLY;
    private boolean day = true;
    private int alpha = 255;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path cloud = new Path(), back = new Path(), moon = new Path(), bolt = new Path();
    private final RectF r = new RectF();
    private float u; // one unit in px
    private boolean dirty = true;

    void set(int group, boolean day) {
        if (group == this.group && day == this.day) return;
        this.group = group;
        this.day = day;
        dirty = true;
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(@NonNull android.graphics.Rect bounds) {
        dirty = true;
    }

    private boolean sunOrMoon() {
        return group == CLEAR || group == PARTLY;
    }

    private void build() {
        dirty = false;
        u = Math.min(getBounds().width(), getBounds().height()) / 48f;
        cloud.reset();
        back.reset();
        moon.reset();
        bolt.reset();
        // The main cloud: three puffs over a rounded base; higher and smaller when beads or bars hang under it.
        boolean hanging = group >= FOG;
        float dy = hanging ? -5f : 0f, s = group == CLOUDY ? 1.08f : 1f;
        addPuffs(cloud, 24f + (group == PARTLY ? -2f : 0f), 31f + dy, s);
        if (group == CLOUDY || group == THUNDER || group == RAIN) addPuffs(back, 31f, 21f + dy, 0.62f);
        float cx = group == PARTLY ? 31f : 24f, cy = group == PARTLY ? 17f : 24f, mr = group == PARTLY ? 7.5f : 11f;
        Path disc = new Path();
        disc.addCircle(x(cx), y(cy), mr * u, Path.Direction.CW);
        Path bite = new Path();
        bite.addCircle(x(cx + mr * 0.55f), y(cy - mr * 0.45f), mr * 0.9f * u, Path.Direction.CW);
        moon.op(disc, bite, Path.Op.DIFFERENCE);
        bolt.moveTo(x(25.5f), y(31f));
        bolt.lineTo(x(19.5f), y(40.5f));
        bolt.lineTo(x(24f), y(40.5f));
        bolt.lineTo(x(21f), y(47f));
        bolt.lineTo(x(30.5f), y(36f));
        bolt.lineTo(x(25.5f), y(36f));
        bolt.lineTo(x(28.5f), y(31f));
        bolt.close();
    }

    private void addPuffs(Path out, float cx, float baseY, float s) {
        Path a = new Path(), t = new Path();
        a.addCircle(x(cx - 7f * s), y(baseY - 2f * s), 7.5f * s * u, Path.Direction.CW);
        t.addCircle(x(cx + 1.5f * s), y(baseY - 7.5f * s), 9.5f * s * u, Path.Direction.CW);
        a.op(t, Path.Op.UNION);
        t.reset();
        t.addCircle(x(cx + 9.5f * s), y(baseY - 1f * s), 6.5f * s * u, Path.Direction.CW);
        a.op(t, Path.Op.UNION);
        t.reset();
        t.addRoundRect(
                new RectF(x(cx - 14f * s), y(baseY - 4f * s), x(cx + 16f * s), y(baseY + 6f * s)),
                5f * s * u,
                5f * s * u,
                Path.Direction.CW);
        a.op(t, Path.Op.UNION);
        out.op(a, Path.Op.UNION);
    }

    private float x(float v) {
        return getBounds().left + v * u;
    }

    private float y(float v) {
        return getBounds().top + v * u;
    }

    @Override
    public void draw(@NonNull Canvas c) {
        if (getBounds().isEmpty()) return;
        if (dirty) build();
        int save = c.saveLayerAlpha(null, alpha);
        if (sunOrMoon()) {
            if (day) drawSunInto(c, group == PARTLY);
            else drawMoonInto(c, group == PARTLY);
        }
        if (group != CLEAR) {
            if (!back.isEmpty()) drawCloud(c, back, true);
            drawCloud(c, cloud, false);
        }
        switch (group) {
            case FOG:
                drawFog(c);
                break;
            case DRIZZLE:
                drawBeads(c, 3, 1.35f, false);
                break;
            case RAIN:
                drawDrops(c);
                break;
            case SNOW:
                drawBeads(c, 3, 1.9f, true);
                break;
            case THUNDER:
                drawBolt(c);
                break;
            default:
                break;
        }
        c.restoreToCount(save);
    }

    private void drawSunInto(Canvas c, boolean small) {
        float cx = small ? 31f : 24f, cy = small ? 17f : 24f, rr = small ? 7f : 10f;
        p.reset();
        p.setAntiAlias(true);
        // Warm glow behind the disc.
        p.setShader(new RadialGradient(
                x(cx),
                y(cy),
                rr * 2.1f * u,
                new int[] {0x80FFC86A, 0x30FFB347, 0x00FFB347},
                new float[] {0.35f, 0.65f, 1f},
                Shader.TileMode.CLAMP));
        c.drawCircle(x(cx), y(cy), rr * 2.1f * u, p);
        // The glass disc: bright core to amber edge, a soft drop shadow under it.
        p.setShader(new RadialGradient(
                x(cx - rr * 0.3f),
                y(cy - rr * 0.35f),
                rr * 1.35f * u,
                new int[] {0xFFFFF7E0, 0xFFFFD27A, 0xFFF4A341},
                new float[] {0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        p.setShadowLayer(1.6f * u, 0, 0.8f * u, 0x40000000);
        c.drawCircle(x(cx), y(cy), rr * u, p);
        p.clearShadowLayer();
        specularCap(c, cx, cy, rr);
    }

    private void drawMoonInto(Canvas c, boolean small) {
        float cx = small ? 31f : 24f, cy = small ? 17f : 24f, rr = small ? 7.5f : 11f;
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new RadialGradient(
                x(cx),
                y(cy),
                rr * 1.9f * u,
                new int[] {0x665B6CFF, 0x223A4AC8, 0x003A4AC8},
                new float[] {0.3f, 0.7f, 1f},
                Shader.TileMode.CLAMP));
        c.drawCircle(x(cx), y(cy), rr * 1.9f * u, p);
        p.setShader(new LinearGradient(
                x(cx - rr),
                y(cy - rr),
                x(cx + rr),
                y(cy + rr),
                new int[] {0xFFF5F7FF, 0xFFC9D2F2, 0xFF97A4D6},
                null,
                Shader.TileMode.CLAMP));
        p.setShadowLayer(1.6f * u, 0, 0.8f * u, 0x40000000);
        c.drawPath(moon, p);
        p.clearShadowLayer();
        // A thin bright rim on the lit edge.
        p.setShader(new LinearGradient(0, y(cy - rr), 0, y(cy + rr), 0xCCFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(0.7f * u);
        c.drawPath(moon, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** A bright crescent highlight across the top of a disc: the "glass" catching light. */
    private void specularCap(Canvas c, float cx, float cy, float rr) {
        p.setShader(new LinearGradient(0, y(cy - rr), 0, y(cy), 0xB3FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        r.set(x(cx - rr * 0.72f), y(cy - rr * 0.9f), x(cx + rr * 0.72f), y(cy + rr * 0.1f));
        c.drawOval(r, p);
    }

    /** The cloud's frosted body tint for the condition: {top, bottom} colours. */
    private int[] body(boolean behind) {
        int top, bottom;
        switch (group) {
            case RAIN:
            case DRIZZLE:
                top = 0xA6E4EEFF;
                bottom = 0x6699B3E0;
                break;
            case THUNDER:
                top = 0xA6DCDFEA;
                bottom = 0x737C8299;
                break;
            case FOG:
                top = 0x99EEF0F4;
                bottom = 0x66C4C9D2;
                break;
            case SNOW:
                top = 0xBFFFFFFF;
                bottom = 0x80DCE6F5;
                break;
            default:
                top = day ? 0xA6FFFFFF : 0x99E6EBFF;
                bottom = day ? 0x66E9EEF5 : 0x598C98C8;
                break;
        }
        if (behind) {
            top = (top & 0xFFFFFF) | (((top >>> 24) * 3 / 5) << 24);
            bottom = (bottom & 0xFFFFFF) | (((bottom >>> 24) * 3 / 5) << 24);
        }
        return new int[] {top, bottom};
    }

    private void drawCloud(Canvas c, Path path, boolean behind) {
        android.graphics.RectF b = new android.graphics.RectF();
        path.computeBounds(b, true);
        int[] col = body(behind);
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new LinearGradient(0, b.top, 0, b.bottom, col[0], col[1], Shader.TileMode.CLAMP));
        if (!behind) p.setShadowLayer(2f * u, 0, 1f * u, 0x47000000);
        c.drawPath(path, p);
        p.clearShadowLayer();
        // Darker lower edge for depth.
        p.setShader(new LinearGradient(
                0, b.top + b.height() * 0.6f, 0, b.bottom, 0x00000000, 0x2E101830, Shader.TileMode.CLAMP));
        c.drawPath(path, p);
        // Specular rim along the top: a bright stroke that fades out by the middle.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth((behind ? 0.6f : 0.9f) * u);
        p.setShader(new LinearGradient(
                0,
                b.top,
                0,
                b.top + b.height() * 0.55f,
                behind ? 0x8CFFFFFF : 0xF2FFFFFF,
                0x00FFFFFF,
                Shader.TileMode.CLAMP));
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawDrops(Canvas c) {
        float[][] at = {{17f, 38f}, {24.5f, 41f}, {32f, 38f}};
        for (float[] d : at) {
            r.set(x(d[0] - 1.3f), y(d[1]), x(d[0] + 1.3f), y(d[1] + 5f));
            p.reset();
            p.setAntiAlias(true);
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom, 0xF2D6ECFF, 0xB36FA8E8, Shader.TileMode.CLAMP));
            p.setShadowLayer(0.9f * u, 0, 0.5f * u, 0x40000000);
            c.drawRoundRect(r, 1.3f * u, 1.3f * u, p);
            p.clearShadowLayer();
            p.setShader(null);
            p.setColor(0xE6FFFFFF);
            c.drawCircle(x(d[0] - 0.4f), y(d[1] + 1.2f), 0.45f * u, p);
        }
    }

    private void drawBeads(Canvas c, int n, float rr, boolean snow) {
        float[][] at = {{17f, 40f}, {24.5f, 43f}, {32f, 40f}};
        for (int i = 0; i < n; i++) {
            float bx = at[i][0], by = at[i][1];
            p.reset();
            p.setAntiAlias(true);
            p.setShader(new RadialGradient(
                    x(bx - rr * 0.35f),
                    y(by - rr * 0.35f),
                    rr * 1.4f * u,
                    snow ? new int[] {0xFFFFFFFF, 0xD9E4ECFA} : new int[] {0xF2E0F0FF, 0xB37AAEE6},
                    null,
                    Shader.TileMode.CLAMP));
            p.setShadowLayer(0.9f * u, 0, 0.5f * u, 0x40000000);
            c.drawCircle(x(bx), y(by), rr * u, p);
            p.clearShadowLayer();
            p.setShader(null);
            p.setColor(0xF2FFFFFF);
            c.drawCircle(x(bx - rr * 0.35f), y(by - rr * 0.35f), rr * 0.32f * u, p);
        }
    }

    private void drawFog(Canvas c) {
        float[][] bars = {{12f, 38f, 34f}, {16f, 43f, 38f}};
        for (float[] bar : bars) {
            r.set(x(bar[0]), y(bar[1]), x(bar[2]), y(bar[1] + 2.6f));
            p.reset();
            p.setAntiAlias(true);
            p.setShader(new LinearGradient(r.left, 0, r.right, 0, 0xB3F2F4F8, 0x4DD0D5DE, Shader.TileMode.CLAMP));
            p.setShadowLayer(0.9f * u, 0, 0.5f * u, 0x33000000);
            c.drawRoundRect(r, 1.3f * u, 1.3f * u, p);
            p.clearShadowLayer();
        }
    }

    private void drawBolt(Canvas c) {
        p.reset();
        p.setAntiAlias(true);
        // Soft glow first, then the glassy bolt with a bright edge.
        p.setColor(0xFFFFD45A);
        p.setShadowLayer(3.2f * u, 0, 0, 0xB3FFC83D);
        c.drawPath(bolt, p);
        p.clearShadowLayer();
        android.graphics.RectF b = new android.graphics.RectF();
        bolt.computeBounds(b, true);
        p.setShader(new LinearGradient(0, b.top, 0, b.bottom, 0xFFFFF6C8, 0xFFFFB627, Shader.TileMode.CLAMP));
        c.drawPath(bolt, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(0.5f * u);
        p.setColor(0xB3FFFFFF);
        c.drawPath(bolt, p);
        p.setStyle(Paint.Style.FILL);
    }

    @Override
    public void setAlpha(int a) {
        alpha = a;
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        p.setColorFilter(cf);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
