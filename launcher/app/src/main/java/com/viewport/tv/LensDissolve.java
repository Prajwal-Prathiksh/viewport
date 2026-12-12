package com.viewport.tv;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/**
 * A vertical focus transition between two crops of the same picture. A narrow reflection and its shadow
 * ride the boundary between the sharp print and Home's blurred copy. The clip keeps each part to one
 * texture lookup, even as the two crops converge. The clock and album art travel above this plane.
 */
final class LensDissolve {
    private LensDissolve() { }

    /** Main thread. Reversing the sweep keeps its current position and drops the outgoing callback. */
    static void run(View view, boolean spatial, boolean opening, long delay, long duration, Runnable end) {
        Rect bounds = view.getClipBounds();
        cancel(view);
        if (!spatial) {
            view.animate().alpha(opening ? 1f : 0f).setStartDelay(delay).setDuration(duration)
                    .setInterpolator(Fx.EASE).withEndAction(end).start();
            return;
        }
        int height = view.getRootView().getHeight();
        int width = view.getRootView().getWidth();
        int from = bounds == null ? (opening ? 0 : height) : bounds.bottom;
        int to = opening ? height : 0;
        Rect clip = new Rect(0, 0, width, from);
        GradientDrawable seam = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00ffffff, 0x10e2efff, 0x31f0f6ff, 0x18101a27});
        int band = Math.max(1, height / 22);
        view.setClipBounds(clip);
        view.setAlpha(1f);
        view.getOverlay().add(seam);
        ValueAnimator sweep = ValueAnimator.ofFloat(0f, 1f);
        sweep.setDuration(duration);
        sweep.setStartDelay(delay);
        sweep.setInterpolator(Fx.EASE);
        sweep.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            int y = from + Math.round((to - from) * t);
            clip.bottom = y;
            view.setClipBounds(clip);
            seam.setBounds(0, y - band, width, y);
            seam.setAlpha(Math.round(255 * 4 * t * (1f - t)));
        });
        sweep.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                view.getOverlay().remove(seam);
                view.setClipBounds(null);
                if (view.getTag(R.id.lens_dissolve) != animation) return;
                view.setTag(R.id.lens_dissolve, null);
                view.setAlpha(opening ? 1f : 0f);
                if (end != null) end.run();
            }
        });
        view.setTag(R.id.lens_dissolve, sweep);
        sweep.start();
    }

    /** A cancelled glide must never finish a later opening. */
    static void cancel(View view) {
        Object current = view.getTag(R.id.lens_dissolve);
        view.setTag(R.id.lens_dissolve, null);
        if (current instanceof ValueAnimator) ((ValueAnimator) current).cancel();
        view.animate().cancel();
    }
}
