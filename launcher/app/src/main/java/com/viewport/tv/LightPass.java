package com.viewport.tv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.Random;

/**
 * gallery_light_pass: now and then a soft, warm band of light drifts across the gallery's picture, like sunlight
 * moving over a window. The band is drawn once (a gradient across it, screen-blended onto the picture) and only its
 * translation is animated, so a pass costs no redraw per frame; the view is only as big as the band, because
 * translucent fill is what this TV's GPU runs short of. It runs while attached and stops when detached; main thread.
 */
final class LightPass extends View {
    /** How long one pass takes to cross the screen, and the quiet time between passes. */
    private static final long PASS_MS = 9000, FIRST_MS = 20_000, GAP_MIN_MS = 45_000, GAP_RANGE_MS = 40_000;
    /** The band's lean from vertical, in degrees: the light comes from the upper left. */
    private static final float LEAN = 24f;

    private final Paint paint = new Paint(Paint.DITHER_FLAG);
    private final Random random = new Random();
    private final int screenW;
    private final int bandW;
    private ValueAnimator pass;
    private final Runnable next = this::startPass;

    LightPass(Context ctx) {
        super(ctx);
        screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        bandW = Math.round(screenW * 0.3f);
        // Screen, not plain alpha: dark parts lift only a little and bright ones glow, as real light on a print does.
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN));
        setRotation(LEAN);
        setTranslationX(-screenW);   // off screen until the first pass
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Its width: the band. Its height: tall enough that the leaning band still covers the screen top to bottom. */
    int bandWidth() {
        return bandW;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        // A soft core with long, faint shoulders, warm white; strongest at a fifth of the way up from the core so the
        // edge facing the light is a touch crisper than the trailing one.
        int core = 0x2EFFF1DC, mid = 0x12FFF1DC, none = 0x00FFF1DC;
        paint.setShader(new LinearGradient(0, 0, w, 0, new int[]{none, mid, core, mid, none},
                new float[]{0f, 0.3f, 0.45f, 0.7f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawRect(0, 0, getWidth(), getHeight(), paint);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (ValueAnimator.areAnimatorsEnabled()) postDelayed(next, FIRST_MS);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(next);
        if (pass != null) pass.cancel();
        super.onDetachedFromWindow();
    }

    /** Never schedule a sweep behind the sky. Resume a suspended sweep before starting the next gap. */
    void pausePicture(boolean paused) {
        removeCallbacks(next);
        if (pass != null) {
            if (paused) pass.pause();
            else pass.resume();
        }
        if (!paused && ValueAnimator.areAnimatorsEnabled()) postDelayed(next, PASS_MS + GAP_MIN_MS);
    }

    /** Travel far enough to leave both tilted corners outside the image. */
    private void startPass() {
        // From fully off the left edge to fully off the right; the lean widens the band's footprint on screen.
        float from = -bandW * 2.2f, to = screenW + bandW * 1.2f;
        pass = ValueAnimator.ofFloat(from, to);
        pass.setDuration(PASS_MS);
        pass.setInterpolator(new LinearInterpolator());   // light moving steadily, no ease in or out
        pass.addUpdateListener(a -> setTranslationX((float) a.getAnimatedValue()));
        pass.start();
        postDelayed(next, PASS_MS + GAP_MIN_MS + random.nextInt((int) GAP_RANGE_MS));
    }
}
