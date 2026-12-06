package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.Layout;
import android.widget.TextClock;

/**
 * gallery_glass_clock: the screensaver's clock as frosted glass digits, after iOS's lock screen: a dense milky fill
 * washed with the picture's accent colour (setTint), and an outline lit from above (bright along the tops of the strokes, fading down them, a faint
 * return at their feet), over the clock's soft shadow. The digits are one merged path, made when the minute changes;
 * nothing per frame.
 */
final class GlassClock extends TextClock {
    private boolean glass;
    private Shader fill, edge;
    private float shaderTop = Float.NaN, shaderBottom;
    private final float density;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private android.graphics.Path path;
    private String pathText;
    private float pathSize;

    GlassClock(Context ctx) {
        super(ctx);
        density = ctx.getResources().getDisplayMetrics().density;
        edgePaint.setStyle(Paint.Style.STROKE);
    }

    void setGlass(boolean on) {
        glass = on;
        invalidate();
    }

    /** The frost's colours, top and foot: a milky white by default, washed with the picture's accent (setTint). */
    private int fillTop = 0xB8FFFFFF, fillBottom = 0x94E6ECF2;

    /**
     * The picture's colour behind the clock: the frost takes its hue, lifted to full brightness and softened towards
     * white (as iOS tints its glass clock from the wallpaper), a little deeper at the digits' feet.
     */
    void setTint(int colour) {
        int r = (colour >> 16) & 255, g = (colour >> 8) & 255, b = colour & 255;
        int max = Math.max(1, Math.max(r, Math.max(g, b)));
        int accent = 0xFF000000 | (r * 255 / max) << 16 | (g * 255 / max) << 8 | (b * 255 / max);
        accent = Look.mix(accent, 0xFFFFFFFF, 0.45f);
        int top = Look.mix(0xFFFFFFFF, accent, 0.35f), foot = Look.mix(Look.mix(0xFFFFFFFF, accent, 0.6f), 0xFF000000, 0.1f);
        int t = 0xB8000000 | (top & 0xFFFFFF), f = 0x94000000 | (foot & 0xFFFFFF);
        if (t == fillTop && f == fillBottom) return;
        fillTop = t;
        fillBottom = f;
        shaderTop = Float.NaN;
        invalidate();
    }

    /** gallery_clock_4k: a surface at the panel's own resolution draws the digits instead of this view (Clock4K). */
    private Clock4K hiRes;
    private boolean hiResShowing;

    void setHiRes(Clock4K surface) {
        hiRes = surface;
    }

    /** Gliding or about to (GalleryMorph): this view draws the digits, never the 4K surface, which cannot follow a scale. */
    private boolean moving;

    void setMoving(boolean on) {
        moving = on;
    }

    boolean moving() {
        return moving;
    }

    /** The 4K surface has drawn the digits: this view stops drawing them (until it is gone again). */
    void setHiResShowing(boolean showing) {
        if (showing == hiResShowing) return;
        hiResShowing = showing;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!glass || getLayout() == null) {
            super.onDraw(canvas);
            return;
        }
        if (hiRes != null) hiRes.redraw();   // the minute or the tint changed: the 4K surface draws it again
        if (hiRes != null && hiResShowing) return;
        drawGlass(canvas);
    }

    /** The glass digits in this view's own coordinates, on any canvas (this view's, or the 4K surface's, scaled). */
    void drawGlass(Canvas canvas) {
        Layout layout = getLayout();
        if (layout == null) return;
        // The digits' box in the layout's coordinates (TextView draws the layout translated to its padding).
        float baseline = layout.getLineBaseline(0), cap = getTextSize() * 0.72f;
        float top = baseline - cap, bottom = baseline;
        if (top != shaderTop || bottom != shaderBottom) {
            shaderTop = top;
            shaderBottom = bottom;
            // Frosted: a dense milky fill (the picture no longer shows through, only its colour), lighter at the top.
            fill = new LinearGradient(0, top, 0, bottom, fillTop, fillBottom, Shader.TileMode.CLAMP);
            edge = new LinearGradient(0, top, 0, bottom, new int[]{0xFFFFFFFF, 0x33FFFFFF, 0x33FFFFFF, 0x8CFFFFFF},
                    new float[]{0f, 0.45f, 0.8f, 1f}, Shader.TileMode.CLAMP);
        }
        // The digits as one merged outline (overlapping glyph contours unioned), remade only when the text changes:
        // stroking the glyphs themselves traced the joins inside them (the crossbar through a 4's stem).
        CharSequence text = getText();
        if (path == null || !text.toString().equals(pathText) || getTextSize() != pathSize) {
            pathText = text.toString();
            pathSize = getTextSize();
            android.graphics.Path raw = new android.graphics.Path();
            getPaint().getTextPath(pathText, 0, pathText.length(), layout.getLineLeft(0), baseline, raw);
            path = new android.graphics.Path();
            if (!path.op(raw, android.graphics.Path.Op.UNION)) path = raw;
        }
        canvas.save();
        canvas.translate(getCompoundPaddingLeft(), getExtendedPaddingTop());
        fillPaint.setShader(fill);
        fillPaint.setShadowLayer(getShadowRadius(), getShadowDx(), getShadowDy(), getShadowColor());
        canvas.drawPath(path, fillPaint);
        edgePaint.setStrokeWidth(Math.max(1f, 1.4f * density));
        edgePaint.setShader(edge);
        canvas.drawPath(path, edgePaint);
        canvas.restore();
    }
}
