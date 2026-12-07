package com.viewport.tv;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.view.View;

/**
 * The gallery's opening and closing over Home on Android 13+: the gallery appears behind a glass edge that sweeps up
 * the screen (lens_dissolve.agsl, a RenderEffect on the gallery's backdrop), and leaves behind it sweeping down. The
 * view stays at full alpha meanwhile. Elsewhere, or with animations off, it is the plain alpha fade.
 * Main thread. One run per view at a time; a new run or {@link #cancel} ends the one before and clears the effect.
 */
final class LensDissolve {
    /** Half the glass edge's width, in pixels at 1080p: wide enough to read as a dissolve, not a wipe. */
    private static final float SOFT_PX = 170f;
    private static String source;

    private LensDissolve() { }

    /**
     * Shows ({@code in}) or hides {@code v} over {@code ms} after {@code delay}; {@code end} runs once it has finished
     * (not when cancelled).
     */
    static void run(View v, boolean in, long delay, long ms, Runnable end) {
        cancel(v);
        if (Build.VERSION.SDK_INT < 33 || !ValueAnimator.areAnimatorsEnabled() || v.getWidth() == 0) {
            v.animate().alpha(in ? 1f : 0f).setStartDelay(delay).setDuration(ms).setInterpolator(Fx.EASE)
                    .withEndAction(end).start();
            return;
        }
        sweep(v, in, delay, ms, end);
    }

    @android.annotation.TargetApi(33)
    private static void sweep(View v, boolean in, long delay, long ms, Runnable end) {
        if (source == null) source = Shaders.read(v.getContext().getAssets(), "lens_dissolve.agsl");
        RuntimeShader sh = new RuntimeShader(source);
        float w = v.getWidth(), h = v.getHeight();
        float dx = 0.22f, dy = -1f, n = (float) Math.hypot(dx, dy);
        dx /= n;
        dy /= n;
        // The front's range along dir: from fully behind every corner to fully past them.
        float lo = Math.min(Math.min(0, w * dx), Math.min(h * dy, w * dx + h * dy)) - SOFT_PX;
        float hi = Math.max(Math.max(0, w * dx), Math.max(h * dy, w * dx + h * dy)) + SOFT_PX;
        sh.setFloatUniform("dir", dx, dy);
        sh.setFloatUniform("soft", SOFT_PX);
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setStartDelay(delay);
        a.setDuration(ms);
        a.setInterpolator(Fx.EASE);
        a.addUpdateListener(x -> {
            float t = (float) x.getAnimatedValue();
            sh.setFloatUniform("pos", lo + (hi - lo) * (in ? t : 1 - t));
            v.setRenderEffect(RenderEffect.createRuntimeShaderEffect(sh, "content"));
        });
        a.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator x) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator x) {
                if (v.getTag(R.id.lens_dissolve) == x) v.setTag(R.id.lens_dissolve, null);
                // Cancelled or not, the view ends in its final state; whatever cancelled the run takes over from there.
                v.setRenderEffect(null);
                v.setAlpha(in ? 1f : 0f);
                if (!cancelled && end != null) end.run();
            }
        });
        v.animate().cancel();
        // Hidden until the first step sets the effect, so the start delay never shows the whole view.
        v.setRenderEffect(null);
        v.setAlpha(in ? 0f : 1f);
        a.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationStart(Animator x) {
                sh.setFloatUniform("pos", in ? lo : hi);
                v.setRenderEffect(RenderEffect.createRuntimeShaderEffect(sh, "content"));
                v.setAlpha(1f);
            }
        });
        v.setTag(R.id.lens_dissolve, a);
        a.start();
    }

    /** Ends a run on {@code v} where it is, without its end action, and any plain fade. */
    static void cancel(View v) {
        Object a = v.getTag(R.id.lens_dissolve);
        if (a instanceof ValueAnimator) ((ValueAnimator) a).cancel();
        v.animate().cancel();
    }
}
