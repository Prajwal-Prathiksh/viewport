package com.viewport.tv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * The settings panel's inlay sky: Leo at the inlay's right end, true to its shape on the sky, with a faint still
 * stick figure, over a field of fainter stars. Every star brightens and fades on its own slow cycle (3 to 6 s), so
 * they twinkle out of step; size and peak brightness follow each star's magnitude. No star is drawn behind the text
 * block. Redraws at 20 fps while attached and shown, enough for a slow breath on a 60 Hz panel without a full frame
 * rate on the popup; with animations off on the TV the stars hold still at their middle brightness.
 */
final class StarfieldView extends View {
    private static final long FRAME_MS = 50;

    /**
     * Leo's stars: x in dp from the inlay's right edge, y in dp from its top (the inlay is 66dp tall), visual
     * magnitude, colour. A gnomonic projection of the real positions, north up and east to the left as the sky is
     * seen, at one scale on both axes, so the lion faces right with the sickle above Regulus.
     */
    private static final float[][] LEO = {
            {-25.5f, 56.0f, 1.35f, 0xD6E2FF},    // 0 Regulus, blue-white
            {-25.3f, 40.5f, 3.49f, 0xE4ECFF},    // 1 eta
            {-35.2f, 30.8f, 2.08f, 0xFFE0B8},    // 2 Algieba, orange giant
            {-32.9f, 19.3f, 3.43f, 0xE4ECFF},    // 3 Adhafera
            {-15.6f, 10.0f, 3.88f, 0xFFF0DC},    // 4 Rasalas
            {-10.0f, 16.9f, 2.98f, 0xFFF0DC},    // 5 epsilon, the sickle's tip
            {-76.0f, 27.7f, 2.56f, 0xE4ECFF},    // 6 Zosma
            {-77.1f, 44.2f, 3.33f, 0xE4ECFF},    // 7 Chertan
            {-106.0f, 45.1f, 2.14f, 0xE4ECFF},   // 8 Denebola, the tail
    };
    /** The stick figure: the sickle (head and mane), the back to the tail, and the belly. */
    private static final int[][] LINES = {
            {0, 1}, {1, 2}, {2, 3}, {3, 4}, {4, 5}, {2, 6}, {6, 8}, {8, 7}, {7, 0}, {7, 6},
    };
    /**
     * The background field, placed like {@link #LEO} (x from the right edge, y from the top, magnitude): fainter
     * than the constellation, kept at least 6dp from its stars and from each other, and out of the text block.
     */
    private static final float[][] FIELD = {
            {-23.3f, 30.9f, 4.2f}, {-108.8f, 14.1f, 4.2f}, {-98.0f, 50.6f, 3.7f}, {-52.4f, 44.6f, 3.7f},
            {-8.5f, 60.9f, 4.4f}, {-101.6f, 12.4f, 3.6f}, {-123.8f, 6.6f, 3.8f}, {-196.5f, 4.8f, 4.2f},
            {-44.6f, 45.5f, 4.0f}, {-159.8f, 60.5f, 4.6f}, {-257.9f, 15.6f, 4.7f}, {-138.6f, 61.8f, 4.1f},
            {-60.3f, 19.2f, 3.7f}, {-173.5f, 60.8f, 4.5f}, {-232.3f, 6.6f, 4.6f}, {-72.1f, 10.9f, 4.4f},
            {-11.4f, 51.2f, 4.0f}, {-95.0f, 9.0f, 4.8f}, {-182.7f, 7.4f, 3.7f}, {-105.3f, 25.3f, 4.1f},
            {-14.4f, 32.0f, 4.3f}, {-37.9f, 14.0f, 3.8f},
    };

    private final float textLeft, textRight, textTop, textBottom;
    private final float density;
    private final Paint core = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Per star, constellation first: position in dp (x from the right edge), size, breathing cycle. */
    private final float[] x, y, radius, period, phase, peak;
    private final int[] tint;
    private final Runnable tick = this::invalidate;

    /**
     * {@code textLeft..textRight}, {@code textTop..textBottom}: the text block in dp; no star is drawn inside it,
     * which matters when the panel is narrower than the 328dp the field was laid out for.
     */
    StarfieldView(Context ctx, float textLeft, float textRight, float textTop, float textBottom) {
        super(ctx);
        this.textLeft = textLeft;
        this.textRight = textRight;
        this.textTop = textTop;
        this.textBottom = textBottom;
        density = ctx.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Math.max(1f, 0.6f * density));
        line.setColor(0x33B8C8FF);   // faint: the figure is a hint, the stars carry the shape

        int n = LEO.length + FIELD.length;
        x = new float[n];
        y = new float[n];
        radius = new float[n];
        period = new float[n];
        phase = new float[n];
        peak = new float[n];
        tint = new int[n];
        Random random = new Random(7);   // the same breathing rhythm every time the panel opens
        for (int i = 0; i < n; i++) {
            float[] s = i < LEO.length ? LEO[i] : FIELD[i - LEO.length];
            x[i] = s[0];
            y[i] = s[1];
            radius[i] = Math.max(0.55f, 1.9f - 0.3f * s[2]);
            peak[i] = Math.max(0.3f, 1f - 0.12f * s[2]);
            tint[i] = i < LEO.length ? (int) s[3] : 0xE4ECFF;
            period[i] = 3000f + random.nextFloat() * 3000f;
            phase[i] = random.nextFloat() * (float) (2 * Math.PI);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float right = getWidth();
        for (int[] l : LINES) {
            canvas.drawLine(right + x[l[0]] * density, y[l[0]] * density,
                    right + x[l[1]] * density, y[l[1]] * density, line);
        }
        boolean moving = ValueAnimator.areAnimatorsEnabled();
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < x.length; i++) {
            float sx = right + x[i] * density, sy = y[i] * density;
            float d = sx / density;
            if (d < 0 || (d > textLeft && d < textRight && y[i] > textTop && y[i] < textBottom)) continue;
            float breath = moving ? 0.5f + 0.5f * (float) Math.sin(2 * Math.PI * now / period[i] + phase[i]) : 0.5f;
            float a = peak[i] * (0.3f + 0.7f * breath * breath);   // squared: long calm rests, brief bright swells
            float r = radius[i] * density;
            glow.setColor(tint[i]);
            glow.setAlpha(Math.round(255 * a * 0.22f));
            canvas.drawCircle(sx, sy, r * 3.2f, glow);
            core.setColor(tint[i]);
            core.setAlpha(Math.round(255 * a));
            canvas.drawCircle(sx, sy, r, core);
        }
        if (moving && isShown()) postDelayed(tick, FRAME_MS);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }
}
