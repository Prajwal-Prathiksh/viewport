package com.gathin.tvhome;

import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * dock_buttons: the top bar's Inputs, app library and Settings buttons, moved to the right end of the dock as small
 * round glass buttons after a hairline. The grid gives up that much width on its right and the dock band
 * (DockDecoration.setExtraEnd) reaches over them. The bar lives in Home's root and follows the dock's last tile.
 *
 * Keys: Right from the last dock tile comes here; Left/Right walk the buttons and Left from the first goes back to
 * the last tile; Down goes to the grid under the dock; Up is the host's (gallery, or nothing).
 */
final class DockButtons {
    interface Host {
        int dockSize();
        void focusTile(int position);
        int appCount();
        /** Up from a button: true when handled (gallery). */
        boolean onDockUp();
    }

    static final float BUTTON_DP = 36f, GAP_DP = 10f, LINE_MARGIN_DP = 18f;

    final LinearLayout bar;
    private final List<View> buttons = new ArrayList<>();
    private final RecyclerView grid;
    private final DockDecoration decoration;
    private final FrameLayout root;
    private final Host host;
    private final float density;
    private final int basePaddingEnd;
    private final int[] rootXY = new int[2], cardXY = new int[2], gridXY = new int[2];
    private int lastGridX = Integer.MIN_VALUE, lastGridY = Integer.MIN_VALUE;
    private int reserved = -1;
    /** appearance: each button's glass (rest and focused), recoloured in place. */
    private final List<android.graphics.drawable.GradientDrawable> rest = new ArrayList<>(), focus = new ArrayList<>();
    private final View line;
    private final int[] restColors = new int[2];
    /** The tiles' focus glass glides onto the buttons (MainActivity): their own focused fill steps aside. */
    private boolean glassFocus = true;

    boolean glassFocus() {
        return glassFocus;
    }

    /** Buttons that act only on a deliberate OK (onOk), and the one whose OK went down cleanly. */
    private final java.util.Map<View, Runnable> okActions = new java.util.HashMap<>();
    private View okArmed;

