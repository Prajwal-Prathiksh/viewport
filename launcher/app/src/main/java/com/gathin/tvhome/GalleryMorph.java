package com.gathin.tvhome;

import android.animation.TimeAnimator;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.ViewParent;
import android.view.animation.Interpolator;
import android.widget.TextView;

/**
 * Home to gallery and back as one scene: what both have morphs instead of fading out and in again. Home's clock
 * becomes the gallery's (glided and scaled to its smaller top-left place, the date and weather column easing left
 * and out beside it); Home's Now playing card becomes the gallery's bare one (its art moved and scaled onto the
 * gallery card's art, text travelling with it, the glass dissolving). One animator, the motion spec's curve
 * (cubic-bezier 0.2, 0, 0, 1), the card 80 ms after the clock and slower; layers only while it runs, nothing allocated per frame.
 * Each part goes from where it is now, so an exit during the opening simply turns back.
 */
final class GalleryMorph {
    /** The clock's and the card's own durations (the card gets longer: it travels furthest), the card starting later. */
    static final long CLOCK_OPEN_MS = 850, CARD_OPEN_MS = 1050, CLOCK_CLOSE_MS = 700, CARD_CLOSE_MS = 850, STAGGER_MS = 80;
    /** The whole exit, until Home's own clock and card take over. */
    static final long CLOSE_MS = STAGGER_MS + CARD_CLOSE_MS;
    private static final Interpolator CURVE = Fx.ARRIVE;
    /**
     * The longest step the morph takes between two frames, as a game clamps its frame time: a frame that comes late (Home
     * laying itself out again, a layer being drawn) moves the glide on by at most this, instead of skipping part of it.
     */
    private static final long MAX_STEP_MS = 34;

    private final View root, chrome;
    private final TextView homeClock;
    private final View dateColumn, slot;
    private final NowPlayingCard homeCard;
    private final View topBar;
    private final float density;

    private GalleryView view;
    private TimeAnimator anim;
    private boolean clockMorphs, cardMorphs, opening;
    private final int[] a = new int[2], b = new int[2];
    /** Per part: from and to of {scale, translationX, translationY}, plus the fades. */
    private float cS0, cX0, cY0, cS1, cX1, cY1;
    private float kS0, kX0, kY0, kS1, kX1, kY1;
    private float rule0, rule1, slot0, slot1, date0, date1;

    GalleryMorph(View root, View chrome, TextView homeClock, View dateColumn, View slot, NowPlayingCard homeCard) {
        this.root = root;
        this.chrome = chrome;
        this.homeClock = homeClock;
        this.dateColumn = dateColumn;
        this.slot = slot;
        this.homeCard = homeCard;
        this.topBar = childOf(chrome, homeClock);
        density = root.getResources().getDisplayMetrics().density;
    }

    /** The ancestor of {@code v} that is a direct child of {@code parent}, or null. */
    private static View childOf(View parent, View v) {
        View cur = v;
        while (cur != null) {
            ViewParent p = cur.getParent();
            if (p == parent) return cur;
            cur = p instanceof View ? (View) p : null;
        }
        return null;
    }

    /** Home's card is on screen, so the gallery's should come from it (and go back to it). */
    boolean homeCardShown() {
        return homeCard != null && slot != null && homeCard.isCardShown() && slot.getVisibility() == View.VISIBLE;
    }

    private boolean homeClockShown() {
        return homeClock != null && homeClock.isShown() && homeClock.getWidth() > 0;
    }

    /** Whether Home's card slot is handled here (so the chrome's own glide leaves it alone). */
    boolean ownsSlot() {
        return cardMorphs;
    }

    /** Before the gallery's first layout: the parts that will morph wait unseen for {@link #open}. */
    void prepare(GalleryView v, boolean cardWillMorph) {
        view = v;
        clockMorphs = homeClockShown();
        cardMorphs = cardWillMorph && v.card() != null;
        if (clockMorphs) {
            v.clock().setAlpha(0f);
            moving(v.clock(), true);
        }
        if (cardMorphs) {
            v.cardHolder().setAlpha(0f);
            v.card().appearInstantly();
        }
    }

    /** Layout coordinates in root, translations left out. */
    private void pos(View v, int[] out) {
        int x = 0, y = 0;
        for (View cur = v; cur != null && cur != root; ) {
            x += cur.getLeft();
            y += cur.getTop();
            ViewParent p = cur.getParent();
            cur = p instanceof View ? (View) p : null;
        }
        out[0] = x;
        out[1] = y;
    }

