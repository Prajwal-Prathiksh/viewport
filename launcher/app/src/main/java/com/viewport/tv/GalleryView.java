package com.viewport.tv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.Locale;
import java.util.Random;

/**
 * The gallery's full-screen layer (GalleryMode drives it): picture slides that crossfade, a caption in the lower
 * left (an optional kicker line, a hairline that draws, the title, then a one-line description; an empty meta
 * leaves no kicker row, and the hairline stays on the rule either way) and a small thin clock. Never focusable;
 * nothing personal on it (no network or device names).
 */
final class GalleryView extends FrameLayout {
    /** One picture: optional blurred backdrop (letterboxed pictures) under the picture itself. */
    static final class Slide {
        final FrameLayout frame;
        final ImageView image;
        final Bitmap bitmap;
        /** The bitmap is the gallery's to recycle; false once Home took it as its wallpaper (or it was Home's). */
        boolean owned;
        final String name;
        final java.io.File file;
        final boolean letterbox;
        ValueAnimator kenBurns;

        Slide(FrameLayout frame, ImageView image, GalleryImages.Picture p, boolean owned) {
            this.frame = frame;
            this.image = image;
            this.bitmap = p.bitmap;
            this.owned = owned;
            this.name = p.name;
            this.file = p.file;
            this.letterbox = p.letterbox;
        }
    }

    private final float density;
    private final FrameLayout slides;
    /** Everything but the clock and the Now playing card: those two morph from Home's instead of fading in. */
    private final FrameLayout backdrop;
    /** The Now playing card's holder: the morph moves and scales this, the card animates itself inside it. */
    private FrameLayout cardHolder;
    private final View scrim;
    /** gallery_legibility: the soft shade behind the clock, caption and card, as deep as the picture is bright. */
    private final Shade cornerShade;
    /** The scrim's alpha for the caption alone (its colours at this alpha are the old caption scrim). */
    private static final float CAPTION_SCRIM = 0.75f;
    private boolean captionOn;
    private float cornerLevel = -1f, bottomLevel = -1f;
    private final LinearLayout caption;
    private final TextView kicker, title, line;
    private final View hairline;
    private final TextClock clock;
    private final Random random = new Random();
    private final boolean calm;
    /** gallery_fit "cover": slides crop to fill (biased up), and Ken Burns pans through the crop. */
    private final boolean cover;
    static final float COVER_BIAS = 0.45f;
    private LightPass lightPass;
    private long captionDeadline, captionRemaining;
    private final Runnable captionTimeout = () -> hideCaption(600);

    GalleryView(Context ctx, String clockFormat, boolean calm, boolean cover) {
        super(ctx);
        this.calm = calm;
        this.cover = cover;
        density = ctx.getResources().getDisplayMetrics().density;
        setClipChildren(false);
        setClipToPadding(false);
        setFocusable(false);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xFF000000);   // fades with the pictures: Home's wallpaper shows under both
        backdrop.setClipChildren(false);
        backdrop.setClipToPadding(false);
        addView(backdrop, match());
        slides = new FrameLayout(ctx);
        slides.setTag(R.id.look_skip, Boolean.TRUE);   // pictures dim by pictureAlpha, not by the text palette
        backdrop.addView(slides, match());

        // Only as big as its own area: translucent fill is what this TV's GPU runs short of.
        cornerShade = new Shade(ctx);
        int cs = Math.round(Math.max(ctx.getResources().getDisplayMetrics().widthPixels,
                ctx.getResources().getDisplayMetrics().heightPixels) * Shade.CORNER);
        cornerShade.setAlpha(0f);
        backdrop.addView(cornerShade, new LayoutParams(cs, cs, Gravity.TOP | Gravity.START));