    DockButtons(FrameLayout root, RecyclerView grid, DockDecoration decoration, float density, Host host, View... moved) {
        this.root = root;
        this.grid = grid;
        this.decoration = decoration;
        this.density = density;
        this.host = host;
        basePaddingEnd = grid.getPaddingEnd();
        bar = new LinearLayout(root.getContext());
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        bar.setVisibility(View.INVISIBLE);
        bar.setTag(R.id.look_skip, Boolean.TRUE);   // setLook colours it
        line = new View(root.getContext());
        line.setBackgroundColor(0x40FFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.max(1, Math.round(density)), dp(40));
        lp.setMarginStart(dp(LINE_MARGIN_DP));
        lp.setMarginEnd(dp(LINE_MARGIN_DP - GAP_DP));
        bar.addView(line, lp);
        for (View b : moved) {
            if (b.getParent() instanceof ViewGroup) ((ViewGroup) b.getParent()).removeView(b);
            if (b instanceof TextView) {
                TextView t = (TextView) b;
                if (t.getText() != null && t.getText().length() > 0) t.setContentDescription(t.getText());
                t.setText(null);
                t.setCompoundDrawablePadding(0);
                int pad = dp(7);
                t.setPaddingRelative(pad, 0, pad, 0);
            }
            glass(b);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(BUTTON_DP), dp(BUTTON_DP));
            blp.setMarginStart(dp(GAP_DP));
            bar.addView(b, blp);
            buttons.add(b);
            b.setOnKeyListener(this::onKey);
        }
        // Before the first layout: AppAdapter sizes the tiles from the grid's inner width when it makes them.
        reserve(dp(LINE_MARGIN_DP) + Math.max(1, Math.round(density)) + dp(LINE_MARGIN_DP - GAP_DP)
                + buttons.size() * dp(BUTTON_DP + GAP_DP) + dp(4));
        root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));
        bar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> place());
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                place();
            }
        });
        grid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> place());
        grid.getViewTreeObserver().addOnGlobalLayoutListener(this::place);
        // The chrome glides (the gallery opening and closing) without a layout or a scroll: follow the grid on screen.
        android.view.ViewTreeObserver.OnPreDrawListener follow = () -> {
            grid.getLocationInWindow(gridXY);
            if (gridXY[0] != lastGridX || gridXY[1] != lastGridY) {
                lastGridX = gridXY[0];
                lastGridY = gridXY[1];
                place();
            }
            return true;
        };
        // On the window's observer, which outlives a recreate(): off again when the bar leaves the window.
        bar.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { v.getViewTreeObserver().addOnPreDrawListener(follow); }
            @Override public void onViewDetachedFromWindow(View v) { v.getViewTreeObserver().removeOnPreDrawListener(follow); }
        });
    }

    /** pill_bg's two looks as drawables of this bar's own, so the palette can recolour them. */
    private void glass(View b) {
        android.graphics.drawable.GradientDrawable r = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x2EFFFFFF, 0x14FFFFFF});
        r.setCornerRadius(dp(BUTTON_DP / 2));
        r.setStroke(Math.max(1, dp(1)), 0x38FFFFFF);
        android.graphics.drawable.GradientDrawable f = new android.graphics.drawable.GradientDrawable();
        f.setColor(0xF5FFFFFF);
        f.setCornerRadius(dp(BUTTON_DP / 2));
        android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, f);
        s.addState(new int[0], r);
        int l = b.getPaddingLeft(), t = b.getPaddingTop(), rt = b.getPaddingRight(), bt = b.getPaddingBottom();
        b.setBackground(s);
        b.setPadding(l, t, rt, bt);
        rest.add(r);
        focus.add(f);
    }

    /** liquid_glass: each button's resting glass is a LiquidGlass circle (setLook keeps it at the palette). */
    private final List<LiquidGlass.Background> liquid = new ArrayList<>();

    /**
     * liquid_glass: the buttons rest on round clear glass, as the dock and its panels: an inner light band brightest at
     * the top, a hairline catching the light top left and bottom right, and a slight lift over what is behind. Focus
     * stays the gliding glass (or the palette's focus fill), as before.
     */
    int liquidCount() {
        return liquid.size();
    }

    View button(int i) {
        return buttons.get(i);
    }

    LiquidGlass.Background liquid(int i) {
        return liquid.get(i);
    }

    void useLiquidGlass() {
        if (!liquid.isEmpty()) return;
        for (int i = 0; i < buttons.size(); i++) {
            View b = buttons.get(i);
            LiquidGlass.Background lg = new LiquidGlass.Background(density, dp(BUTTON_DP / 2));
            lg.glass.setBand(1.1f);
            android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
            // Focused: the gliding glass is the highlight, over the button's own resting glass.
            s.addState(new int[]{android.R.attr.state_focused}, glassFocus ? lg : new android.graphics.drawable.LayerDrawable(
                    new android.graphics.drawable.Drawable[]{lg, focus.get(i)}));
            s.addState(new int[0], lg);
            int l = b.getPaddingLeft(), t = b.getPaddingTop(), rt = b.getPaddingRight(), bt = b.getPaddingBottom();
            b.setBackground(s);
            b.setPadding(l, t, rt, bt);
            b.setLayerType(View.LAYER_TYPE_HARDWARE, null);   // the glass is drawn once, not replayed every frame
            liquid.add(lg);
        }
    }

    /** appearance: the buttons' glass, icons and hairline at the palette. */
    void setLook(Look look) {
        float n = look.night;
        for (LiquidGlass.Background lg : liquid) {
            lg.glass.setNight(n);
            lg.invalidateSelf();
        }
        restColors[0] = Look.mix(0x2EFFFFFF, 0x14FFC890, n);
        restColors[1] = Look.mix(0x14FFFFFF, 0x05FFC890, n);
        int stroke = Look.mix(0x38FFFFFF, 0x1AFFB070, n);
        int focusStroke = Look.alpha(look.focusRim, n);
        for (int i = 0; i < rest.size(); i++) {
            rest.get(i).setColors(restColors);
            rest.get(i).setStroke(Math.max(1, dp(1)), stroke);
            if (glassFocus) {
                // The gliding glass is the highlight: under it the button keeps its resting glass.
                focus.get(i).setColor(0);
                focus.get(i).setStroke(0, 0);
            } else {
                focus.get(i).setColor(look.focusFill);   // by night: darker glass with an amber rim, never a white disc
                focus.get(i).setStroke(Math.max(1, dp(1.5f)), focusStroke);
            }
        }
        android.content.res.ColorStateList icons = glassFocus
                ? Look.pair(look.text(0xFFFFFFFF, 0.1f), look.text(0xFFFFFFFF, 0.35f))
                : Look.pair(look.focusText, look.text(0xFFFFFFFF, 0.35f));
        for (View b : buttons) {
            if (b instanceof TextView) ((TextView) b).setCompoundDrawableTintList(icons);
        }
        // The hairline before the buttons: gone by night (one line fewer).
        line.setBackgroundColor(Look.alpha(look.text(0x40FFFFFF), 1f - n));
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    /** The width the bar needs: the grid's right padding grows by it and the band reaches that far. */
    private void reserve(int w) {
        if (w == reserved) return;
        reserved = w;
        decoration.setExtraEnd(w);
        grid.setPaddingRelative(grid.getPaddingStart(), grid.getPaddingTop(), basePaddingEnd + w, grid.getPaddingBottom());
        grid.invalidateItemDecorations();
    }

    /** Puts the bar right of the last dock tile, centred on it; hidden while the dock is off screen. */
    void place() {
        int last = Math.min(host.dockSize(), host.appCount()) - 1;
        RecyclerView.ViewHolder vh = last < 0 ? null : grid.findViewHolderForAdapterPosition(last);
        View card = vh == null ? null : vh.itemView.findViewById(R.id.card);
        if (card == null || card.getWidth() == 0) {
            bar.setVisibility(View.INVISIBLE);
            return;
        }
        root.getLocationInWindow(rootXY);
        card.getLocationInWindow(cardXY);
        // The card may be scaled by focus; use its layout size around its centre.
        float cx = cardXY[0] - rootXY[0] + card.getWidth() * card.getScaleX() / 2f;
        float cy = cardXY[1] - rootXY[1] + card.getHeight() * card.getScaleY() / 2f;
        float right = cx + card.getWidth() / 2f;
        // Right-aligned in the reserved room, so a hidden button (Inputs on a box without inputs) leaves no hole.
        bar.setX(right + reserved - dp(4) - bar.getWidth() - (cellGap(card) - dp(4)) / 2f);
        bar.setY(cy - bar.getHeight() / 2f);
        boolean onScreen = cy > 0 && cy < root.getHeight();
        bar.setVisibility(onScreen ? View.VISIBLE : View.INVISIBLE);
    }

    /** Half the space between two dock tiles, so the hairline sits as far from the last tile as tiles sit apart. */
    private float cellGap(View card) {
        int cols = Math.max(1, host.dockSize());
        int inner = grid.getWidth() - grid.getPaddingLeft() - grid.getPaddingRight();
        return Math.max(0f, inner / (float) cols - card.getWidth());
    }

    /**
     * {@code b} acts only on a deliberate OK: a fresh press (no repeat) on it, then its release while it still has
     * focus. A held OK (repeats, long press) and anything synthesized as a click do nothing.
     */
    void onOk(View b, Runnable action) {
        b.setOnClickListener(null);
        b.setClickable(false);
        b.setLongClickable(false);
        okActions.put(b, action);
    }

    View first() {
        for (View b : buttons) if (b.getVisibility() == View.VISIBLE) return b;
        return null;
    }

    boolean contains(View v) {
        return v != null && buttons.contains(v);
    }

    private boolean onKey(View v, int keyCode, KeyEvent event) {
        if (okActions.containsKey(v) && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                okArmed = event.getRepeatCount() == 0 ? v : null;   // held: disarmed until it is let go
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                boolean go = okArmed == v && v.hasFocus() && !event.isCanceled()
                        && (event.getFlags() & KeyEvent.FLAG_LONG_PRESS) == 0;
                okArmed = null;
                if (go) okActions.get(v).run();
            }
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) okArmed = null;   // any other key in between disarms
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            return keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                    || keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN;
        }
        List<View> shown = new ArrayList<>();
        for (View b : buttons) if (b.getVisibility() == View.VISIBLE) shown.add(b);
        int i = shown.indexOf(v);
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (i > 0) shown.get(i - 1).requestFocus();
                else host.focusTile(Math.min(host.dockSize(), host.appCount()) - 1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (i >= 0 && i < shown.size() - 1) shown.get(i + 1).requestFocus();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: {
                int below = Math.min(host.appCount() - 1, 2 * host.dockSize() - 1);
                if (below >= host.dockSize()) host.focusTile(below);
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_UP:
                host.onDockUp();
                return true;
            default:
                return false;
        }
    }
}
