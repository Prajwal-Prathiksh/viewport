package com.viewport.tv;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;

/**
 * A focused tile's light, drawn over its banner as the view's foreground: a soft band of light that crosses the tile
 * once along a shallow diagonal when it takes focus, and a hairline rim lit from above (bright along the top and
 * round the top corners, nearly gone down the sides, as on iOS's glass). The tile's outline clips it to the corners.
 * Main thread; one instance per tile, and nothing allocated per frame: the band is one cached gradient moved by its
 * matrix.
 */
final class FocusGlint extends Drawable {
    private final float density;
    private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private final RectF r = new RectF();
    private float radius;
    /** The band's place: 0 just off the left edge, 1 just off the right; outside that, no band. */
    private float at = -1f;
    /** 0 .. 1: the rim's strength, faded in with the focus. */
    private float lit;
    private ValueAnimator sweep, fade;
    private int cachedH = -1;

    FocusGlint(float density) {
        this.density = density;
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, 1.25f * density));
    }

    void setRadius(float r) {
        radius = r;
    }

    /** Focus gained: the rim fades in and the band crosses once; lost: the rim fades out and any band stops. */
    void setFocused(boolean f) {
        if (fade != null) fade.cancel();
        fade = ValueAnimator.ofFloat(lit, f ? 1f : 0f);
        fade.setDuration(f ? 220 : 160);
        fade.addUpdateListener(a -> {
            lit = (float) a.getAnimatedValue();
            invalidateSelf();
        });
        fade.start();
        if (sweep != null) sweep.cancel();
        if (!f) {
            at = -1f;
            return;
        }
        sweep = ValueAnimator.ofFloat(0f, 1f);
        sweep.setStartDelay(60);   // after the zoom has mostly settled, so the light crosses a still tile
        sweep.setDuration(700);
        sweep.setInterpolator(new DecelerateInterpolator(1.2f));
        sweep.addUpdateListener(a -> {
            at = (float) a.getAnimatedValue();
            if (at >= 1f) at = -1f;
            invalidateSelf();
        });
        sweep.start();
    }

    @Override
    public void draw(@NonNull Canvas c) {
        int w = getBounds().width(), h = getBounds().height();
        if (w == 0 || h == 0) return;
        if (h != cachedH) shaders(h);
        if (at >= 0f) {
            // The band leans 20 degrees; it starts fully left of the tile and ends fully right of it.
            float span = w + h * 0.36f + 60f * density;
            m.setRotate(20f);
            m.postTranslate(-30f * density - h * 0.18f + span * at, 0f);
            band.getShader().setLocalMatrix(m);
            c.drawRect(getBounds(), band);
        }
        if (lit > 0f) {
            float in = rim.getStrokeWidth() / 2f;
            r.set(in, in, w - in, h - in);
            rim.setAlpha(Math.round(255 * lit));
            c.drawRoundRect(r, radius - in, radius - in, rim);
        }
    }

    private void shaders(int h) {
        cachedH = h;
        float half = 26f * density;
        band.setShader(new LinearGradient(-half, 0, half, 0,
                new int[]{0x00FFFFFF, 0x1AFFFFFF, 0x4DFFFFFF, 0x1AFFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.3f, 0.5f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        // Lit from almost straight above: full along the top, gone by mid-height, a faint return along the foot.
        rim.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xE6FFFFFF, 0x26FFFFFF, 0x08FFFFFF, 0x08FFFFFF, 0x40FFFFFF},
                new float[]{0f, 0.18f, 0.45f, 0.85f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    public void setAlpha(int alpha) {
        band.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        band.setColorFilter(cf);
        rim.setColorFilter(cf);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