    /**
     * A one-line TextView's baseline. getBaseline() is -1 while the text waits for a layout pass, as Home's clock does
     * when the minute turned while the gallery hid it: then the same line from the font's metrics.
     */
    static int baseline(TextView t) {
        if (t.getLayout() != null) return t.getBaseline();
        android.graphics.Paint.FontMetricsInt fm = t.getPaint().getFontMetricsInt();
        return t.getExtendedPaddingTop() - (t.getIncludeFontPadding() ? fm.top : fm.ascent);
    }

    /** The gallery clock's transform that lays it exactly over Home's clock: {scale, dx, dy}. */
    private boolean clockAtHome(float[] out) {
        TextView g = view.clock();
        if (g.getWidth() == 0 || g.getTextSize() <= 0) return false;
        g.setPivotX(g.getPaddingLeft());
        g.setPivotY(baseline(g));
        pos(homeClock, a);
        pos(g, b);
        // Scaled so both clocks' digits span the same width, not by text size: the two can be different faces (the
        // glass clock is heavier and spaced wider), and matched ends keep the crossfade from showing two outlines.
        float hw = homeClock.getLayout() != null ? homeClock.getLayout().getLineWidth(0) : 0f;
        float gw = g.getLayout() != null ? g.getLayout().getLineWidth(0) : 0f;
        out[0] = hw > 0f && gw > 0f && homeClock.getText().toString().equals(g.getText().toString())
                ? hw / gw : homeClock.getTextSize() / g.getTextSize();
        out[1] = (a[0] + homeClock.getPaddingLeft()) - (b[0] + g.getPaddingLeft());
        out[2] = (a[1] + baseline(homeClock)) - (b[1] + baseline(g));
        return true;
    }

    /** The card holder's transform that lays the gallery card's art over Home's: {scale, dx, dy}. */
    private boolean cardAtHome(float[] out) {
        View holder = view.cardHolder(), miniArt = view.card().artView(), homeArt = homeCard.artView();
        if (holder.getWidth() == 0 || miniArt.getWidth() == 0 || homeArt.getWidth() == 0) return false;
        holder.setPivotX(0f);
        holder.setPivotY(0f);
        pos(homeArt, a);
        pos(holder, b);
        float s = homeArt.getWidth() / (float) miniArt.getWidth();
        int[] inHolder = new int[]{0, 0};
        for (View cur = miniArt; cur != holder && cur != null; ) {
            inHolder[0] += cur.getLeft();
            inHolder[1] += cur.getTop();
            ViewParent p = cur.getParent();
            cur = p instanceof View ? (View) p : null;
        }
        out[0] = s;
        out[1] = a[0] - b[0] - s * inHolder[0];
        out[2] = a[1] - b[1] - s * inHolder[1];
        return true;
    }

    private final float[] tmp = new float[3];

    /** Home to gallery, once the gallery has been laid out. */
    void open() {
        if (view == null) return;
        start(true, null);
    }

