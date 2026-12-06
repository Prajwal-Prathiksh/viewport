package com.gathin.tvhome;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * One band across Home's top bar, from the clock's cap height down to its baseline: the date's caps start at its top,
 * the weather line sits on its bottom (the clock's baseline), the divider beside the clock spans it, and the Now
 * playing card's art fills it at the right margin, the song on the date's baseline and the artist on the weather's.
 * Only translations and the divider's height change, so the bar's layout and widths stay as they were.
 */
final class TopBand {
    private final FrameLayout root;
    private final TextView clock, date;
    private final View divider;
    private View weather;
    private FrameLayout slot;
    private NowPlayingCard card;
    private boolean bare;
    private final Rect bounds = new Rect();
    private final Runnable apply = this::apply;

    TopBand(FrameLayout root, TextView clock, View divider, TextView date) {
        this.root = root;
        this.clock = clock;
        this.divider = divider;
        this.date = date;
        View.OnLayoutChangeListener l = (v, a, b, c, d, e, f, g, h) -> schedule();
        clock.addOnLayoutChangeListener(l);
        date.addOnLayoutChangeListener(l);
        ((View) date.getParent()).addOnLayoutChangeListener(l);
    }

    void setWeather(View weather) {
        this.weather = weather;
        weather.addOnLayoutChangeListener((v, a, b, c, d, e, f, g, h) -> schedule());
        schedule();
    }

    void setCard(FrameLayout slot, NowPlayingCard card, boolean bare) {
        this.slot = slot;
        this.card = card;
        this.bare = bare;
        schedule();
    }

    void schedule() {
        root.removeCallbacks(apply);
        root.post(apply);
    }

    /** The view's top in root's layout coordinates (translations left out, so applying them never feeds back). */
    private int top(View v) {
        int y = 0;
        for (View cur = v; cur != null && cur != root; ) {
            y += cur.getTop();
            ViewParent p = cur.getParent();
            cur = p instanceof View ? (View) p : null;
        }
        return y;
    }

    private int left(View v) {
        int x = 0;
        for (View cur = v; cur != null && cur != root; ) {
            x += cur.getLeft();
            ViewParent p = cur.getParent();
            cur = p instanceof View ? (View) p : null;
        }
        return x;
    }

    private int capHeight(TextView t, String sample) {
        t.getPaint().getTextBounds(sample, 0, sample.length(), bounds);
        return -bounds.top;
    }

    private void apply() {
        if (clock.getHeight() == 0 || clock.getVisibility() != View.VISIBLE) return;
        int baseline = top(clock) + clock.getBaseline();
        int band = capHeight(clock, "0");
        int bandTop = baseline - band;
        int dateCap = capHeight(date, "H");
        date.setTranslationY(bandTop + dateCap - (top(date) + date.getBaseline()));
        if (weather != null && weather.getVisibility() == View.VISIBLE && weather.getBaseline() >= 0) {
            weather.setTranslationY(baseline - (top(weather) + weather.getBaseline()));
        }
        if (divider.getVisibility() == View.VISIBLE) {
            ViewGroup.LayoutParams lp = divider.getLayoutParams();
            if (lp.height != band) {
                lp.height = band;
                divider.setLayoutParams(lp);   // lays out again, and this runs once more
            } else {
                divider.setTranslationY(bandTop - top(divider));
            }
        }
        if (card != null && slot != null) {
            card.alignToBand(band, dateCap, bare);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) slot.getLayoutParams();
            int topMargin = bandTop - slot.getPaddingTop() - card.bandInsetPx();
            int endMargin = left(clock) - slot.getPaddingRight();
            if (lp.topMargin != topMargin || lp.getMarginEnd() != endMargin) {
                lp.topMargin = topMargin;
                lp.setMarginEnd(endMargin);
                slot.setLayoutParams(lp);
            }
        }
    }
}
