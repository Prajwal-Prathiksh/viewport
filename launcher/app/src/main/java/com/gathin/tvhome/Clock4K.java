package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.view.Display;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

/**
 * gallery_clock_4k: the glass clock drawn at the panel's own resolution. Google TV draws apps at 1920x1080 and the TV
 * scales the picture up twice over, which softens the large digits' edges. A SurfaceView's buffer is composed straight
 * onto the panel, so a buffer twice the view's size reaches the screen pixel for pixel, as a video player's does.
 * It sits exactly over the GlassClock (which then draws nothing), follows its glide, scale and fade before every
 * frame, and draws only when the clock changes (the minute, the tint).
 */
final class Clock4K extends SurfaceView implements SurfaceHolder.Callback {
    private final GlassClock clock;
    /** Panel pixels per app pixel: 2 on a 4K panel running the 1080p interface; 1 elsewhere (then nothing is gained). */
    final int factor;
    private int bufW, bufH;
    private boolean ready, drawn, still = true;
    private final ViewTreeObserver.OnPreDrawListener follow = () -> {
        follow();
        return true;
    };

    Clock4K(Context ctx, GlassClock clock) {
        super(ctx);
        this.clock = clock;
        factor = panelFactor(ctx);
        setZOrderOnTop(true);   // over the gallery's picture, in the app's own window
        getHolder().setFormat(PixelFormat.TRANSLUCENT);
        getHolder().addCallback(this);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setFocusable(false);
        clock.setHiRes(this);
    }

    /** How many panel pixels each app pixel covers, from the display's physical mode. */
    static int panelFactor(Context ctx) {
        try {
            android.hardware.display.DisplayManager dm = ctx.getSystemService(android.hardware.display.DisplayManager.class);
            Display d = dm != null ? dm.getDisplay(Display.DEFAULT_DISPLAY) : null;
            if (d == null) return 1;
            int physical = d.getMode().getPhysicalWidth(), logical = ctx.getResources().getDisplayMetrics().widthPixels;
            return logical > 0 ? Math.max(1, Math.round(physical / (float) logical)) : 1;
        } catch (RuntimeException e) {
            return 1;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(follow);
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(follow);
        clock.setHiResShowing(false);
        super.onDetachedFromWindow();
    }

    /** Before each frame: the clock's place, size and transform, so the surface moves with it (no redraw). */
    private void follow() {
        ViewGroup.LayoutParams p = getLayoutParams();
        if (p instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) p;
            int w = clock.getWidth(), h = clock.getHeight();
            if (w > 0 && (lp.width != w || lp.height != h || lp.leftMargin != clock.getLeft() || lp.topMargin != clock.getTop())) {
                lp.width = w;
                lp.height = h;
                lp.leftMargin = clock.getLeft();
                lp.topMargin = clock.getTop();
                setLayoutParams(lp);
            }
            if (w > 0 && (bufW != w * factor || bufH != h * factor)) {
                bufW = w * factor;
                bufH = h * factor;
                getHolder().setFixedSize(bufW, bufH);
            }
        }
        if (getPivotX() != clock.getPivotX()) setPivotX(clock.getPivotX());
        if (getPivotY() != clock.getPivotY()) setPivotY(clock.getPivotY());
        if (getScaleX() != clock.getScaleX()) setScaleX(clock.getScaleX());
        if (getScaleY() != clock.getScaleY()) setScaleY(clock.getScaleY());
        if (getTranslationX() != clock.getTranslationX()) setTranslationX(clock.getTranslationX());
        if (getTranslationY() != clock.getTranslationY()) setTranslationY(clock.getTranslationY());
        View parent = (View) getParent();
        float a = clock.getAlpha() * (parent != null ? parent.getAlpha() : 1f);
        // Gliding (the gallery opening or closing, Home's clock morphing into this one): the clock view itself draws
        // and moves, as the surface does not follow a scale smoothly; the 4K surface is for the clock at rest.
        still = !clock.moving() && clock.getScaleX() == 1f && clock.getScaleY() == 1f && clock.getTranslationX() == 0f
                && clock.getTranslationY() == 0f && a >= 0.999f;
        clock.setHiResShowing(still && drawn);
        int vis = still && clock.getVisibility() == VISIBLE && clock.isShown() ? VISIBLE : INVISIBLE;
        if (getAlpha() != a) setAlpha(a);
        if (getVisibility() != vis) setVisibility(vis);
    }

    /** The clock changed: draw it again on the surface (a no-op until the surface exists). */
    void redraw() {
        if (ready) post(this::draw4k);
    }

    private void draw4k() {
        if (!ready || clock.getWidth() == 0) return;
        SurfaceHolder h = getHolder();
        Canvas c = null;
        try {
            c = h.lockHardwareCanvas();
            if (c == null) return;
            c.drawColor(0, PorterDuff.Mode.CLEAR);
            c.scale(c.getWidth() / (float) clock.getWidth(), c.getHeight() / (float) clock.getHeight());
            clock.drawGlass(c);
        } catch (RuntimeException e) {
            return;
        } finally {
            if (c != null) {
                try {
                    h.unlockCanvasAndPost(c);
                } catch (RuntimeException ignored) {
                    // the surface went away while drawing
                }
            }
        }
        if (!drawn) {
            drawn = true;
            if (still) clock.setHiResShowing(true);
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        ready = true;
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        ready = true;
        draw4k();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        ready = false;
        drawn = false;
        clock.setHiResShowing(false);
    }
}
