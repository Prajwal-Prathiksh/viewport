package com.viewport.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.TransitionDrawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * now_playing: the "Now playing" card. HOME is a frosted-glass card for Home's top-right corner (the blurred album
 * art tints the glass, rounded art, title, artist, a thin progress line) that the remote can focus: OK plays or
 * pauses, Left/Right skip, a long OK or Menu opens the app, Down goes back. MINI is the gallery's quiet version:
 * art, "title · artist" and a hairline, no box, glyph shadows only.
 *
 * Shown while something plays; it stays {@code lingerMs} after a pause, then fades. Arrives with a 12 px rise and a
 * fade, crossfades the art and slides the text on a track change. The only per-second work is the progress line's
 * scale; the blurred tint is made once per track by {@link NowPlaying}.
 */
final class NowPlayingCard extends FrameLayout implements NowPlaying.Listener {
    static final int HOME = 0, MINI = 1;

    interface Host {
        /** Down from the card (or the card going away while focused): focus goes back where it came from. */
        void leaveCard();
        /** Up from the card: true when handled (the gallery). */
        boolean cardUp();
        /** The card started showing or hiding. */
        void cardShown(boolean shown);
        /** OK on the card: true when the full-screen scene opened, false to play or pause here instead. */
        boolean openScene();
    }

    private static final long HOLD_MS = 550;

    private final NowPlaying source;
    private final int mode;
    private final long lingerMs;
    private final float density;
    private final ImageView tint, art;
    private final GlideText title, artist;
    private final LinearLayout text;
    private final View progressFill, progressTrack;
    private final GlassLayer glass;
    private final FrameLayout slab;
    /** HOME: the album-coloured light round the focused card; null in the other modes. */
    private Halo halo;
    private final LinearLayout row;
    /** MINI: the progress track that sits on the gallery's caption rule (null on HOME). */
    private MiniRule rule;
    private final View veil;
    private final FrameLayout bar;
    private Host host;
    private String shownKey;
    private boolean shown;
    private boolean holdFired;
    private final Runnable tick = this::tick;
    private final Runnable lingerEnd = this::refresh;
    private final Runnable holdTimer = () -> {
        holdFired = true;
        openApp();
    };

