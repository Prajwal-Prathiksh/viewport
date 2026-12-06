package com.gathin.tvhome;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.text.TextUtils;
import android.view.View;
import android.view.animation.Interpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * One line of Now playing text that, when it does not fit, can "hold, then glide": at rest it is an ordinary
 * ellipsized line; {@link #glide} crossfades the ellipsis away for the full text, scrolls it left at a slow constant
 * speed (eased at both ends) with soft fade masks at the edges, holds the end, then fades back to the start. The
 * caller decides when (NowPlayingCard, one line at a time). No marquee: it needs focus and cannot hold or ellipsize.
 *
 * Cost: animators run only during a glide; the hardware layer that the masks need is on only then too, and the mask
 * gradients are built once per size. Between glides nothing runs.
 */
final class GlideText extends FrameLayout {
    /** Starting values, tuned on the TV (see the Now playing commit): speed in dp/s, times in ms. */
    static final float SPEED_DP_S = 15f;
    static final long CROSSFADE_MS = 400, EASE_MS = 600, END_HOLD_MS = 2800, FADE_OUT_MS = 260, FADE_IN_MS = 380;
    static final float MASK_DP = 14f;

    final TextView rest, full;
    private final int pad;
    private final float density, maskW;
    private int maxWidth = Integer.MAX_VALUE;
    private final Paint maskPaint = new Paint();
    private LinearGradient leftShader, rightShader;
    private float maskLeft, maskRight;
    private ValueAnimator running;
    private boolean gliding;
    private Runnable done;
    private final Runnable returnToStart = this::returnToStart;

    /** @param pad room on every side for a glyph shadow; the masks cover it, so the text ends where it would. */
    GlideText(Context ctx, int pad) {
        super(ctx);
        this.pad = pad;
        density = ctx.getResources().getDisplayMetrics().density;
        maskW = MASK_DP * density;
        setClipChildren(false);
        setClipToPadding(false);
        setPadding(pad, pad, pad, pad);
        setWillNotDraw(false);
        rest = new TextView(ctx);
        full = new TextView(ctx);
        for (TextView t : new TextView[]{rest, full}) {
            t.setSingleLine(true);
            t.setIncludeFontPadding(false);
            // WRAP_CONTENT, so a new text re-measures the line (MATCH_PARENT kept the old width and ellipsized a
            // shorter-than-before title that fits).
            addView(t, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        }
        rest.setEllipsize(TextUtils.TruncateAt.END);
        full.setEllipsize(null);
        full.setAlpha(0f);
        maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
    }

    Paint paint() {
        return rest.getPaint();
    }

    int pad() {
        return pad;
    }

    /** The text's widest, not counting the shadow room {@link #pad} on each side. */
    void setMaxWidth(int px) {
        maxWidth = px;
        requestLayout();
    }

    void setText(CharSequence text) {
        if (TextUtils.equals(text, rest.getText())) return;
        stop();
        rest.setText(text);
        full.setText(text);
        rest.requestLayout();
        full.requestLayout();
        requestLayout();
    }

    /** The text's width at the size it has now (the card resizes its lines to the art, so never cached). */
    private float textWidth() {
        CharSequence t = full.getText();
        return full.getPaint().measureText(t == null ? "" : t.toString());
    }

    /** True when the line shows an ellipsis (only known after layout); a near fit (see onMeasure) does not. */
    boolean overflows() {
        int room = getWidth() - 2 * pad;
        if (getVisibility() != VISIBLE || room <= 0) return false;
        // Only a line that really shows an ellipsis moves: text that fits always stays still.
        android.text.Layout l = rest.getLayout();
        if (l != null && l.getLineCount() > 0) return l.getEllipsisCount(0) > 0;
        return textWidth() > room + pad + 0.5f;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int mode = MeasureSpec.getMode(widthSpec), size = MeasureSpec.getSize(widthSpec);
        int limit = mode == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : size;
        int room = Math.max(0, Math.min(maxWidth, limit - 2 * pad));
        // A line that overshoots its room by no more than the trailing shadow room is shown whole, reaching into
        // that room, instead of losing its last letters to an ellipsis and then gliding a few pixels.
        float w = textWidth();
        boolean nearFit = w > room && w <= room + pad;
        int restW = nearFit ? (int) Math.ceil(w) : room;
        rest.measure(MeasureSpec.makeMeasureSpec(restW, nearFit || mode == MeasureSpec.EXACTLY ? MeasureSpec.EXACTLY : MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        full.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        setMeasuredDimension(Math.min(rest.getMeasuredWidth() + 2 * pad, limit), rest.getMeasuredHeight() + 2 * pad);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        rest.layout(pad, pad, pad + rest.getMeasuredWidth(), pad + rest.getMeasuredHeight());
        full.layout(pad, pad, pad + full.getMeasuredWidth(), pad + full.getMeasuredHeight());
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        // DST_OUT: opaque removes. Over the padding everything goes; across maskW the text fades in.
        float l0 = pad / (float) Math.max(1, pad + maskW);
        leftShader = new LinearGradient(0, 0, pad + maskW, 0, new int[]{0xFF000000, 0xFF000000, 0x00000000},
                new float[]{0f, l0, 1f}, Shader.TileMode.CLAMP);
        rightShader = new LinearGradient(w - pad - maskW, 0, w, 0, new int[]{0x00000000, 0xFF000000, 0xFF000000},
                new float[]{0f, 1f - l0, 1f}, Shader.TileMode.CLAMP);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        canvas.save();
        // The moving text never shows outside the line. At rest nothing is clipped, so a near fit keeps its shadow.
        if (gliding) canvas.clipRect(0, 0, getWidth(), getHeight());
        super.dispatchDraw(canvas);
        if (gliding && leftShader != null) {
            float h = getHeight();
            if (maskLeft > 0.004f) {
                maskPaint.setShader(leftShader);
                maskPaint.setAlpha(Math.round(255 * maskLeft));
                canvas.drawRect(0, 0, pad + maskW, h, maskPaint);
            }
            if (maskRight > 0.004f) {
                maskPaint.setShader(rightShader);
                maskPaint.setAlpha(Math.round(255 * maskRight));
                canvas.drawRect(getWidth() - pad - maskW, 0, getWidth(), h, maskPaint);
            }
        }
        canvas.restore();
    }

    // ---- the glide ----

    /** One cycle (crossfade, glide, hold, return); {@code onDone} runs once it is back at rest. */
    void glide(Runnable onDone) {
        stop();
        float dist = textWidth() - (getWidth() - 2 * pad);
        if (!overflows() || dist < 1f) {
            if (onDone != null) onDone.run();
            return;
        }
        done = onDone;
        gliding = true;
        setLayerType(View.LAYER_TYPE_HARDWARE, null);   // the masks' DST_OUT needs the line in its own layer
        running = anim(CROSSFADE_MS, Fx.EASE, t -> {
            rest.setAlpha(1f - t);
            full.setAlpha(t);
            maskRight = t;
            invalidate();
        }, () -> slide(dist));
    }

    private void slide(float dist) {
        float speed = SPEED_DP_S * density;   // px per second; constant whatever the length
        long linearMs = Math.round(dist / speed * 1000f);
        long total = linearMs + EASE_MS;      // each eased end covers half the distance a linear stretch would
        running = anim(total, new EasedLinear(EASE_MS / (float) total), t -> {
            float x = -dist * t;
            full.setTranslationX(x);
            maskLeft = Math.min(1f, -x / maskW);
            maskRight = Math.min(1f, (dist + x) / maskW);   // gone at the end: the last letter is fully readable
            invalidate();
        }, () -> postDelayed(returnToStart, END_HOLD_MS));
    }

    private void returnToStart() {
        running = anim(FADE_OUT_MS, Fx.LEAVE, t -> full.setAlpha(1f - t), () -> {
            full.setTranslationX(0f);
            maskLeft = 0f;
            maskRight = 0f;
            gliding = false;
            setLayerType(View.LAYER_TYPE_NONE, null);
            running = anim(FADE_IN_MS, Fx.ARRIVE, rest::setAlpha, () -> {
                running = null;
                Runnable d = done;
                done = null;
                if (d != null) d.run();
            });
        });
    }

    /** Back to rest at once (a new track, the card hiding). */
    void stop() {
        removeCallbacks(returnToStart);
        if (running != null) {
            ValueAnimator a = running;
            running = null;
            a.removeAllListeners();
            a.cancel();
        }
        done = null;
        gliding = false;
        maskLeft = maskRight = 0f;
        full.setTranslationX(0f);
        full.setAlpha(0f);
        rest.setAlpha(1f);
        if (getLayerType() != View.LAYER_TYPE_NONE) setLayerType(View.LAYER_TYPE_NONE, null);
        invalidate();
    }

    /** Freezes in place (the gallery is closing): nothing moves any more and nothing is scheduled. */
    void freeze() {
        removeCallbacks(returnToStart);
        if (running != null) running.pause();
        done = null;
    }

    boolean isGliding() {
        return gliding;
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private interface Step {
        void at(float t);
    }

    private ValueAnimator anim(long ms, Interpolator curve, Step step, Runnable end) {
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(Math.max(0L, ms));
        a.setInterpolator(curve);
        a.addUpdateListener(v -> step.at((float) v.getAnimatedValue()));
        a.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!cancelled && running == a) end.run();
            }
        });
        a.start();
        return a;
    }

    /**
     * Constant speed with a gentle start and stop: the speed ramps up over the first {@code e} of the time and down
     * over the last {@code e} (quadratic, so position is smooth), never overshooting.
     */
    static final class EasedLinear implements Interpolator {
        private final float e;

        EasedLinear(float e) {
            this.e = Math.max(0f, Math.min(0.5f, e));
        }

        @Override
        public float getInterpolation(float t) {
            if (e <= 0f) return t;
            float v = 1f / (1f - e);   // the cruising speed that covers 1 in total
            if (t < e) return v * t * t / (2f * e);
            if (t > 1f - e) {
                float r = 1f - t;
                return 1f - v * r * r / (2f * e);
            }
            return v * (t - e / 2f);
        }
    }
}