        scrim = new View(ctx);
        // The caption's scrim is also gallery_legibility's bottom shade: one gradient, as deep as the more of the two
        // asks (CAPTION_SCRIM is the caption's own look), never two layers over the same pixels.
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xCC000000, 0x55000000, 0x00000000}));
        scrim.setAlpha(0f);
        scrim.forceHasOverlappingRendering(false);   // one gradient: its alpha goes on the paint, no offscreen pass
        LayoutParams slp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(380), Gravity.BOTTOM);
        backdrop.addView(scrim, slp);

        caption = new LinearLayout(ctx);
        caption.setOrientation(LinearLayout.VERTICAL);
        caption.setClipChildren(false);
        caption.setClipToPadding(false);
        kicker = text(ctx, R.string.font_medium, 11, 0xB3FFFFFF);
        kicker.setLetterSpacing(0.28f);
        kicker.setAllCaps(true);
        LinearLayout.LayoutParams kl = wrap();
        kl.setMarginStart(-SHADOW_PAD);
        kl.bottomMargin = -SHADOW_PAD;
        caption.addView(kicker, kl);
        hairline = new View(ctx);
        // Decorative and still once drawn: thin, dim, fixed length (the Now playing progress beside it is brighter).
        hairline.setBackgroundColor(0x66FFFFFF);
        hairline.setPivotX(0f);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(300), Math.max(1, Math.round(density * 0.5f)));
        hl.topMargin = dp(12);
        hl.bottomMargin = SHADOW_PAD;
        caption.addView(hairline, hl);
        title = text(ctx, R.string.font_extralight, 36, 0xFFFFFFFF);
        title.setLetterSpacing(0.01f);
        title.setSingleLine(false);
        title.setMaxLines(2);   // a long title wraps rather than reaching the Now playing card
        caption.addView(title, padded(dp(14)));
        line = text(ctx, R.string.font_light, 15, 0xD9FFFFFF);
        // One line, always (text()'s single line and end ellipsis): a short line, never a paragraph.
        line.setMaxWidth(dp(CAPTION_MAX_DP) + 2 * SHADOW_PAD);
        caption.addView(line, padded(dp(8) + SHADOW_PAD));
        LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        clp.setMarginStart(dp(SIDE_DP));
        backdrop.addView(caption, clp);
        // The caption hangs from the rule: whatever is above its hairline (the kicker), the hairline sits on ruleY().
        caption.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                caption.setTranslationY(ruleY() - hairline.getTop()));
        resetCaption();

        // Top left, over the caption's margin, in Home's clock style (light, tight, tabular), smaller: on opening
        // it is Home's clock, glided and scaled down here (GalleryMorph).
        clock = new GlassClock(ctx);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("HH:mm");
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, CLOCK_SP);
        clock.setTextColor(0xF2FFFFFF);
        clock.setLetterSpacing(-0.04f);
        clock.setFontFeatureSettings("tnum");
        clock.setIncludeFontPadding(false);
        glyphShadow(clock, 16f, 3f, 0x66000000);
        font(clock, R.string.font_light);
        LayoutParams kp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        kp.topMargin = dp(40) - SHADOW_PAD;
        kp.setMarginStart(dp(SIDE_DP) - SHADOW_PAD);
        addView(clock, kp);
        ClockFormat.apply(clock, clockFormat);
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    /**
     * gallery_legibility: 0 (dark behind the text: nothing) to 1 (bright or busy: the deepest shade and the strongest
     * text shadows), for the clock's corner and for the bottom (caption and card), eased over {@code ms} with the
     * crossfade to that picture.
     */
    void setLegibility(float corner, float bottom, long ms) {
        corner = Math.max(0f, Math.min(1f, corner));
        bottom = Math.max(0f, Math.min(1f, bottom));
        if (corner != cornerLevel) {
            cornerLevel = corner;
            fadeTo(cornerShade, corner, ms);
            fadeClockShadow(Math.round(0x70 + (0xC0 - 0x70) * corner), ms);
        }
        if (bottom != bottomLevel) {
            bottomLevel = bottom;
            updateScrim(ms);
            int a = Math.round(0x73 + (0xCC - 0x73) * bottom);
            for (TextView t : new TextView[]{kicker, title, line}) t.setShadowLayer(SHADOW_PX, 0, 2.5f, a << 24);
            if (card != null) card.setShadowDepth(bottom);
        }
    }

    private android.animation.ValueAnimator clockShadowAnim;
    private int clockShadowAlpha = 0x66;

    /**
     * The clock's shadow eases to {@code alpha} with the corner shade, in a few steps; never at once: a stepped shadow
     * under the large glass digits reads as the clock suddenly darkening. The radius stays fixed, so the glass clock
     * keeps its blurred shadow map and only the colour changes.
     */
    private void fadeClockShadow(int alpha, long ms) {
        if (clockShadowAnim != null) clockShadowAnim.cancel();
        int from = clockShadowAlpha;
        if (ms <= 0 || from == alpha) {
            clockShadowAlpha = alpha;
            clock.setShadowLayer(SHADOW_PX + 2f, 0, 3f, alpha << 24);
            return;
        }
        clockShadowAnim = android.animation.ValueAnimator.ofInt(from, alpha);
        clockShadowAnim.setDuration(ms);
        clockShadowAnim.addUpdateListener(x -> {
            int v = (int) x.getAnimatedValue();
            if (Math.abs(v - clockShadowAlpha) < 6 && v != alpha) return;   // a dozen redraws, not one per frame
            clockShadowAlpha = v;
            clock.setShadowLayer(SHADOW_PX + 2f, 0, 3f, v << 24);
        });
        clockShadowAnim.start();
    }

    /** Closing: the shades go quickly (the levels are kept, so a reopen eases back in). */
    void clearLegibility(long ms) {
        cornerLevel = bottomLevel = -1f;
        fadeTo(cornerShade, 0f, ms);
        updateScrim(ms);
    }

    /** The bottom gradient: the caption's depth while it shows, the picture's legibility level, whichever is more. */
    private void updateScrim(long ms) {
        fadeTo(scrim, Math.max(nightShade, Math.max(captionOn ? CAPTION_SCRIM : 0f, Math.max(0f, bottomLevel))), ms);
    }

    /** appearance: by night the bottom shade never goes below this (deeper shades, quieter pictures). */
    private float nightShade;

    void setNightShade(float level) {
        if (level == nightShade) return;
        nightShade = level;
        ((GlassClock) clock).setNight(level / 0.45f);   // Look.galleryShade peaks at 0.45 at full night
        updateScrim(0);
    }

    private static void fadeTo(View v, float alpha, long ms) {
        v.animate().cancel();
        if (ms <= 0) v.setAlpha(alpha);
        else v.animate().alpha(alpha).setDuration(ms).setInterpolator(Fx.EASE).start();
    }

    /**
     * gallery_legibility's dark glow from the top-left corner, behind the clock. One rectangle that never overlaps
     * itself, so a fade multiplies its paint instead of drawing it offscreen first.
     */
    private static final class Shade extends View {
        /** Its side against the screen's long side. */
        static final float CORNER = 0.41f;
        private final android.graphics.Paint paint = new android.graphics.Paint();

        Shade(Context ctx) {
            super(ctx);
        }

        @Override
        public boolean hasOverlappingRendering() {
            return false;
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            paint.setShader(new android.graphics.RadialGradient(0, 0, Math.max(1, w),
                    new int[]{0xB308101A, 0x8008101A, 0x0008101A}, new float[]{0f, 0.5f, 1f},
                    android.graphics.Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            c.drawRect(0, 0, getWidth(), getHeight(), paint);
        }
    }

    /**
     * The bottom of the screen has one rule height: the caption's hairline sits on it at the left margin and the Now
     * playing card's progress track at the right margin, both texts hanging under it. Fixed, so it never moves with
     * the caption's length, its fading out, or the music.
     */
    static final float RULE_FROM_BOTTOM_DP = 168, SIDE_DP = 64, CARD_WIDTH_DP = 260, CARD_GAP_DP = 48, CLOCK_SP = 30;
    /** The caption's widest text: up to the card's left edge less the gap, on a 960 dp wide screen. */
    static final float CAPTION_MAX_DP = 960 - 2 * SIDE_DP - CARD_WIDTH_DP - CARD_GAP_DP;

    private int ruleY() {
        return getHeight() - dp(RULE_FROM_BOTTOM_DP);
    }

    private NowPlayingCard card;

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (card != null) post(this::placeCard);
    }

    /**
     * The card's track on the rule; its art from the caption title's cap height down to the one-liner's baseline, the
     * song on the title's baseline and the artist on the one-liner's (computed from the fonts, so it holds with no
     * caption on screen).
     */
    private void placeCard() {
        if (card == null || getHeight() == 0) return;
        int rule = ruleY();
        Paint.FontMetricsInt tf = title.getPaint().getFontMetricsInt(), lf = line.getPaint().getFontMetricsInt();
        Rect cap = new Rect();
        title.getPaint().getTextBounds("H", 0, 1, cap);
        int hair = Math.max(1, Math.round(density * 0.5f));
        int titleBase = rule + hair + dp(14) - tf.ascent;
        int capTop = titleBase - cap.height();
        int lineBase = titleBase + tf.descent + dp(8) - lf.ascent;
        int top = rule - card.ruleOffsetPx();
        LayoutParams lp = (LayoutParams) cardHolder.getLayoutParams();
        lp.topMargin = top;
        cardHolder.setLayoutParams(lp);
        card.alignToRule(capTop - top, titleBase - top, lineBase - top);
        cardPlaced = true;
    }

    private static LayoutParams match() {
        return new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private TextView text(Context ctx, int font, float sp, int color) {
        TextView t = new TextView(ctx);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxWidth(dp(900));
        t.setIncludeFontPadding(false);
        glyphShadow(t, SHADOW_PX, 2.5f, 0x73000000);
        font(t, font);
        return t;
    }

    /** px: the glyph shadow's blur radius, and the padding that keeps all of it inside the view (no box edge). */
    private static final float SHADOW_PX = 14f;
    static final int SHADOW_PAD = Math.round(SHADOW_PX + 6);

    /**
     * A soft shadow that follows the letter shapes only. The view is padded by more than the shadow reaches: a
     * shadow cut at the view's edges (child clipping, or the bounds-sized layer an alpha fade draws through) shows
     * as a faint dark rectangle.
     */
    private static void glyphShadow(TextView t, float radius, float dy, int color) {
        t.setShadowLayer(radius, 0, dy, color);
        t.setPadding(SHADOW_PAD, SHADOW_PAD, SHADOW_PAD, SHADOW_PAD);
        t.setBackground(null);
        t.setElevation(0f);
        t.setClipToOutline(false);
    }

    /** Layout params that put a padded text where the unpadded one would sit. */
    private static LinearLayout.LayoutParams padded(int topMargin) {
        LinearLayout.LayoutParams lp = wrap();
        lp.setMarginStart(-SHADOW_PAD);
        lp.topMargin = topMargin - 2 * SHADOW_PAD;
        return lp;
    }

    private static void font(TextView t, int font) {
        try {
            t.setTypeface(UiFont.get(t.getContext(), font));
        } catch (Exception ignored) {
            // the system font is fine
        }
    }

    /**
     * now_playing_gallery: the small card in the lower right, level with the caption's last line and clear of it
     * (the caption sits lower left, the clock upper right). It shows and hides itself with the music.
     */
    void addNowPlaying(NowPlayingCard card) {
        LayoutParams lp = new LayoutParams(dp(CARD_WIDTH_DP), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        lp.setMarginEnd(dp(SIDE_DP));
        this.card = card;
        card.setGlideAllowed(!calm);
        cardHolder = new FrameLayout(getContext());
        cardHolder.setClipChildren(false);
        cardHolder.setClipToPadding(false);
        cardHolder.addView(card, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(cardHolder, lp);
        placeCard();
    }

    // ---- for GalleryMorph ----

    private boolean cardPlaced;

    /**
     * Runs {@code r} just before the first frame in which every part is laid out where it stays: the view sized and,
     * with a Now playing card, the card placed on its rule with its art at a size two frames in a row agree on.
     */
    void whenPlaced(Runnable r) {
        getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            private int lastW = -1, frames;

            @Override
            public boolean onPreDraw() {
                int w = card == null ? 0 : card.artView().getWidth();
                boolean ready = getWidth() > 0 && (card == null || (cardPlaced && w > 0 && w == lastW));
                lastW = w;
                if (ready || ++frames > 12) {
                    getViewTreeObserver().removeOnPreDrawListener(this);
                    r.run();
                }
                return true;
            }
        });
    }

    View backdrop() {
        return backdrop;
    }

    /** gallery_light_pass: the band of light, over the pictures and under the shades and the text. */
    void addLightPass() {
        LightPass l = new LightPass(getContext());
        lightPass = l;
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int tall = Math.round((float) Math.hypot(dm.widthPixels, dm.heightPixels) * 1.1f);
        backdrop.addView(l, backdrop.indexOfChild(slides) + 1,
                new LayoutParams(l.bandWidth(), tall, Gravity.START | Gravity.CENTER_VERTICAL));
    }

    /**
     * gallery_glass_clock: a large clock of glass digits (GlassClock) in place of the small thin one. Home's clock
     * still glides into it (GalleryMorph scales by the two text sizes).
     */
    void useGlassClock() {
        ((GlassClock) clock).setGlass(true);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, GLASS_CLOCK_SP);
        clock.setLetterSpacing(-0.015f);
        clock.setFontFeatureSettings("pnum");
        clock.setTextColor(0xFFFFFFFF);
        font(clock, R.string.font_light);
        // Drawn once a minute into its own layer: the gallery's drift redraws the screen every frame, and the clock
        // (a merged path with a soft shadow) is then one quad, not a path and a blur each frame.
        clock.setLayerType(View.LAYER_TYPE_HARDWARE, null);
    }

    static final float GLASS_CLOCK_SP = 110;

    private android.animation.ValueAnimator tintAnim;
    private int clockTint = -1, clockAccent = -1;
    /** The clock's light now (x, y, amount, as GlassBackdrop's), eased between pictures; null before the first. */
    private float[] clockLight;
    /** Opening: the picture whose tint waits for the first layout. */
    private GlassBackdrop pendingTint;
    private boolean tintWaiting;

    /**
     * gallery_glass_clock: the frost takes the colour of the picture behind the clock (its thumbnail, read where the
     * clock sits), easing there in six steps with the crossfade: six redraws of the clock's layer, then none.
     */
    void tintClock(GlassBackdrop b, long ms) {
        if (b == null) return;
        if (getWidth() == 0 || clock.getWidth() == 0) {
            // Opening: not laid out yet. The tint goes on in the first layout, before the first frame draws the
            // clock, so the clock never shows its untinted white first.
            pendingTint = b;
            if (!tintWaiting) {
                tintWaiting = true;
                clock.addOnLayoutChangeListener(new OnLayoutChangeListener() {
                    @Override
                    public void onLayoutChange(View v, int l, int t, int r, int bt, int ol, int ot, int or, int ob) {
                        v.removeOnLayoutChangeListener(this);
                        tintWaiting = false;
                        if (pendingTint != null && getWidth() > 0) tintClock(pendingTint, 0);
                        pendingTint = null;
                    }
                });
            }
            return;
        }
        pendingTint = null;
        float l = (clock.getLeft() + SHADOW_PAD) / (float) getWidth(), t = (clock.getTop() + SHADOW_PAD) / (float) getHeight();
        float r = (clock.getRight() - SHADOW_PAD) / (float) getWidth(), bt = (clock.getBottom() - SHADOW_PAD) / (float) getHeight();
        int to = b.average(l, t, r, bt);
        ((GlassClock) clock).reflect(b, l, t, r, bt);
        if (to == -1) return;   // an empty sample is not a colour: -1 would read as opaque white
        if (tintAnim != null) tintAnim.cancel();
        int from = clockTint == -1 ? to : clockTint;
        GlassClock g = (GlassClock) clock;
        int accentTo = b.accent, accentFrom = clockAccent == -1 ? accentTo : clockAccent;
        float[] lightFrom = clockLight != null ? clockLight.clone() : new float[]{b.lightX, b.lightY, b.lightAmount};
        float[] lightTo = {b.lightX, b.lightY, b.lightAmount};
        if (from == to && accentFrom == accentTo || ms <= 0) {
            clockTint = to;
            clockAccent = accentTo;
            clockLight = lightTo;
            g.setTint(to, accentTo);
            g.setLight(lightTo[0], lightTo[1], lightTo[2]);
            return;
        }
        tintAnim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        tintAnim.setDuration(ms);
        final float[] last = {-1f};
        tintAnim.addUpdateListener(a -> {
            float q = a.getAnimatedFraction() >= 1f ? 1f : Math.round(a.getAnimatedFraction() * 6) / 6f;
            if (q == last[0]) return;
            last[0] = q;
            clockTint = Look.mix(from, to, q);
            // A colourless end (0) eases from or to the colour behind, as setTint itself falls back to it.
            int a0 = accentFrom != 0 ? accentFrom : from, a1 = accentTo != 0 ? accentTo : to;
            clockAccent = accentTo != 0 || accentFrom != 0 ? Look.mix(a0, a1, q) | 0xFF000000 : 0;
            g.setTint(clockTint, clockAccent);
            // The light eases with the colour: a light that jumped sides would move the digits' lit lip at once,
            // which reads as the digits shifting.
            clockLight = new float[]{lightFrom[0] + (lightTo[0] - lightFrom[0]) * q,
                    lightFrom[1] + (lightTo[1] - lightFrom[1]) * q, lightFrom[2] + (lightTo[2] - lightFrom[2]) * q};
            g.setLight(clockLight[0], clockLight[1], clockLight[2]);
        });
        tintAnim.start();
    }

    TextClock clock() {
        return clock;
    }

    /** The Now playing card and its holder (null without one). */
    NowPlayingCard card() {
        return card;
    }

    FrameLayout cardHolder() {
        return cardHolder;
    }

    /**
     * appearance: Night's dim, a warm black painted over each picture's own pixels (0 by day). Never the picture's
     * alpha: a translucent slide lets the one under it show through during a change (the ghosting while browsing).
     */
    private int pictureShade;

    void setPictureDim(float dim) {
        int a = Math.round(255 * Math.max(0f, Math.min(1f, dim)));
        if (a == pictureShade) return;
        pictureShade = a;
        for (int i = 0; i < slides.getChildCount(); i++) {
            ViewGroup f = (ViewGroup) slides.getChildAt(i);
            for (int j = 0; j < f.getChildCount(); j++) shade((ImageView) f.getChildAt(j));
        }
    }

    private void shade(ImageView v) {
        if (pictureShade == 0) v.clearColorFilter();
        else v.setColorFilter((pictureShade << 24) | 0x0B0806, android.graphics.PorterDuff.Mode.SRC_ATOP);
    }

    /** A new slide on top of the others, hidden (alpha 0) when {@code hidden}. */
    Slide addSlide(GalleryImages.Picture p, boolean owned, boolean hidden) {
        Context ctx = getContext();
        FrameLayout frame = new FrameLayout(ctx);
        if (p.letterbox) {
            ImageView back = new ImageView(ctx);
            back.setScaleType(ImageView.ScaleType.CENTER_CROP);
            back.setImageBitmap(p.bitmap);
            back.setScaleX(1.15f);
            back.setScaleY(1.15f);
            if (Fx.live()) Fx.set(back, 60 * density, 0.55f);
            else back.setVisibility(View.INVISIBLE);   // plain black behind it
            frame.addView(back, match());
        }
        ImageView image;
        if (p.letterbox) {
            image = new ImageView(ctx);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        } else {
            CoverImageView c = new CoverImageView(ctx);   // CENTER_CROP, or biased up and pannable with cover
            if (cover) c.setBias(COVER_BIAS);
            image = c;
        }
        image.setImageBitmap(p.bitmap);
        frame.addView(image, match());
        // A single cover image can fade directly, without a full-screen offscreen pass.
        if (!p.letterbox) frame.forceHasOverlappingRendering(false);
        for (int i = 0; i < frame.getChildCount(); i++) shade((ImageView) frame.getChildAt(i));
        if (hidden) frame.setAlpha(0f);
        slides.addView(frame, match());
        return new Slide(frame, image, p, owned);
    }

    static void setPan(Slide s, float pan) {
        if (s != null && s.image instanceof CoverImageView) ((CoverImageView) s.image).setPan(pan);
    }

    static float pan(Slide s) {
        return s != null && s.image instanceof CoverImageView ? ((CoverImageView) s.image).pan() : 0f;
    }

    static void setScale(Slide s, float scale) {
        s.frame.setScaleX(scale);
        s.frame.setScaleY(scale);
    }

    /** Ken Burns: from the slide's current scale to +6% with a gentle random drift, linear over {@code ms}. */
    void kenBurns(Slide s, long ms) {
        stopKenBurns(s);
        if (calm) return;
        float from = s.frame.getScaleX();
        float to = from + 0.06f;
        double angle = random.nextDouble() * Math.PI * 2;
        float drift = getWidth() * 0.012f;
        float dx = (float) Math.cos(angle) * drift, dy = (float) Math.sin(angle) * drift * 0.6f;
        float x0 = s.frame.getTranslationX(), y0 = s.frame.getTranslationY();
        // cover: a slow pan through the cropped room (vertical for 4:3, sideways for panoramas), away from where it is.
        float p0 = pan(s), p1 = !cover ? 0f : (p0 > 0.1f ? -0.8f : p0 < -0.1f ? 0.8f : (random.nextBoolean() ? 0.8f : -0.8f));
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(ms);
        a.setInterpolator(new LinearInterpolator());
        a.addUpdateListener(v -> {
            float t = (float) v.getAnimatedValue();
            setScale(s, from + (to - from) * t);
            s.frame.setTranslationX(x0 + dx * t);
            s.frame.setTranslationY(y0 + dy * t);
            if (cover) setPan(s, p0 + (p1 - p0) * t);
        });
        s.kenBurns = a;
        a.start();
    }

    static void stopKenBurns(Slide s) {
        if (s != null && s.kenBurns != null) {
            s.kenBurns.cancel();
            s.kenBurns = null;
        }
    }

    /** Takes a slide off and lets its bitmap go once a frame without it has been drawn. */
    void release(Slide s) {
        if (s == null) return;
        stopKenBurns(s);
        slides.removeView(s.frame);
        if (s.owned && s.bitmap != null) postDelayed(s.bitmap::recycle, 600);
    }

    /** Weather borrows the screen, leaving drift, caption dwell and light sweep on the same picture. */
    void pausePicture(Slide slide, boolean paused) {
        if (slide.kenBurns != null) {
            if (paused) slide.kenBurns.pause();
            else slide.kenBurns.resume();
        }
        if (lightPass != null) lightPass.pausePicture(paused);
        long now = android.os.SystemClock.uptimeMillis();
        if (paused) {
            removeCallbacks(captionTimeout);
            captionRemaining = Math.max(0, captionDeadline - now);
        } else if (captionOn && captionRemaining > 0) {
            captionDeadline = now + captionRemaining;
            postDelayed(captionTimeout, captionRemaining);
        }
    }

    private void resetCaption() {
        hairline.setScaleX(0f);
        for (View v : new View[]{kicker, title, line}) {
            v.setAlpha(0f);
            v.setTranslationY(dp(8));
        }
    }

    /**
     * The motion spec: the kicker and a hairline that draws left to right (400 ms), then the title rises 8 px and
     * fades in, the one-liner 120 ms later. Stays {@code holdMs}, then fades out; with {@code holdMs} 0 it stays until
     * {@link #hideCaption} (the next picture's crossfade, or OK in the gallery).
     */
    void showCaption(GalleryImages.Caption c, long holdMs) {
        removeCallbacks(captionTimeout);
        cancelCaption();
        if (c == null || c.isEmpty()) return;
        resetCaption();
        caption.setAlpha(1f);
        kicker.setText(c.meta.toUpperCase(Locale.getDefault()));
        kicker.setVisibility(c.meta.isEmpty() ? View.GONE : View.VISIBLE);
        title.setText(c.title);
        title.setVisibility(c.title.isEmpty() ? View.GONE : View.VISIBLE);
        title.setMaxWidth(dp(CAPTION_MAX_DP) + 2 * SHADOW_PAD);
        line.setText(c.line);
        line.setVisibility(c.line.isEmpty() ? View.GONE : View.VISIBLE);
        captionOn = true;
        updateScrim(600);
        if (card != null) card.quiet(1120);   // the caption's own entrance
        kicker.animate().alpha(1f).translationY(0).setDuration(500).setInterpolator(Fx.ARRIVE).start();
        hairline.animate().scaleX(1f).setDuration(400).setInterpolator(Fx.ARRIVE).start();
        title.animate().alpha(1f).translationY(0).setStartDelay(400).setDuration(600).setInterpolator(Fx.ARRIVE).start();
        line.animate().alpha(1f).translationY(0).setStartDelay(520).setDuration(600).setInterpolator(Fx.ARRIVE).start();
        captionDeadline = android.os.SystemClock.uptimeMillis() + holdMs;
        if (holdMs > 0) postDelayed(captionTimeout, holdMs);
    }

    /** A caption is on screen or arriving: shown and not yet faded by its timeout or {@link #hideCaption}. */
    boolean captionShown() {
        return captionOn;
    }

    private void cancelCaption() {
        for (View v : new View[]{kicker, title, line, hairline, caption, scrim}) v.animate().cancel();
    }

    /** Nothing in the Now playing card starts gliding for {@code ms} (plus its quiet time). */
    void quietCard(long ms) {
        if (card != null) card.quiet(ms);
    }

    /** The gallery is closing: the card's text freezes in place. */
    void freezeCard() {
        if (card != null) card.freezeGlides();
    }

    void hideCaption(long ms) {
        removeCallbacks(captionTimeout);
        if (card != null) card.quiet(ms);
        cancelCaption();
        caption.animate().alpha(0f).setStartDelay(0).setDuration(ms).setInterpolator(Fx.LEAVE).start();
        captionOn = false;
        updateScrim(ms);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(captionTimeout);
        super.onDetachedFromWindow();
    }
}
