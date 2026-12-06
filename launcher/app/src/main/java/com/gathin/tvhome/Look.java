package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * appearance: the launcher's one palette, Day or Night ("warm, low-glare": the same glass, dimmer, smoky, its white
 * turned a soft warm white with amber rims). Every part reads its colours from here: plain text and white fills
 * through {@link #tint(View)}, glass through a {@link Listener}. A change crossfades the single {@link #night} amount
 * over {@link #CROSSFADE_MS} in {@link #STEPS} steps, and only then do listeners run. Colours are plain ints mixed in
 * place.
 */
final class Look {
    interface Listener {
        /** The palette changed (each step of a crossfade): read the colours now. */
        void onLook(Look look);
    }

    static final String DAY = "day", NIGHT = "night", AUTO = "auto";
    /** night_palette: Ember (candlelight: amber edges, brown-black glass, cream text). "moonlight" is kept for later. */
    static final String EMBER = "ember", MOONLIGHT = "moonlight";
    static final long CROSSFADE_MS = 1800;
    /** A crossfade's colour steps: smooth to the eye, and a bounded number of text colour changes. */
    static final int STEPS = 48;
    /** Night's warm white (no pure white at night). */
    static final int WARM = 0xE8D4BA;

    /** 0 Day to 1 Night. */
    float night;
    // Derived, recomputed by update(): glass and its rim, the focused row, shadows, glows and the extra dims.
    /** liquid_glass: the glass panels are drawn by LiquidGlass.Background and focus is neutral (setLiquid). */
    boolean liquid;

    /** liquid_glass: neutral focus by night (lighter grey glass, a soft white edge) in place of Ember's amber. */
    void setLiquid(boolean on) {
        liquid = on;
        update();
    }
    int glassTop, glassBottom, glassRim, sheen, focusRim, focusFill, focusText, focusTextMid, smoke, line;
    /** Multipliers for shadow, glow and accent alpha (1 by day), and the extra dims (0 by day). */
    float shadow = 1f, glow = 1f, accent = 1f, wallpaperDim, pictureDim, galleryShade, tileDim, tileRestDim;
    /** night_palette (only Ember is built; anything else is Ember for now). */
    final String palette;

    private final List<Listener> listeners = new ArrayList<>();
    private final List<Tint> tints = new ArrayList<>();
    private ValueAnimator anim;
    private boolean target;

    Look(boolean night) {
        this(night, EMBER);
    }

    Look(boolean night, String palette) {
        this.palette = EMBER;   // MOONLIGHT: a second set of night colours in update(), when it is wanted
        this.night = night ? 1f : 0f;
        target = night;
        update();
    }

    void add(Listener l) {
        listeners.add(l);
        l.onLook(this);
    }

    void remove(Listener l) {
        listeners.remove(l);
    }

    boolean isNight() {
        return night >= 0.5f;
    }

    /** Where it is going (a crossfade under way counts as there). */
    boolean target() {
        return target;
    }

    /** Day or Night; {@code animate} crossfades (the motion spec's curve), else at once. */
    void set(boolean toNight, boolean animate) {
        target = toNight;
        float to = toNight ? 1f : 0f;
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        if (night == to) return;
        if (!animate) {
            apply(to);
            return;
        }
        ValueAnimator a = ValueAnimator.ofFloat(night, to);
        a.setDuration(Math.round(CROSSFADE_MS * Math.abs(to - night)));
        a.setInterpolator(Fx.EASE);
        a.addUpdateListener(x -> {
            float v = (float) x.getAnimatedValue();
            float q = x.getAnimatedFraction() >= 1f ? to : Math.round(v * STEPS) / (float) STEPS;
            if (q != night) apply(q);
        });
        anim = a;
        a.start();
    }

    private void apply(float v) {
        night = v;
        update();
        for (int i = 0; i < tints.size(); i++) tints.get(i).apply();
        for (int i = 0; i < listeners.size(); i++) listeners.get(i).onLook(this);
    }

    /**
     * Ember by night: no white fills (focus is darker glass with an amber rim and cream text), lines about half as
     * strong and amber, the dock's glass deeper and smokier, big text quieter, tiles and pictures dimmer.
     */
    private void update() {
        float t = night;
        glassTop = mix(0xFF2A2A2E, 0xFF17120F, t);
        glassBottom = mix(0xFF161618, 0xFF0B0907, t);
        glassRim = mix(0x33FFFFFF, 0x1FFFB070, t);
        sheen = mix(0x1AFFFFFF, 0x0AFFD2A0, t);
        focusRim = mix(0xCCFFFFFF, 0x8CFFB878, t);
        focusFill = mix(0xF5FFFFFF, 0x2EFFB878, t);
        focusText = mix(0xFF111111, 0xFFEEDAC0, t);
        focusTextMid = mix(0xE6111111, 0xB3E8D2B4, t);
        smoke = mix(0x000B0806, 0x8C0B0806, t);
        line = mix(0x1FFFFFFF, 0x12FFB070, t);
        if (liquid) {
            focusRim = mix(0xCCFFFFFF, 0x40FFFFFF, t);
            focusFill = mix(0xF5FFFFFF, 0x2EFFFFFF, t);
            glassRim = mix(0x33FFFFFF, 0x26FFFFFF, t);
        }
        shadow = 1f - 0.4f * t;
        glow = 1f - 0.55f * t;
        accent = 1f - 0.35f * t;
        wallpaperDim = 0.45f * t;
        pictureDim = 0.30f * t;
        galleryShade = 0.45f * t;
        tileDim = 0.15f * t;
        tileRestDim = 0.22f * t;
    }

    /**
     * A day colour for text or a white glyph, at this palette: by night its alpha drops to 82% and its white turns
     * the warm white; colours that are not white keep their hue and only dim.
     */
    int text(int day) {
        return text(day, 0.24f);
    }

    /** {@code quiet}: how much of its alpha it gives up by night (big text gives up more). */
    int text(int day, float quiet) {
        float t = night;
        if (t <= 0f) return day;
        int a = day >>> 24, r = (day >> 16) & 255, g = (day >> 8) & 255, b = day & 255;
        int na = Math.round(a * (1f - quiet * t));
        boolean white = white(day);
        int wr = white ? (WARM >> 16) & 255 : Math.round(r * 0.85f);
        int wg = white ? (WARM >> 8) & 255 : Math.round(g * 0.85f);
        int wb = white ? WARM & 255 : Math.round(b * 0.85f);
        return (na << 24) | (lerp(r, wr, t) << 16) | (lerp(g, wg, t) << 8) | lerp(b, wb, t);
    }

    static boolean white(int c) {
        return ((c >> 16) & 255) > 230 && ((c >> 8) & 255) > 230 && (c & 255) > 230;
    }

    static int mix(int a, int b, float t) {
        return (lerp(a >>> 24, b >>> 24, t) << 24) | (lerp((a >> 16) & 255, (b >> 16) & 255, t) << 16)
                | (lerp((a >> 8) & 255, (b >> 8) & 255, t) << 8) | lerp(a & 255, b & 255, t);
    }

    static int alpha(int c, float k) {
        return (Math.round((c >>> 24) * k) << 24) | (c & 0xFFFFFF);
    }

    private static int lerp(int x, int y, float t) {
        return Math.round(x + (y - x) * t);
    }

    // ---- views that follow the palette ----------------------------------------------------------

    /**
     * The views under one root whose colours follow the palette: each TextView with a single text colour, each white
     * plain-colour fill (rules, hairlines), each untinted picture's alpha. Their day colours are read once, here.
     * Lists (RecyclerView) and views tagged {@code R.id.look_skip} are left alone.
     */
    final class Tint {
        private final List<TextView> texts = new ArrayList<>();
        private final List<View> fills = new ArrayList<>();
        private final List<ImageView> images = new ArrayList<>();
        private int[] textDay = new int[0], fillDay = new int[0];
        /** Big text (the clock, the app name over the dock): quieter by night. */
        private boolean[] big = new boolean[0];
        /** How much each text gives up by night: a view's own R.id.look_quiet (a Float), else by size. */
        private float[] quiet = new float[0];

        private void collect(View v) {
            if (v.getTag(R.id.look_skip) != null || v instanceof RecyclerView) return;
            if (v instanceof TextView) {
                ColorStateList c = ((TextView) v).getTextColors();
                if (c != null && !c.isStateful()) texts.add((TextView) v);
            } else if (v instanceof ImageView) {
                if (((ImageView) v).getImageTintList() == null) images.add((ImageView) v);
            }
            Drawable bg = v.getBackground();
            if (bg instanceof ColorDrawable && white(((ColorDrawable) bg).getColor())) fills.add(v);
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i));
            }
        }

        private void keepDay() {
            textDay = new int[texts.size()];
            for (int i = 0; i < textDay.length; i++) textDay[i] = texts.get(i).getTextColors().getDefaultColor();
            big = new boolean[texts.size()];
            quiet = new float[texts.size()];
            for (int i = 0; i < big.length; i++) {
                TextView t = texts.get(i);
                big[i] = t.getTextSize() >= 34 * t.getResources().getDisplayMetrics().scaledDensity;
                Object q = t.getTag(R.id.look_quiet);
                quiet[i] = q instanceof Float ? (Float) q : big[i] ? 0.40f : 0.24f;
            }
            fillDay = new int[fills.size()];
            for (int i = 0; i < fillDay.length; i++) fillDay[i] = ((ColorDrawable) fills.get(i).getBackground()).getColor();
        }

        void apply() {
            for (int i = 0; i < textDay.length; i++) texts.get(i).setTextColor(text(textDay[i], quiet[i]));
            // Rules and hairlines: half as strong by night.
            for (int i = 0; i < fillDay.length; i++) fills.get(i).setBackgroundColor(text(fillDay[i], 0.5f));
            int a = Math.round(255 * (1f - 0.18f * night));
            for (int i = 0; i < images.size(); i++) images.get(i).setImageAlpha(a);
        }

        /** A text that set a new day colour of its own (it keeps following the palette from it). */
        void retake(TextView t, int day) {
            int i = texts.indexOf(t);
            if (i >= 0) textDay[i] = day;
            t.setTextColor(text(day, i >= 0 ? quiet[i] : 0.24f));
        }

        void release() {
            tints.remove(this);
        }
    }

    /** Registers the views under {@code root} (as they are now, at their day colours) and colours them at once. */
    Tint tint(View root) {
        Tint t = new Tint();
        t.collect(root);
        t.keepDay();
        tints.add(t);
        t.apply();
        return t;
    }

    // ---- the glass panels (the Inputs list, the settings panel) --------------------------------------

    /** A glass panel's background (glass_panel's gradient and rim) at this palette. */
    void glassPanel(View panel, float density) {
        if (liquid) {
            // liquid_glass: dense dark glass with LiquidGlass's edge band and hairline.
            LiquidGlass.Background lg;
            if (panel.getTag(R.id.look_glass) instanceof LiquidGlass.Background) {
                lg = (LiquidGlass.Background) panel.getTag(R.id.look_glass);
            } else {
                lg = new LiquidGlass.Background(density, 20 * density);
                panel.setTag(R.id.look_glass, lg);
                panel.setBackground(lg);
            }
            // Neutral grey by night (iOS's dark glass), dense enough that text behind the panel cannot be read.
            lg.glass.setBody(mix(0xF52A2A2E, 0xF7222224, night), mix(0xF5161618, 0xF7141416, night));
            lg.glass.setNight(night);
            lg.invalidateSelf();
            return;
        }
        GradientDrawable g;
        if (panel.getTag(R.id.look_glass) instanceof GradientDrawable) {
            g = (GradientDrawable) panel.getTag(R.id.look_glass);
        } else {
            g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{glassTop, glassBottom});
            g.setCornerRadius(20 * density);
            panel.setTag(R.id.look_glass, g);
            panel.setBackground(g);
        }
        g.setColors(new int[]{glassTop, glassBottom});
        g.setStroke(Math.max(1, Math.round(density)), glassRim);
    }

    /** A row of a glass panel (item_input): its focused fill, icon and texts at this palette. */
    void glassRow(View row, float density) {
        Drawable focusedGlass = null;
        if (liquid && night > 0f) {
            // liquid_glass by night: the focused row is a lighter grey glass with LiquidGlass's soft white edge light.
            LiquidGlass.Background lg = new LiquidGlass.Background(density, 13 * density);
            lg.glass.setBody(mix(0xF5FFFFFF, 0x30FFFFFF, night), mix(0xF5FFFFFF, 0x1AFFFFFF, night));
            lg.glass.setFocused(true);
            lg.glass.setNight(night);
            focusedGlass = lg;
        }
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(focusFill);
        focused.setCornerRadius(13 * density);
        if (night > 0f) focused.setStroke(Math.max(1, Math.round(density)), alpha(focusRim, night));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, focusedGlass != null ? focusedGlass : focused);
        bg.addState(new int[0], new ColorDrawable(0));
        row.setBackground(bg);
        ColorStateList main = pair(focusText, text(0xFFFFFFFF, 0.3f)), mid = pair(focusTextMid, text(0x73FFFFFF));
        View icon = row.findViewById(R.id.icon);
        if (icon instanceof ImageView) ((ImageView) icon).setImageTintList(main);
        View title = row.findViewById(R.id.title);
        if (title instanceof TextView) ((TextView) title).setTextColor(main);
        View status = row.findViewById(R.id.status);
        if (status instanceof TextView) ((TextView) status).setTextColor(mid);
    }

    /** Focused: {@code focused}; otherwise {@code rest}. */
    static ColorStateList pair(int focused, int rest) {
        return new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{focused, rest});
    }
}
