package com.viewport.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.Layout;
import android.widget.TextClock;

/**
 * Gallery-only glass clock. The merged vector path keeps the contours crisp. Its blurred mask bends the
 * picture thumbnail along each stroke, catching the picture's highlight on the lip and the opposite rim.
 * The tinted core stays translucent over detail, with a soft shadow and an adaptive corner shade behind it.
 * A minute change rebuilds the mask. A picture change updates the reflection and lighting on the main thread.
 */
final class GlassClock extends TextClock {
    private boolean glass;
    private Shader fill, edge;
    private float shaderTop = Float.NaN, shaderBottom;
    private final float density;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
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

    /** The frost's colours, top and foot: a milky white by default, tinted by the picture (setTint). */
    private int fillTop = 0xE0FFFFFF, fillBottom = 0xD0E6ECF2;

    private android.graphics.BitmapShader reflection;
    private final float[] region = new float[4];
    private int highlight = 0xFFFFFFFF;
    private float night;

    /** Map the laid-out clock into the cached thumbnail without decoding or sampling a full-size picture. */
    void reflect(GlassBackdrop backdrop, float left, float top, float right, float bottom) {
        reflection = new android.graphics.BitmapShader(backdrop.reflection(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        region[0] = left * GlassBackdrop.W;
        region[1] = top * GlassBackdrop.H;
        region[2] = (right - left) * GlassBackdrop.W;
        region[3] = (bottom - top) * GlassBackdrop.H;
        highlight = backdrop.lightColour;
        uniformsDirty = true;
        invalidate();
    }

    /** AGSL draws its own ink, so it must follow the palette independently of TextClock's text colour. */
    void setNight(float amount) {
        night = amount;
        uniformsDirty = true;
        invalidate();
    }

    /** Borrow the accent mostly at the foot. The upper face stays clear even on highly saturated pictures. */
    void setTint(int behind, int accent) {
        int hue = accent == 0 ? behind : accent;
        float light = GlassBackdrop.luminance(behind);
        float gain = Math.max(0f, Math.min(1f, (light - 0.28f) / 0.5f));
        int t = (Math.round(182 + 45 * gain) << 24) | (Look.mix(0xFFFFFFFF, hue, .09f) & 0xFFFFFF);
        int f = (Math.round(134 + 62 * gain) << 24) | (Look.mix(0xFFF1F7FF, hue, .40f) & 0xFFFFFF);
        if (t == fillTop && f == fillBottom) return;
        fillTop = t;
        fillBottom = f;
        shaderTop = Float.NaN;
        invalidate();
    }

    /** The picture's key light (GlassBackdrop): direction towards it and how strongly it leads. */
    private float lightX, lightY = -1f, lightAmount;

    /**
     * Turns the digits' lit lip towards the picture's light ({@code x, y} towards it, {@code amount} 0..1, as
     * GlassBackdrop's), kept in the upper half and at most two thirds of the way from the default top-left light:
     * the digits read as lit from above on any picture, leaning with it. Main thread; the caller eases it.
     */
    void setLight(float x, float y, float amount) {
        y = Math.min(y, -0.5f);
        float len = (float) Math.hypot(x, y);
        x /= len;
        y /= len;
        amount *= 0.66f;
        if (x == lightX && y == lightY && amount == lightAmount) return;
        lightX = x;
        lightY = y;
        lightAmount = amount;
        uniformsDirty = true;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!glass || getLayout() == null) {
            super.onDraw(canvas);
            return;
        }
        drawGlass(canvas);
    }

    /** The glass digits in this view's own coordinates. */
    void drawGlass(Canvas canvas) {
        Layout layout = getLayout();
        if (layout == null) return;
        // The digits' box in the layout's coordinates (TextView draws the layout translated to its padding).
        float baseline = layout.getLineBaseline(0), cap = getTextSize() * 0.72f;
        float top = baseline - cap, bottom = baseline;
        if (top != shaderTop || bottom != shaderBottom) {
            uniformsDirty = true;   // the tint or the size changed: the AGSL uniforms are set again
            shaderTop = top;
            shaderBottom = bottom;
            // The fallback keeps the same tint and transmission without refraction.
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
        if (android.os.Build.VERSION.SDK_INT >= 33 && reflection != null && Agsl.prepare(this)) {
            // The shadow is the digits blurred once per minute into a bitmap, drawn in the shadow's colour: a shadow
            // layer would blur the path again on every redraw (each step of a tint or shadow fade).
            if (shadowMap != null) {
                shadowPaint.setColor(getShadowColor());
                canvas.drawBitmap(shadowMap, shadowAt.x + getShadowDx(), shadowAt.y + getShadowDy(), shadowPaint);
            }
            fillPaint.setShader((Shader) runtime);
            fillPaint.clearShadowLayer();
            canvas.drawPath(path, fillPaint);
            canvas.restore();
            return;
        }
        fillPaint.setShader(fill);
        fillPaint.setShadowLayer(getShadowRadius(), getShadowDx(), getShadowDy(), getShadowColor());
        canvas.drawPath(path, fillPaint);
        edgePaint.setStrokeWidth(Math.max(1f, 1.4f * density));
        edgePaint.setShader(edge);
        canvas.drawPath(path, edgePaint);
        canvas.restore();
    }

    // ---- clock_glass.agsl (Android 13+) ------------------------------------------------------------------------------

    private static String agslSource;
    private static boolean agslFailed;
    private Object runtime;   // a RuntimeShader, untyped so the class loads on Android 12 and older
    /** The path the height map was made from: remade when the path is (the minute, the size, the tint). */
    private android.graphics.Path heightOf;
    private android.graphics.Bitmap heightMap;
    /** The digits blurred by the clock's shadow radius, and its top left in the path's coordinates. */
    private android.graphics.Bitmap shadowMap;
    private final android.graphics.PointF shadowAt = new android.graphics.PointF();
    private final Paint shadowPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    /** The colours, the light or the box changed: only the uniforms are set again (cheap), not the height map. */
    private boolean uniformsDirty = true;
    private final android.graphics.RectF box = new android.graphics.RectF();

    /** The RuntimeShader calls, apart so the rest of the class never touches an Android 13 type. */
    @androidx.annotation.RequiresApi(33)
    private static final class Agsl {
        /** Readies the slab shader for the current path; false when it cannot (then the drawn frost is used). */
        static boolean prepare(GlassClock g) {
            if (agslFailed) return false;
            try {
                if (agslSource == null) agslSource = Shaders.read(g.getContext().getAssets(), "clock_glass.agsl");
                android.graphics.RuntimeShader s = (android.graphics.RuntimeShader) g.runtime;
                if (s == null) {
                    s = new android.graphics.RuntimeShader(agslSource);
                    g.runtime = s;
                }
                android.graphics.RectF b = g.box;
                if (g.heightOf == g.path) {
                    if (g.uniformsDirty) uniforms(g, s);
                    return true;
                }
                g.path.computeBounds(b, true);
                // The bevel scales with the digits: about a tenth of a stroke at the light weight, a narrow lit rim.
                float bevel = Math.max(2f, g.getTextSize() * 0.021f);
                int pad = (int) Math.ceil(bevel * 2f);
                int w = (int) Math.ceil(b.width()) + 2 * pad, h = (int) Math.ceil(b.height()) + 2 * pad;
                android.graphics.Bitmap map = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ALPHA_8);
                Canvas c = new Canvas(map);   // software: the mask filter blurs here once, not on the GPU per frame
                c.translate(pad - b.left, pad - b.top);
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
                p.setMaskFilter(new android.graphics.BlurMaskFilter(bevel, android.graphics.BlurMaskFilter.Blur.NORMAL));
                c.drawPath(g.path, p);
                g.heightMap = map;   // the previous map is left to the GC: a frame still being drawn may hold it
                android.graphics.BitmapShader hs = new android.graphics.BitmapShader(map, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                android.graphics.Matrix m = new android.graphics.Matrix();
                m.setTranslate(b.left - pad, b.top - pad);
                hs.setLocalMatrix(m);
                hs.setFilterMode(android.graphics.BitmapShader.FILTER_MODE_LINEAR);
                s.setInputShader("height", hs);
                float sr = g.getShadowRadius();
                if (sr > 0f && (g.getShadowColor() >>> 24) != 0) {
                    int sp = (int) Math.ceil(sr * 2f) + 2;
                    android.graphics.Bitmap sm = android.graphics.Bitmap.createBitmap((int) Math.ceil(b.width()) + 2 * sp,
                            (int) Math.ceil(b.height()) + 2 * sp, android.graphics.Bitmap.Config.ALPHA_8);
                    Canvas sc = new Canvas(sm);
                    sc.translate(sp - b.left, sp - b.top);
                    Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    // BlurMaskFilter and setShadowLayer turn a radius into the same sigma, so it matches the text shadow.
                    pp.setMaskFilter(new android.graphics.BlurMaskFilter(sr, android.graphics.BlurMaskFilter.Blur.NORMAL));
                    sc.drawPath(g.path, pp);
                    g.shadowMap = sm;
                    g.shadowAt.set(b.left - sp, b.top - sp);
                } else {
                    g.shadowMap = null;
                }
                s.setFloatUniform("bevel", bevel);
                g.heightOf = g.path;
                uniforms(g, s);
                return true;
            } catch (RuntimeException e) {
                android.util.Log.w("Viewport.Clock", "clock_glass.agsl", e);
                agslFailed = true;   // never again this run: the clock draws the frost without it
                return false;
            }
        }

        /** The per-picture values: colours, light, the digits' box. Called on a tint or light step, no allocation. */
        private static void uniforms(GlassClock g, android.graphics.RuntimeShader s) {
            g.reflection.setFilterMode(android.graphics.BitmapShader.FILTER_MODE_LINEAR);
            s.setInputShader("picture", g.reflection);
            s.setFloatUniform("region", g.region);
            s.setFloatUniform("night", g.night);
            s.setColorUniform("highlight", colour(g.highlight));
            s.setFloatUniform("lightDir", g.lightX, g.lightY);
            s.setFloatUniform("lightAmt", g.lightAmount);
            s.setFloatUniform("box", g.box.left, g.shaderTop, g.box.width(), g.shaderBottom - g.shaderTop);
            s.setColorUniform("top", colour(g.fillTop));
            s.setColorUniform("foot", colour(g.fillBottom));
            g.uniformsDirty = false;
        }

        private static long colour(int c) {
            return android.graphics.Color.pack(((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f,
                    (c >>> 24) / 255f);
        }
    }
}