    NowPlayingCard(Context ctx, NowPlaying source, int mode, long lingerMs) {
        super(ctx);
        this.source = source;
        this.mode = mode;
        this.lingerMs = lingerMs;
        density = ctx.getResources().getDisplayMetrics().density;
        setClipChildren(false);
        setClipToPadding(false);
        setVisibility(INVISIBLE);
        setAlpha(0f);
        boolean home = mode == HOME;

        // The glass slab: blurred art tint, a dark veil for the text, then the sheen and rim, clipped to the corners.
        slab = new FrameLayout(ctx);
        float radius = dp(home ? 18 : 0);
        if (home) {
            slab.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
                }
            });
            slab.setClipToOutline(true);
        }
        tint = new ImageView(ctx);
        tint.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tint.setAlpha(0.75f);
        slab.addView(tint, match());
        veil = new View(ctx);
        veil.setBackgroundColor(0x59000000);
        slab.addView(veil, match());
        glass = new GlassLayer(ctx, radius, density);
        slab.addView(glass, match());
        if (home) {
            halo = new Halo(ctx, radius, density);
            addView(halo, match());
            addView(slab, match());
        }
        else slab.setVisibility(GONE);

        row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        int pad = dp(home ? 12 : 0);
        row.setPadding(pad, pad, dp(home ? 18 : 0), pad);
        art = new ImageView(ctx);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        float artRadius = dp(home ? 10 : 6);
        art.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                // At most 12% of the side: a small cover keeps its corners (and its lettering).
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Math.min(artRadius, v.getWidth() * 0.12f));
            }
        });
        art.setClipToOutline(true);
        art.setBackgroundColor(0x26FFFFFF);
        int artSize = dp(home ? 56 : 46);
        row.addView(art, new LinearLayout.LayoutParams(artSize, artSize));

        text = new LinearLayout(ctx);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setClipChildren(false);
        text.setClipToPadding(false);
        // Sizes are placeholders: fitToArt() sizes both lines to the art's height once the card is placed.
        title = label(ctx, R.string.font_regular, home ? 14 : 15, 0xF2FFFFFF);
        artist = label(ctx, R.string.font_light, home ? 11.5f : 12, 0xA6FFFFFF);
        text.addView(title, wrap());
        LinearLayout.LayoutParams alp = wrap();
        alp.topMargin = dp(home ? 3 : 2);
        text.addView(artist, alp);
        bar = new FrameLayout(ctx);
        progressTrack = new View(ctx);
        progressTrack.setBackgroundColor(home ? 0x33FFFFFF : 0x40FFFFFF);
        bar.addView(progressTrack, match());
        progressFill = new View(ctx);
        progressFill.setBackgroundColor(home ? 0xD9FFFFFF : 0xB3FFFFFF);
        progressFill.setPivotX(0f);
        progressFill.setScaleX(0f);
        bar.addView(progressFill, match());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(home ? 150 : 170),
                Math.max(1, Math.round(density * (home ? 1f : 0.5f))));
        blp.topMargin = dp(home ? 9 : 7);
        text.addView(bar, blp);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMarginStart(dp(home ? 14 : 12));
        row.addView(text, tlp);
        if (home) {
            rule = null;
            addView(row, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            // MINI is laid out on the gallery's rule (alignToRule): the track on top, art and two text lines under it.
            row.removeAllViews();
            bar.setVisibility(GONE);
            rule = new MiniRule(ctx, density);
            addView(rule, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rule.heightPx()));
            addView(art, new LayoutParams(artSize, artSize));
            addView(text, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        if (home) {
            setFocusable(false);
            setOnKeyListener(this::onKey);
            setOnFocusChangeListener((v, f) -> {
                glass.setFocused(f);
                if (halo != null && !bare) halo.animate().alpha(f ? 1f : 0f).setDuration(f ? 260 : 180).setInterpolator(Fx.ARRIVE).start();
                // Bare: no glass to light up, so the art takes a thin bright rim.
                if (bare && android.os.Build.VERSION.SDK_INT >= 23) art.setForeground(f ? focusRim() : null);
                animate().scaleX(f ? 1.04f : 1f).scaleY(f ? 1.04f : 1f).setDuration(160).setInterpolator(Fx.ARRIVE).start();
                if (!f) refresh();   // a pause while it was focused starts its linger now
            });
        } else {
            art.setElevation(0f);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
    }

    private android.graphics.drawable.GradientDrawable focusRim() {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setCornerRadius(dp(10));
        d.setStroke(Math.max(2, dp(1.5f)), 0xCCFFFFFF);
        return d;
    }

    /** The content row sets the size; the glass slab behind it is made exactly that big (a plain View would fill). */
    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        if (mode == MINI) {
            super.onMeasure(widthSpec, heightSpec);
            return;
        }
        View content = row;
        measureChild(content, widthSpec, heightSpec);
        int w = content.getMeasuredWidth(), h = content.getMeasuredHeight();
        // now_playing_rule_top: the art sets the height (the text column's shadow room hangs below it, unboxed).
        if (ruleTop && art.getLayoutParams().height > 0) h = row.getPaddingTop() + art.getLayoutParams().height + row.getPaddingBottom();
        if (slab.getParent() == this) {
            slab.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            if (halo != null) halo.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(resolveSize(w, widthSpec), resolveSize(h, heightSpec));
    }

    /**
     * HOME, now_playing_rule_top: the earlier card (the art down its whole left side) with its text column reordered
     * to the gallery card's: the progress rule with its dot on top, then the title and the artist.
     */
    void useRuleOnTop() {
        if (mode != HOME || ruleTop) return;
        ruleTop = true;
        bar.setVisibility(GONE);
        rule = new MiniRule(getContext(), density);
        text.addView(rule, 0, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rule.heightPx()));
        alignedKey = 0;
    }

    private boolean ruleTop;

    /** now_playing_rule_top: from the rule's line to the art's top. */
    static final float RULE_GAP_DP = 4f;
    /** HOME's widest line (GlideText's max width): with the rule on top, the text column is always this wide. */
    static final float TEXT_DP = 170f;

    /** MINI: the vertical offset of the track's top inside the card (it straddles its own thin line). */
    int ruleOffsetPx() {
        return rule == null ? 0 : rule.lineTopPx();
    }

    /**
     * MINI, placed by GalleryView: every value is in card coordinates (0 = the card's top). The art's top meets the
     * caption title's cap height. The text block runs from there to the one-liner's baseline ({@link #fitToArt}): the
     * song's caps start at the art's top and the artist sits on the caption's last baseline. The art is
     * {@link #ART_OVER_TEXT} times that block, top-aligned with it. {@code titleBaseline} (the caption's) is not used.
     */
    void alignToRule(int artTop, int titleBaseline, int artistBaseline) {
        if (mode != MINI) return;
        int block = Math.max(dp(22), artistBaseline - artTop);
        int artSize = Math.round(block * ART_OVER_TEXT);
        titleBaseline = artTop + fitToArt(block);
        LayoutParams alp = (LayoutParams) art.getLayoutParams();
        alp.width = artSize;
        alp.height = artSize;
        alp.topMargin = artTop;
        art.setLayoutParams(alp);
        Paint.FontMetricsInt tf = title.paint().getFontMetricsInt(), af = artist.paint().getFontMetricsInt();
        int pad = title.pad();   // the lines carry room for their glyph shadow on every side
        LayoutParams tlp = (LayoutParams) text.getLayoutParams();
        tlp.topMargin = titleBaseline + tf.ascent - pad;
        tlp.setMarginStart(artSize + dp(14) - pad);
        tlp.setMarginEnd(-pad);
        text.setLayoutParams(tlp);
        LinearLayout.LayoutParams ap = (LinearLayout.LayoutParams) artist.getLayoutParams();
        ap.topMargin = (artistBaseline + af.ascent) - (titleBaseline + tf.descent) - 2 * pad;
        artist.setLayoutParams(ap);
    }

    private int bandInset, alignedKey;

    /** MINI's frosted plate behind the art and the two lines. */
    private final MiniPlate plate = new MiniPlate();
    private final RectF plateRect = new RectF();
    private float plateAlpha = 1f;

    /** MINI: the plate's alpha; GalleryMorph fades it with the words while the art lands on Home's card. */
    void setPlateAlpha(float a) {
        if (a == plateAlpha) return;
        plateAlpha = a;
        invalidate();
    }

    @Override
    protected void dispatchDraw(Canvas c) {
        if (mode == MINI && plate.has() && art.getWidth() > 0) {
            float tw = 0;
            for (GlideText g : new GlideText[]{title, artist}) {
                if (g.getVisibility() == VISIBLE) tw = Math.max(tw, Math.min(g.textWidth(), g.getWidth() - 2f * g.pad()));
            }
            float padX = dp(16), padY = dp(12);
            float textLeft = text.getLeft() + title.pad();
            plateRect.set(art.getLeft() - padX, art.getTop() - padY,
                    Math.max(art.getRight(), textLeft + tw) + padX, art.getBottom() + padY);
            plate.draw(c, plateRect, dp(16), plateAlpha);
        }
        super.dispatchDraw(c);
    }
    private boolean bare;

    /** HOME: how far the glass reaches above the band (0 for the bare style). */
    int bandInsetPx() {
        return bandInset;
    }

    /**
     * HOME, placed by TopBand on the top bar's band (the clock's cap height to its baseline, {@code band} px tall):
     * the song's caps start at the band's top (with the date's caps) and the artist sits on its bottom (the clock's
     * and the weather's baseline), sized by {@link #fitToArt}; the progress line hangs just under it. The art starts
     * at the band's top too and ends with the progress line, so it is as tall as the whole column. {@code titleBase}
     * (the date's baseline) is not used.
     * {@code bare}: no glass, art and text only, like the gallery's card (now_playing_style "bare").
     */
    void alignToBand(int band, int titleBase, boolean bare) {
        if (mode != HOME || band <= 0) return;
        titleBase = fitToArt(band);
        int key = band * 31 * 31 + titleBase * 31 + (bare ? 1 : 0);
        if (key == alignedKey) return;
        alignedKey = key;
        this.bare = bare;
        int inset = bare ? 0 : dp(12), gap = dp(8), pad = title.pad();
        bandInset = inset;
        slab.setVisibility(bare ? GONE : VISIBLE);
        row.setGravity(Gravity.TOP);
        // The art spans the whole column: the song's caps down to the progress line's bottom edge (owner).
        int artSide = band + gap + bar.getLayoutParams().height;
        // Rule-top: from the rule's line to the title's caps, the same gap as from the title's baseline to the artist's
        // caps (owner: the three even, not the rule crowding the title). Never less than RULE_GAP_DP.
        int lead = band - titleBase - Math.round(capRatio(artist) * artist.paint().getTextSize());
        int ruleBlock = ruleTop ? rule.heightPx() - rule.lineTopPx()
                + Math.max(dp(RULE_GAP_DP), lead - (rule.heightPx() - rule.lineTopPx() - rule.lineHeightPx())) : 0;
        if (ruleTop) {
            // The two lines on the clock block's band (the title with the date, the artist on the clock's baseline),
            // the art centred on that band and overhanging it by the rule's room at the top and the same at the bottom,
            // the rule's line on the art's top edge, and even glass around: the box is centred on the clock block.
            int edge = bare ? 0 : dp(8);
            row.setPadding(edge, edge, bare ? 0 : dp(16), edge);
            bandInset = edge + ruleBlock;
            artSide = band + 2 * ruleBlock;
        } else {
            row.setPadding(inset, inset, bare ? 0 : dp(16), bare ? 0 : dp(11));
        }
        LinearLayout.LayoutParams alp = (LinearLayout.LayoutParams) art.getLayoutParams();
        alp.width = artSide;
        alp.height = artSide;
        art.setLayoutParams(alp);
        Paint.FontMetricsInt tf = title.paint().getFontMetricsInt(), af = artist.paint().getFontMetricsInt();
        LinearLayout.LayoutParams tlp = (LinearLayout.LayoutParams) text.getLayoutParams();
        tlp.topMargin = ruleTop ? 0 : titleBase + tf.ascent - pad;
        tlp.setMarginStart(dp(14) - pad);
        // A fixed column (the titles' widest, which glide past it), so the card never changes width with the song.
        tlp.width = ruleTop ? dp(TEXT_DP) + 2 * pad : ViewGroup.LayoutParams.WRAP_CONTENT;
        text.setLayoutParams(tlp);
        if (ruleTop) {
            // The rule's line on the art's top edge; the title's caps a gap under it.
            LinearLayout.LayoutParams rp = (LinearLayout.LayoutParams) rule.getLayoutParams();
            rp.topMargin = -rule.lineTopPx();
            rp.setMarginStart(pad);
            rp.setMarginEnd(pad);
            rule.setLayoutParams(rp);
            LinearLayout.LayoutParams ttl = (LinearLayout.LayoutParams) title.getLayoutParams();
            ttl.topMargin = ruleBlock - (rule.heightPx() - rule.lineTopPx()) + titleBase + tf.ascent - pad;   // caps at ruleBlock
            title.setLayoutParams(ttl);
        }
        LinearLayout.LayoutParams ap = (LinearLayout.LayoutParams) artist.getLayoutParams();
        ap.topMargin = (band + af.ascent) - (titleBase + tf.descent) - 2 * pad;
        artist.setLayoutParams(ap);
        LinearLayout.LayoutParams bp = (LinearLayout.LayoutParams) bar.getLayoutParams();
        bp.topMargin = gap - af.descent - pad;
        bp.setMarginStart(pad);
        bar.setLayoutParams(bp);
        for (GlideText g : new GlideText[]{title, artist}) {
            for (TextView t : new TextView[]{g.rest, g.full}) {
                if (bare) t.setShadowLayer(6 * density, 0, density, 0x8C000000);
                else t.setShadowLayer(0, 0, 0, 0);
            }
        }
        requestLayout();
    }

    /** The artist's size against the title's, and the gap from the title's baseline to the artist's caps (title ems). */
    static final float ARTIST_SCALE = 0.74f, LEADING_EM = 0.46f;
    /** now_playing_rule_top: a closer title and artist, so the rule's gap can match it without a taller box. */
    static final float LEADING_RULE_TOP_EM = 0.34f;
    /** Taken off the filling sizes (owner, on the TV: "a little too big", 1 to 2 points each), in sp. */
    static final float TITLE_TRIM_SP = 2f, ARTIST_TRIM_SP = 1.5f;
    /** MINI: the art against the text block, both from the same top (an equal height reads as a smaller cover). */
    static final float ART_OVER_TEXT = 1.25f;
    private final Rect capBounds = new Rect();

    private float capRatio(GlideText g) {
        Paint p = g.paint();
        p.getTextBounds("H", 0, 1, capBounds);
        return -capBounds.top / Math.max(1f, p.getTextSize());
    }

    /**
     * Sizes the two lines for a block {@code h} px tall, from the title's cap height to the artist's baseline: the
     * size that fills it exactly ({@link #LEADING_EM} between the lines, the artist a step smaller), less the trims,
     * so the leading opens a little. The caller keeps the caps at the top and the artist's baseline at the bottom.
     * Returns the title's baseline, in px under the block's top.
     */
    private int fitToArt(int h) {
        float sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, getResources().getDisplayMetrics());
        float fill = h / (capRatio(title) + (ruleTop ? LEADING_RULE_TOP_EM : LEADING_EM) + ARTIST_SCALE * capRatio(artist));
        float t = Math.max(8 * sp, fill - TITLE_TRIM_SP * sp), a = Math.max(7 * sp, fill * ARTIST_SCALE - ARTIST_TRIM_SP * sp);
        for (TextView v : new TextView[]{title.rest, title.full}) v.setTextSize(TypedValue.COMPLEX_UNIT_PX, t);
        for (TextView v : new TextView[]{artist.rest, artist.full}) v.setTextSize(TypedValue.COMPLEX_UNIT_PX, a);
        return Math.round(capRatio(title) * title.paint().getTextSize());
    }

    // ---- for GalleryMorph ----

    private boolean instantNext;

    /** The next appearance (within a second) is at once, no rise and fade: the morph moves it in. */
    void appearInstantly() {
        instantNext = true;
        postDelayed(() -> instantNext = false, 1000);
    }

    ImageView artView() {
        return art;
    }

    /** HOME: the glass behind the content. */
    /** MINI, gallery_legibility: the lines' shadow from its usual depth (0) to the deepest (1, a bright picture). */
    void setShadowDepth(float d) {
        if (mode != MINI) return;
        int alpha = Math.round(0x8C + (0xD9 - 0x8C) * Math.max(0f, Math.min(1f, d)));
        for (GlideText g : new GlideText[]{title, artist}) {
            for (TextView t : new TextView[]{g.rest, g.full}) t.setShadowLayer((8 + 4 * d) * density, 0, density, alpha << 24);
        }
    }

    /** The title, artist and progress column (the morph fades it while the art travels). */
    View textView() {
        return text;
    }

    View slabView() {
        return slab;
    }

    /** MINI: the progress track on the rule (null on HOME). */
    View ruleView() {
        return rule;
    }

    void setHost(Host host) {
        this.host = host;
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    private static LayoutParams match() {
        return new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /** liquid_glass: the slab's LiquidGlass (null without it), and a redraw after it changed. */
    LiquidGlass liquidGlass() {
        return glass.liquid;
    }

    void invalidateGlass() {
        glass.invalidate();
    }

    /** The view the card's glass draws in (liquid_glass_refraction maps it onto the picture behind). */
    View glassView() {
        return glass;
    }

    /** The glass's corner radius in pixels, before the focus scale. */
    float glassRadius() {
        return glass.radius;
    }

    void useLiquidGlass() {
        glass.liquid = new LiquidGlass(density);
        glass.setLayerType(LAYER_TYPE_HARDWARE, null);   // drawn once, then a quad per frame, not a dozen strokes
        glass.liquid.setNight(glass.night);
        glass.mapWash();
        glass.invalidate();
    }

    void setLook(Look look) {
        veil.setBackgroundColor(Look.mix(0x59000000, 0x8C0B0806, look.night));
        glass.setLook(look);
        if (rule != null) rule.setLook(look);
    }

    private GlideText label(Context ctx, int font, float sp, int color) {
        GlideText g = new GlideText(ctx, dp(mode == MINI ? 10 : 6));
        if (mode == HOME) g.setMaxWidth(dp(TEXT_DP));
        Typeface face = null;
        try {
            face = UiFont.get(ctx, font);
        } catch (Exception ignored) {
            // system font
        }
        for (TextView t : new TextView[]{g.rest, g.full}) {
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
            t.setTextColor(color);
            if (mode == MINI) t.setShadowLayer(8 * density, 0, density, 0x8C000000);
            if (face != null) t.setTypeface(face);
        }
        return g;
    }

    // ---- hold, then glide (long text) ----

    /** Rest before a glide, and the quiet time after anything else moved (tuned on the TV). */
    static final long GLIDE_REST_MS = 8000, CYCLE_REST_MS = 20_000, QUIET_MS = 2000;
    private boolean glideAllowed = true;
    /** uptimeMillis before which no glide starts (an image crossfade, a caption fade, the card arriving). */
    private long quietUntil;
    /** Which line goes next: the title, then the artist on the following cycle. */
    private int glideNext;
    private final Runnable glideStart = this::startGlide;

    /** Calm motion (reduced_motion, gallery_calm_motion): the ellipsis only, nothing scrolls. */
    void setGlideAllowed(boolean allowed) {
        glideAllowed = allowed;
        if (!allowed) stopGlides();
    }

    /** Something else is moving: no glide starts for {@code ms} plus the quiet time. */
    void quiet(long ms) {
        quietUntil = Math.max(quietUntil, SystemClock.uptimeMillis() + ms + QUIET_MS);
    }

    /** The gallery is closing: whatever glides freezes where it is, and nothing new starts. */
    void freezeGlides() {
        removeCallbacks(glideStart);
        title.freeze();
        artist.freeze();
    }

    private void stopGlides() {
        removeCallbacks(glideStart);
        title.stop();
        artist.stop();
    }

    private void scheduleGlide(long delayMs) {
        removeCallbacks(glideStart);
        if (glideAllowed && shown && isAttachedToWindow()) postDelayed(glideStart, delayMs);
    }

    /** One line at a time: the next one that does not fit (title first), never both together. */
    private void startGlide() {
        if (!glideAllowed || !shown) return;
        long wait = quietUntil - SystemClock.uptimeMillis();
        if (wait > 0) {
            postDelayed(glideStart, wait);
            return;
        }
        GlideText[] lines = {title, artist};
        for (int k = 0; k < lines.length; k++) {
            int i = (glideNext + k) % lines.length;
            if (lines[i].overflows()) {
                glideNext = (i + 1) % lines.length;
                // The title, then (8 s later) the artist; after a full round a longer rest, so it is mostly still.
                boolean roundDone = glideNext == 0 || !lines[glideNext].overflows();
                lines[i].glide(() -> scheduleGlide(roundDone ? CYCLE_REST_MS : GLIDE_REST_MS));
                return;
            }
        }
        // Everything fits: nothing moves until the text changes.
    }

    // ---- state ----

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        source.addListener(this);
        refresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        source.removeListener(this);
        removeCallbacks(tick);
        removeCallbacks(glideStart);
        removeCallbacks(lingerEnd);
        removeCallbacks(holdTimer);
        super.onDetachedFromWindow();
    }

    @Override
    public void onMediaChanged() {
        refresh();
    }

    boolean isCardShown() {
        return shown;
    }

    /** Whether the card should be on screen now, and when that changes next (the linger after a pause). */
    private void refresh() {
        removeCallbacks(lingerEnd);
        NowPlaying.Track t = source.track();
        boolean want = false;
        if (t != null) {
            if (source.playing()) {
                want = true;
            } else {
                // A pause from the card itself (OK) still leaves the linger to press OK again.
                long since = Math.max(source.pausedAt(), lastKeyAt);
                long left = lingerMs - (SystemClock.elapsedRealtime() - since);
                if (left > 0) {
                    want = true;
                    postDelayed(lingerEnd, left + 50);
                }
            }
        }
        if (want) bind(t);
        if (want != shown) {
            if (want) appear();
            else disappear();
            if (host != null) host.cardShown(shown);
        }
        removeCallbacks(tick);
        if (shown) tick();
    }

    private void bind(NowPlaying.Track t) {
        boolean changed = shownKey != null && !shownKey.equals(t.key) && shown;
        boolean newArt = !t.key.equals(shownKey) || art.getTag() != t.art;
        if (changed) {
            slideText(t);
        } else {
            boolean same = t.title.equals(title.rest.getText().toString()) && t.artist.equals(artist.rest.getText().toString());
            title.setText(t.title);
            artist.setText(t.artist);
            artist.setVisibility(t.artist.isEmpty() ? GONE : VISIBLE);
            if (!same) {
                glideNext = 0;
                scheduleGlide(GLIDE_REST_MS);
            }
        }
        if (newArt) {
            setImage(art, t.art, shown);
            if (mode == HOME) {
                setImage(tint, t.tint, shown);
                glass.setWashArt(t.tint);
                if (halo != null) halo.setArt(t.tint);
            } else {
                plate.setArt(t.tint);
                invalidate();
            }
            art.setTag(t.art);
        }
        shownKey = t.key;
        setContentDescription(t.title + (t.artist.isEmpty() ? "" : ", " + t.artist));
    }

    private void slideText(NowPlaying.Track t) {
        float d = dp(6);
        text.animate().cancel();
        stopGlides();
        text.animate().alpha(0f).translationY(-d).setDuration(180).setInterpolator(Fx.LEAVE).withEndAction(() -> {
            title.setText(t.title);
            artist.setText(t.artist);
            artist.setVisibility(t.artist.isEmpty() ? GONE : VISIBLE);
            text.setTranslationY(d);
            text.animate().alpha(1f).translationY(0f).setDuration(420).setInterpolator(Fx.ARRIVE).start();
            glideNext = 0;
            quiet(420);
            scheduleGlide(GLIDE_REST_MS);
        }).start();
    }

    private static void setImage(ImageView v, Bitmap b, boolean fade) {
        Drawable next = b == null ? new ColorDrawable(0) : new BitmapDrawable(v.getResources(), b);
        Drawable prev = v.getDrawable();
        if (prev instanceof TransitionDrawable) prev = ((TransitionDrawable) prev).getDrawable(1);
        if (!fade || prev == null) {
            v.setImageDrawable(next);
            return;
        }
        TransitionDrawable td = new TransitionDrawable(new Drawable[]{prev, next});
        td.setCrossFadeEnabled(true);
        v.setImageDrawable(td);
        td.startTransition(500);
    }

    private void appear() {
        shown = true;
        setVisibility(VISIBLE);
        if (mode == HOME) setFocusable(true);
        animate().cancel();
        setTranslationY(dp(12));
        quiet(600);
        scheduleGlide(GLIDE_REST_MS);
        if (instantNext) {   // the gallery's morph brings it in from Home's card instead
            instantNext = false;
            setTranslationY(0f);
            setAlpha(1f);
            return;
        }
        animate().alpha(1f).translationY(0f).setDuration(600).setInterpolator(Fx.ARRIVE).withEndAction(null).start();
    }

    private void disappear() {
        shown = false;
        stopGlides();
        if (mode == HOME) {
            boolean had = isFocused();
            setFocusable(false);
            if (had && host != null) host.leaveCard();
        }
        animate().cancel();
        animate().alpha(0f).translationY(dp(6)).setDuration(600).setInterpolator(Fx.LEAVE)
                .withEndAction(() -> {
                    if (!shown) setVisibility(INVISIBLE);
                }).start();
    }

    private void tick() {
        float p = source.progress();
        progressTrack.setVisibility(p < 0 ? INVISIBLE : VISIBLE);
        progressFill.setVisibility(p < 0 ? INVISIBLE : VISIBLE);
        if (p >= 0) progressFill.setScaleX(p);
        if (rule != null) rule.setProgress(p);
        if (shown && source.playing()) postDelayed(tick, 1000);
    }

    // ---- keys (HOME) ----

    /** elapsedRealtime of the last key on the card: the linger after a pause counts from it too. */
    private long lastKeyAt;

    private boolean onKey(View v, int code, KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        lastKeyAt = SystemClock.elapsedRealtime();
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (down) {
                    if (e.getRepeatCount() == 0) {
                        holdFired = false;
                        removeCallbacks(holdTimer);
                        postDelayed(holdTimer, HOLD_MS);
                        setPressed(true);
                    }
                } else {
                    removeCallbacks(holdTimer);
                    setPressed(false);
                    if (!holdFired && (host == null || !host.openScene())) {
                        source.playPause();
                        pulse();
                    }
                    holdFired = false;
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (!down && e.getRepeatCount() == 0) openApp();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down && e.getRepeatCount() == 0) {
                    boolean nextTrack = code == KeyEvent.KEYCODE_DPAD_RIGHT;
                    if (nextTrack) source.next();
                    else source.previous();
                    nudge(nextTrack ? 1 : -1);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (down && host != null) host.leaveCard();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (down && e.getRepeatCount() == 0 && host != null) host.cardUp();
                return true;
            default:
                return false;
        }
    }

    private void openApp() {
        removeCallbacks(holdTimer);
        source.openApp(getContext());
    }

    /** A small press on OK: the art dips and comes back. */
    private void pulse() {
        art.animate().cancel();
        art.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).setInterpolator(Fx.LEAVE)
                .withEndAction(() -> art.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(Fx.ARRIVE).start())
                .start();
    }

    /** Left/Right: the art leans the way of the skip and settles. */
    private void nudge(int dir) {
        art.animate().cancel();
        art.animate().translationX(dir * dp(5)).setDuration(110).setInterpolator(Fx.LEAVE)
                .withEndAction(() -> art.animate().translationX(0f).setDuration(320).setInterpolator(Fx.ARRIVE).start())
                .start();
    }

    /**
     * MINI's progress: a very dim full-width track, a brighter filled part and a tiny playhead, 2 px thick (the
     * caption's decorative rule beside it is 1 px, dimmer and fixed), so the two read as different things.
     */
    private static final class MiniRule extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final int line, dot;
        private float progress = -1f;

        MiniRule(Context ctx, float density) {
            super(ctx);
            line = Math.max(2, Math.round(density));
            dot = Math.max(3, Math.round(1.6f * density));
            track.setColor(0x2EFFFFFF);
            fill.setColor(0xE6FFFFFF);
            fill.setShadowLayer(3 * density, 0, 0, 0x59000000);
        }

        int heightPx() {
            return 2 * dot;
        }

        void setLook(Look look) {
            track.setColor(look.text(0x2EFFFFFF, 0.5f));
            fill.setColor(look.text(0xE6FFFFFF, 0.3f));
            fill.setShadowLayer(3 * getResources().getDisplayMetrics().density, 0, 0, Look.alpha(0x59000000, look.shadow));
            invalidate();
        }

        int lineHeightPx() {
            return line;
        }

        /** Where the line's top edge is inside the view. */
        int lineTopPx() {
            return dot - line / 2;
        }

        void setProgress(float p) {
            if (p == progress) return;
            progress = p;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float top = lineTopPx(), w = getWidth();
            c.drawRect(0, top, w, top + line, track);
            if (progress < 0) return;
            float x = w * progress;
            c.drawRect(0, top, x, top + line, fill);
            c.drawCircle(Math.max(dot, Math.min(w - dot, x)), dot, dot, fill);
        }
    }

    /**
     * MINI's plate: the album's blurred art seen through frosted glass under a dark veil, a sheen along the top and a
     * thin rim, so the small card reads over any picture. Drawn by the card itself (no view, no layer); the shader is
     * rebuilt only when the art or the plate's size changes.
     */
    private static final class MiniPlate {
        private final Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint veil = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Matrix m = new android.graphics.Matrix();
        private android.graphics.BitmapShader shader;
        private Bitmap art;
        private float mappedW, mappedH, sheenH;

        MiniPlate() {
            veil.setColor(0x52000000);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(1.5f);
        }

        boolean has() {
            return shader != null;
        }

        void setArt(Bitmap b) {
            if (b == art) return;
            art = b;
            shader = b == null ? null : new android.graphics.BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            // A small blurred copy stretched over the plate bands without filtering.
            if (shader != null && android.os.Build.VERSION.SDK_INT >= 33) shader.setFilterMode(android.graphics.BitmapShader.FILTER_MODE_LINEAR);
            wash.setShader(shader);
            mappedW = mappedH = 0;
        }

        void draw(Canvas c, RectF r, float radius, float alpha) {
            if (alpha <= 0.01f) return;
            if (r.width() != mappedW || r.height() != mappedH) {
                mappedW = r.width();
                mappedH = r.height();
                float k = Math.max(mappedW / art.getWidth(), mappedH / art.getHeight());
                m.setScale(k, k);
                m.postTranslate((mappedW - art.getWidth() * k) / 2f, (mappedH - art.getHeight() * k) / 2f);
                shader.setLocalMatrix(m);
            }
            if (sheenH != r.height()) {
                sheenH = r.height();
                sheen.setShader(new LinearGradient(0, 0, 0, sheenH * 0.5f, 0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                rim.setShader(new LinearGradient(0, 0, 0, sheenH, 0x73FFFFFF, 0x1AFFFFFF, Shader.TileMode.CLAMP));
            }
            int a = Math.round(255 * alpha);
            c.save();
            c.translate(r.left, r.top);
            float w = r.width(), h = r.height();
            wash.setAlpha(Math.round(a * 0.7f));
            veil.setAlpha(Math.round(0x52 * alpha));
            sheen.setAlpha(a);
            rim.setAlpha(a);
            c.drawRoundRect(0, 0, w, h, radius, radius, wash);
            c.drawRoundRect(0, 0, w, h, radius, radius, veil);
            c.drawRoundRect(0, 0, w, h, radius, radius, sheen);
            c.drawRoundRect(0.75f, 0.75f, w - 0.75f, h - 0.75f, radius, radius, rim);
            c.restore();
        }
    }

    /** The glass over the tint: GlassView's sheen and rim, the rim brighter while focused. */
    private static final class GlassLayer extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint specular = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final RectF rect = new RectF();
        private final float radius, density;
        private boolean focused;
        private float night;
        private final Paint smoke = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        LiquidGlass liquid;

        void setLook(Look look) {
            night = look.night;
            if (liquid != null) liquid.setNight(night);
            fill.setAlpha(Math.round(255 * (1f - 0.65f * night)));
            specular.setAlpha(Math.round(255 * (1f - 0.75f * night)));
            smoke.setColor(look.smoke);
            setFocused(focused);
        }

        GlassLayer(Context ctx, float radius, float density) {
            super(ctx);
            this.radius = radius;
            this.density = density;
            rim.setStyle(Paint.Style.STROKE);
            setFocused(false);
        }

        void setFocused(boolean f) {
            if (f && !focused && liquid != null && liquid.refracting()) liquid.sweep(this);
            focused = f;
            if (liquid != null) liquid.setFocused(f);
            rim.setStrokeWidth((f ? 1.5f : 1f) * density);
            rim.setColor(Look.mix(f ? 0xCCFFFFFF : 0x40FFFFFF, f ? 0x8CFFB878 : 0x1AFFB070, night));
            invalidate();
        }

        /** The album's blurred art; the refracting glass shows it through its body (the tint view is hidden under it). */
        private Bitmap washArt;

        void setWashArt(Bitmap b) {
            washArt = b;
            mapWash();
            invalidate();
        }

        /** Centre-crops the art onto this view, as the tint view's CENTER_CROP does. */
        void mapWash() {
            if (liquid == null) return;
            int w = getWidth(), h = getHeight();
            if (washArt == null || w == 0 || h == 0) {
                liquid.setWash(null, 0f);
                return;
            }
            android.graphics.BitmapShader sh = new android.graphics.BitmapShader(washArt, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            int bw = washArt.getWidth(), bh = washArt.getHeight();
            float k = Math.max(w / (float) bw, h / (float) bh);
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(k, k);
            m.postTranslate((w - bw * k) / 2f, (h - bh * k) / 2f);
            sh.setLocalMatrix(m);
            // The art is a small blurred copy stretched over the wide card: read without filtering, its pixels show as
            // bands across the glass.
            if (android.os.Build.VERSION.SDK_INT >= 33) sh.setFilterMode(android.graphics.BitmapShader.FILTER_MODE_LINEAR);
            liquid.setWash(sh, 0.62f);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            mapWash();
            int fa = fill.getAlpha(), sa = specular.getAlpha();
            fill.setShader(new LinearGradient(0, 0, 0, h, 0x2EFFFFFF, 0x0DFFFFFF, Shader.TileMode.CLAMP));
            specular.setShader(new LinearGradient(0, 0, 0, h * 0.45f, 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            fill.setAlpha(fa);
            specular.setAlpha(sa);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (liquid != null) {
                rect.set(0, 0, getWidth(), getHeight());
                if (liquid.refracting()) {
                    // The refracting glass is opaque (it holds the picture behind it), so the smoke goes over it.
                    liquid.draw(c, rect, radius);
                    if ((smoke.getColor() >>> 24) != 0) c.drawRoundRect(rect, radius, radius, smoke);
                    if (focused) c.drawColor(0x0FFFFFFF);
                    return;
                }
                if ((smoke.getColor() >>> 24) != 0) c.drawRoundRect(rect, radius, radius, smoke);
                if (focused) c.drawColor(0x0FFFFFFF);   // neutral, as the rest of the liquid glass
                liquid.draw(c, rect, radius);
                return;
            }
            float in = rim.getStrokeWidth() / 2f;
            rect.set(in, in, getWidth() - in, getHeight() - in);
            c.drawRoundRect(rect, radius, radius, fill);
            if ((smoke.getColor() >>> 24) != 0) c.drawRoundRect(rect, radius, radius, smoke);
            c.save();
            c.clipRect(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.45f);
            c.drawRoundRect(rect, radius, radius, specular);
            c.restore();
            if (focused) {
                // A faint lift of the whole slab, as the focused glass elsewhere reads brighter.
                c.drawColor(night > 0f ? Look.mix(0x14FFFFFF, 0x0CFFD9A8, night) : 0x14FFFFFF);
            }
            c.drawRoundRect(rect, radius, radius, rim);
        }
    }

    /**
     * The focused card's light: a soft glow of the album's colour spilling a little past the card's edges, as a lit
     * glass object casts its colour round it. It fades with the focus (the card sets its alpha); the blur is drawn by
     * Skia's mask filter, which caches the rounded rect's mask, so a fade costs no blur per frame.
     */
    private static final class Halo extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final RectF r = new RectF();
        private final float radius, density;

        Halo(Context ctx, float radius, float density) {
            super(ctx);
            this.radius = radius;
            this.density = density;
            setAlpha(0f);
            paint.setMaskFilter(new android.graphics.BlurMaskFilter(20f * density, android.graphics.BlurMaskFilter.Blur.NORMAL));
            paint.setColor(0x00000000);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        /** The glow takes the art's average hue at full brightness, softened towards white; none without art. */
        void setArt(Bitmap b) {
            int c = average(b);
            if (c == 0) {
                paint.setColor(0);
            } else {
                int red = (c >> 16) & 255, g = (c >> 8) & 255, bl = c & 255;
                int max = Math.max(1, Math.max(red, Math.max(g, bl)));
                int hue = 0xFF000000 | (red * 255 / max) << 16 | (g * 255 / max) << 8 | (bl * 255 / max);
                paint.setColor(0x80000000 | (Look.mix(hue, 0xFFFFFFFF, 0.3f) & 0xFFFFFF));
            }
            invalidate();
        }

        /** Main thread; a hardware bitmap is copied first, since only a software one can be scaled down here. */
        private static int average(Bitmap b) {
            if (b == null) return 0;
            try {
                Bitmap src = b;
                if (b.getConfig() == Bitmap.Config.HARDWARE) src = b.copy(Bitmap.Config.ARGB_8888, false);
                Bitmap one = Bitmap.createScaledBitmap(src, 1, 1, true);
                return one.getPixel(0, 0) | 0xFF000000;
            } catch (RuntimeException e) {
                return 0;
            }
        }

        /**
         * One draw, so the fade's alpha can go straight onto it. With overlapping rendering Android would draw a
         * fading view into a layer of its own bounds, and the glow past the card would be cut to a hard rectangle.
         */
        @Override
        public boolean hasOverlappingRendering() {
            return false;
        }

        @Override
        protected void onDraw(Canvas c) {
            if ((paint.getColor() >>> 24) == 0) return;
            float in = 6f * density;   // the glow starts inside the edge, so only its soft part shows past the glass
            r.set(in, in + 3f * density, getWidth() - in, getHeight() - in + 3f * density);
            c.drawRoundRect(r, radius, radius, paint);
        }
    }
}
