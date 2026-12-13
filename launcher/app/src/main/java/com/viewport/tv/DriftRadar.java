package com.viewport.tv;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.Locale;

/** Forward-looking holographic globe. Steer toward a symbol to bring it to the reticle. */
final class DriftRadar extends View {
    private static final int GOLD = 0xffffbb68, BLUE = 0xff57ddff, ICE = 0xffd4f7ff;
    private static final String[] SPEED = {"0.000", "0.001", "0.010", "0.100", "0.500"};
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] pending = new float[30], d = new float[30];
    private final RadialGradient shade = new RadialGradient(
            0,
            0,
            164,
            new int[] {0xe105182b, 0xe30a2d46, 0xa11d6889, 0x00031222},
            new float[] {0, .73f, .81f, 1},
            Shader.TileMode.CLAMP);
    private final Path ship = new Path();
    private long last;

    DriftRadar(Context c) {
        super(c);
        pen.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        ship.moveTo(0, -14);
        ship.lineTo(13, 10);
        ship.lineTo(0, 5);
        ship.lineTo(-13, 10);
        ship.close();
    }
    /** Copy a coherent navigation sample without queuing frames on the UI thread. */
    synchronized void update(long now, float[] m, double[] pos, int drive, int lock) {
        if (now - last < 50000000L) return;
        last = now;
        for (int j = 0; j < 7; j++)
            project(4 * j, m, (float) pos[3 * j], (float) pos[3 * j + 1], (float) pos[3 * j + 2]);
        pending[28] = drive;
        pending[29] = lock;
        postInvalidateOnAnimation();
    }
    /** Expand the forward hemisphere for fine steering. Rear targets sit on the outer band. */
    private void project(int i, float[] m, float x, float y, float z) {
        float right = m[0] * x + m[1] * y + m[2] * z,
                up = m[4] * x + m[5] * y + m[6] * z,
                ahead = m[8] * x + m[9] * y + m[10] * z;
        double side = Math.hypot(right, up), angle = Math.atan2(side, ahead);
        double radius =
                angle < Math.PI / 2 ? 100 * Math.sqrt(angle * 2 / Math.PI) : 100 + 26 * (angle * 2 / Math.PI - 1);
        pending[i] = side < .001 ? (float) radius : (float) (right * radius / side);
        pending[i + 1] = side < .001 ? 0 : (float) (-up * radius / side);
        pending[i + 2] = (float) Math.hypot(side, ahead);
        pending[i + 3] = (float) Math.toDegrees(angle);
    }

    private void ink(int color, float width) {
        pen.setColor(color);
        pen.setStyle(width == 0 ? Paint.Style.FILL : Paint.Style.STROKE);
        pen.setStrokeWidth(width);
    }

    private void text(Canvas c, String s, float x, float y, int color, float size) {
        ink(color, 0);
        pen.setTextSize(size);
        c.drawText(s, x, y, pen);
    }

    private void globe(Canvas c) {
        ink(0xffffffff, 0);
        pen.setShader(shade);
        c.drawCircle(0, 0, 164, pen);
        pen.setShader(null);
        ink(0x4264dfff, 1.35f);
        for (int j = 1; j <= 3; j++) {
            float r = 133 * (float) Math.sin(j * Math.PI / 8);
            c.drawOval(-r, -133, r, 133, pen);
            c.drawOval(-133, -r, 133, r, pen);
        }
        c.drawLine(-133, 0, 133, 0, pen);
        c.drawLine(0, -133, 0, 133, pen);
        ink(0x886adeff, 1.6f);
        c.drawCircle(0, 0, 100, pen);
        ink(0xb172eaff, 2);
        c.drawCircle(0, 0, 133, pen);
        for (int j = 0; j < 60; j++) {
            ink(j % 5 == 0 ? 0xffacffff : 0x866cdfff, j % 5 == 0 ? 3 : 1.4f);
            c.drawLine(0, -136, 0, j % 5 == 0 ? -146 : -140, pen);
            c.rotate(6);
        }
        ink(0xaa53cdf3, 2);
        c.drawOval(-105, 147, 105, 174, pen);
        ink(0x445deaff, 5);
        c.drawOval(-75, 154, 75, 168, pen);
        ink(0x4842caf7, 1);
        for (int j = -3; j <= 3; j++) c.drawLine(j * 15, 161, j * 33, 90, pen);
        ink(0xffdbffff, 1.8f);
        c.drawCircle(0, 0, 21, pen);
        ink(0xffe4ffff, 0);
        c.drawPath(ship, pen);
    }

    static final String[] names = {"PLANET", "AZURE", "EMBER", "NYX", "RIME", "MIST", "NEXUS"};
    private static final int[] colors = {GOLD, BLUE, 0xffff7050, 0xffc598ff, 0xffe6faff, 0xff69ffbe, 0xffff87d3};
    private final float[] locations = new float[14];

    /** Offset crowded symbols while preserving a line to their actual bearing. */
    private void marker(Canvas c, int j, boolean selected) {
        float x = d[j * 4], y = d[j * 4 + 1], dist = (float) Math.hypot(x, y);
        int col = colors[j];
        if (selected && d[j * 4 + 3] < 1) {
            ink(col, 3);
            c.drawCircle(0, 0, 27, pen);
            return;
        }
        if (dist < 34) {
            x *= 34 / Math.max(.1f, dist);
            y *= 34 / Math.max(.1f, dist);
            if (dist < .1f) y = -34;
        }
        for (int k = 0; k < 7; k++)
            if (k != j) {
                float dx = x - locations[k * 2], dy = y - locations[k * 2 + 1];
                if (dx * dx + dy * dy < 484) y += dy > 0 ? 20 : -20;
            }
        locations[2 * j] = x;
        locations[2 * j + 1] = y;
        ink((col & 0xffffff) | (selected ? 0xbb000000 : 0x53000000), selected ? 2 : 1);
        c.drawLine(d[4 * j], d[4 * j + 1], x, y, pen);
        if (selected) c.drawLine(0, 0, x, y, pen);
        c.save();
        c.translate(x, y);
        float r = j == 0 ? 11 : selected ? 10 : 7;
        ink((col & 0xffffff) | 0x33000000, 0);
        c.drawCircle(0, 0, r + 6, pen);
        ink(0xff071320, 0);
        c.drawCircle(0, 0, r + 1, pen);
        ink(col, 2.4f);
        c.drawCircle(0, 0, r, pen);
        ink(col, 1.4f);
        c.drawOval(-r * .44f, -r, r * .44f, r, pen);
        c.drawOval(-r, -r * .35f, r, r * .35f, pen);
        if (j == 0) {
            c.rotate(-20);
            ink(col, 2.2f);
            c.drawOval(-19, -4, 19, 4, pen);
        }
        c.restore();
    }

    @Override
    protected void onDraw(Canvas c) {
        synchronized (this) {
            System.arraycopy(pending, 0, d, 0, 30);
        }
        c.scale(getWidth() / 516f, getHeight() / 396f);
        c.translate(164, 193);
        ink(0xd003101e, 0);
        c.drawRoundRect(130, -182, 349, 188, 22, 22, pen);
        globe(c);
        int focus = 0;
        for (int i = 1; i < 7; i++) if (d[4 * i + 3] < d[4 * focus + 3]) focus = i;
        if (d[29] > 0) focus = (int) d[29] - 1;
        text(c, d[29] < 0 ? "IMPACT" : d[28] < 0 ? "ORBIT" : SPEED[(int) d[28]] + " c", 161, -144, ICE, 32);
        java.util.Arrays.fill(locations, 500);
        for (int i = 0; i < 7; i++) {
            if (i != focus) marker(c, i, false);
            float y = -109 + 31 * i;
            if (i == focus) {
                ink(0x405490ac, 0);
                c.drawRoundRect(151, y - 22, 340, y + 7, 6, 6, pen);
            }
            text(c, names[i], 161, y, colors[i], 19);
            float km = d[4 * i + 2];
            String range = km >= 1000000 ? String.format(Locale.ROOT, "%.2fM", km / 1e6) : Math.round(km / 1000) + "k";
            text(c, range, 264, y, ICE, 18);
        }
        marker(c, focus, true);
        int i = focus * 4;
        float a = d[i + 3];
        String dir = a < 1
                ? "ON AXIS"
                : (a > 90 ? "AFT  " : "")
                        + (Math.abs(d[i]) > Math.abs(d[i + 1])
                                ? (d[i] > 0 ? "RIGHT" : "LEFT")
                                : (d[i + 1] > 0 ? "DOWN" : "UP"))
                        + " " + Math.round(a) + "°";
        text(c, dir, 161, 127, colors[focus], 20);
        text(c, d[29] > 0 ? "LOCKED   /   km" : "RANGE   /   km", 161, 164, ICE, 17);
    }
}