    /** Gallery to Home; {@code end} runs when the parts are back on Home (at once when nothing morphs). */
    void close(Runnable end) {
        if (view != null && cardMorphs && !(view.card().isCardShown() && homeCardShown())) cardMorphs = false;
        if (view == null || (!clockMorphs && !cardMorphs)) {
            reset();
            if (end != null) end.run();
            return;
        }
        // Home was hidden under the gallery: its clock may have ticked (no text layout until the next pass) and its card
        // re-laid out. Measure where they land after that pass, on the next frame, not now. That frame also does the
        // heavy work up front: Home's first draw, the layers the glide moves, the clock's own digits instead of its 4K
        // surface. The glide starts on the vsync after it, so its first step is not a late frame.
        cancelPendingClose();
        warm();
        pendingClose = new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                cancelPendingClose();
                root.postOnAnimation(() -> {
                    if (view != null) start(false, end);
                    else if (end != null) end.run();
                });
                return true;
            }
        };
        root.getViewTreeObserver().addOnPreDrawListener(pendingClose);
        root.invalidate();
    }

    private android.view.ViewTreeObserver.OnPreDrawListener pendingClose;

    /** The layers the close moves, made (and drawn, on the next frame) before it starts. */
    private void warm() {
        if (clockMorphs) {
            moving(view.clock(), true);
            if (dateColumn != null) dateColumn.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
        if (cardMorphs) {
            view.cardHolder().setLayerType(View.LAYER_TYPE_HARDWARE, null);
            slot.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
    }

    private static void moving(TextView clock, boolean on) {
        if (clock instanceof GlassClock) ((GlassClock) clock).setMoving(on);
    }

    private void cancelPendingClose() {
        if (pendingClose == null) return;
        root.getViewTreeObserver().removeOnPreDrawListener(pendingClose);
        pendingClose = null;
    }

    boolean morphing() {
        return clockMorphs || cardMorphs;
    }

    private long clockMs, cardMs;

    private void start(boolean open, Runnable end) {
        clockMs = open ? CLOCK_OPEN_MS : CLOCK_CLOSE_MS;
        cardMs = open ? CARD_OPEN_MS : CARD_CLOSE_MS;
        long ms = Math.max(clockMs, STAGGER_MS + cardMs);
        stopAnim();
        opening = open;
        TextView g = view.clock();
        if (clockMorphs && clockAtHome(tmp)) {
            cS0 = open && g.getAlpha() == 0f ? tmp[0] : g.getScaleX();
            cX0 = open && g.getAlpha() == 0f ? tmp[1] : g.getTranslationX();
            cY0 = open && g.getAlpha() == 0f ? tmp[2] : g.getTranslationY();
            cS1 = open ? 1f : tmp[0];
            cX1 = open ? 0f : tmp[1];
            cY1 = open ? 0f : tmp[2];
            g.setAlpha(1f);
            homeClock.setAlpha(0f);
        } else if (clockMorphs) {
            clockMorphs = false;
            g.setAlpha(1f);
        }
        if (cardMorphs && cardAtHome(tmp)) {
            View h = view.cardHolder();
            boolean fresh = open && h.getAlpha() == 0f;
            kS0 = fresh ? tmp[0] : h.getScaleX();
            kX0 = fresh ? tmp[1] : h.getTranslationX();
            kY0 = fresh ? tmp[2] : h.getTranslationY();
            kS1 = open ? 1f : tmp[0];
            kX1 = open ? 0f : tmp[1];
            kY1 = open ? 0f : tmp[2];
            h.setAlpha(1f);
            View r = view.card().ruleView();
            rule0 = fresh ? 0f : (r == null ? 1f : r.getAlpha());
            rule1 = open ? 1f : 0f;
            slot0 = slot.getAlpha();
            slot1 = open ? 0f : 1f;
            h.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            slot.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        } else if (cardMorphs) {
            cardMorphs = false;
            view.cardHolder().setAlpha(1f);
        }
        if (clockMorphs && dateColumn != null) {
            date0 = dateColumn.getAlpha();
            date1 = open ? 0f : 1f;
            dateColumn.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
        if (clockMorphs) moving(g, true);
        // Each part eases on its own clock (the stagger), from one time that advances by the frames' own spacing, at
        // most MAX_STEP_MS a frame, and scaled like any animator (the developer option).
        float scale = ValueAnimator.areAnimatorsEnabled() ? android.provider.Settings.Global.getFloat(
                root.getContext().getContentResolver(), android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) : 0f;
        TimeAnimator v = new TimeAnimator();
        played = 0f;
        v.setTimeListener((an, total, dt) -> {
            if (anim != an) return;
            played += Math.min(dt, MAX_STEP_MS) / (scale > 0f ? scale : 1f);
            if (scale > 0f && played < ms) {
                step(played);
                return;
            }
            stopAnim();
            step(ms);
            finish(open);
            if (end != null) end.run();
        });
        anim = v;
        v.start();
    }

    /** Time into the running morph, in ms (see MAX_STEP_MS). */
    private float played;

    private void stopAnim() {
        if (anim == null) return;
        TimeAnimator a = anim;
        anim = null;
        a.setTimeListener(null);
        a.cancel();
    }

    private static float clamp(float t) {
        return t < 0f ? 0f : t > 1f ? 1f : t;
    }

    private static float lerp(float x, float y, float t) {
        return x + (y - x) * t;
    }

    private void step(float elapsed) {
        if (topBar != null) topBar.setTranslationY(-chrome.getTranslationY());   // the top bar stays put; the dock drops
        if (clockMorphs) {
            // Closing, the big clock leaves gently (the standard ease): the arrival curve moves a third of the way in its
            // first two frames, which on a clock twice Home's size reads as a jump rather than a glide.
            float t = (opening ? CURVE : Fx.EASE).getInterpolation(clamp(elapsed / clockMs));
            TextView g = view.clock();
            float s = lerp(cS0, cS1, t);
            g.setScaleX(s);
            g.setScaleY(s);
            g.setTranslationX(lerp(cX0, cX1, t));
            g.setTranslationY(lerp(cY0, cY1, t));
            if (!opening) {
                // Home's clock takes over near the end, at the same place and width, not as a swap at the end. A fade
                // through rather than a crossfade: the gallery's clock (the glass digits can be another face) is mostly
                // gone before Home's comes up, so the two never show as a double outline.
                g.setAlpha(1f - Fx.EASE.getInterpolation(clamp((elapsed - clockMs * 0.55f) / (clockMs * 0.27f))));
                homeClock.setAlpha(Fx.EASE.getInterpolation(clamp((elapsed - clockMs * 0.72f) / (clockMs * 0.28f))));
            }
            if (dateColumn != null) {
                // Out in the first 45% (opening) or in over the last 55% (closing), drifting 24 dp to the left.
                float d = opening ? clamp(elapsed / (clockMs * 0.45f)) : clamp((elapsed - clockMs * 0.45f) / (clockMs * 0.55f));
                float da = lerp(date0, date1, opening ? Fx.LEAVE.getInterpolation(d) : CURVE.getInterpolation(d));
                dateColumn.setAlpha(da);
                dateColumn.setTranslationX(-24 * density * (1f - da));
            }
        }
        if (cardMorphs) {
            float k = elapsed - STAGGER_MS;
            float t = CURVE.getInterpolation(clamp(k / cardMs));
            View h = view.cardHolder();
            float s = lerp(kS0, kS1, t);
            h.setScaleX(s);
            h.setScaleY(s);
            h.setTranslationX(lerp(kX0, kX1, t));
            h.setTranslationY(lerp(kY0, kY1, t));
            View r = view.card().ruleView();
            if (r != null) r.setAlpha(lerp(rule0, rule1, t * t));
            if (opening) {
                // The glass dissolves early on the way out, slightly growing.
                float sa = lerp(slot0, slot1, clamp(k / (cardMs * 0.4f)));
                slot.setAlpha(sa);
                float grow = 1f + 0.03f * (1f - sa);
                slot.setScaleX(grow);
                slot.setScaleY(grow);
            } else {
                // Home: the small card's words go first, while its art travels; Home's card (drawn above) fades in at
                // its own size over the last 30%, once the art has landed on Home's, so no art or title shows twice.
                View words = view.card().textView();
                if (words != null) words.setAlpha(1f - Fx.LEAVE.getInterpolation(clamp(k / (cardMs * 0.35f))));
                slot.setAlpha(lerp(slot0, slot1, Fx.EASE.getInterpolation(clamp((k - cardMs * 0.7f) / (cardMs * 0.3f)))));
                slot.setScaleX(1f);
                slot.setScaleY(1f);
            }
        }
    }

    private void finish(boolean open) {
        if (cardMorphs) {
            view.cardHolder().setLayerType(View.LAYER_TYPE_NONE, null);
            slot.setLayerType(View.LAYER_TYPE_NONE, null);
        }
        if (dateColumn != null) dateColumn.setLayerType(View.LAYER_TYPE_NONE, null);
        if (clockMorphs) moving(view.clock(), !open);
        if (!open) {
            // Home's own clock and card take over exactly where the gallery's landed.
            if (clockMorphs) {
                homeClock.setAlpha(1f);
                view.clock().setAlpha(0f);
            }
            if (cardMorphs) view.cardHolder().setAlpha(0f);
            if (topBar != null) topBar.setTranslationY(0f);
        }
    }

    /** Everything on Home back as it was, at once (Home leaving the screen, or nothing to morph). */
    void reset() {
        cancelPendingClose();
        stopAnim();
        if (view != null) moving(view.clock(), false);
        if (homeClock != null) homeClock.setAlpha(1f);
        if (dateColumn != null) {
            dateColumn.setAlpha(1f);
            dateColumn.setTranslationX(0f);
            dateColumn.setLayerType(View.LAYER_TYPE_NONE, null);
        }
        if (slot != null) {
            slot.setScaleX(1f);
            slot.setScaleY(1f);
            slot.setLayerType(View.LAYER_TYPE_NONE, null);
        }
        if (topBar != null) topBar.setTranslationY(0f);
        clockMorphs = cardMorphs = false;
        view = null;
    }
}
