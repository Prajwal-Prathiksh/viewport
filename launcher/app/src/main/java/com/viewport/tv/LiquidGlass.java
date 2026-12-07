package com.viewport.tv;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;

import androidx.annotation.NonNull;

/**
 * liquid_glass: Apple-style glass from a few cached gradients and strokes, with no blur and nothing allocated per frame.
 * The cues, taken from iOS's folders, dock and Control Center tiles:
 * <ul>
 * <li>a body that lifts what is behind it a little (or a dark tint, for a panel that carries text);</li>
 * <li>light from above: a lit hairline and a soft inner band (the glass's thickness), brightest along the top's
 * middle, escaping down the sides to almost nothing and returning faintly along the bottom;</li>
 * <li>a crisp dark hairline and a soft dark ring outside, for the edge and the lift.</li>
 * </ul>
 * By night the same light, dimmer, in neutral grey with only a hint of warmth (iOS's dark mode keeps its glass
 * colourless). One instance per surface: it caches its gradients by size. {@link Background} is the same glass as a
 * Drawable, for panels.
 */
final class LiquidGlass {
    private static final int GLOW_RINGS = 5;
    private final float density;
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    /** The lit edge: light from above, brightest along the top's middle (see lit()). */
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint lift = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    /** By night, a crisp dark hairline just outside the edge: iOS's dark glass is drawn by its shadow edge, not a white ring. */
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final RectF r = new RectF();
    private float cachedL = Float.NaN, cachedT, cachedR, cachedB;
    private float night;
    private boolean focused;
    /** The body's colours, top to bottom; by default a faint white lift. */
    private int bodyTop = 0x1CFFFFFF, bodyBottom = 0x0DFFFFFF;
    /** How much the body fades by night: the clear lift fades, a panel's tinted body keeps its density. */
    private float bodyNightFade = 0.35f;
    /** The dark lift ring outside the edge (off for a Drawable, which cannot draw outside its bounds). */
    private boolean withLift = true;

    LiquidGlass(float density) {
        this.density = density;
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeWidth(1.7f * density);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, density));
        rim.setColor(0xFFFFFFFF);
        light.setStyle(Paint.Style.STROKE);
        light.setStrokeWidth(1.25f * density);
        lift.setStyle(Paint.Style.STROKE);
        shade.setStyle(Paint.Style.STROKE);
        shade.setStrokeWidth(Math.max(1f, density * 0.75f));
        alphas();
    }

    /** A tinted body instead of the clear lift, e.g. dark glass for a panel of text. */
    void setBody(int top, int bottom) {
        if (top == bodyTop && bottom == bodyBottom) return;
        bodyTop = top;
        bodyBottom = bottom;
        bodyNightFade = 0f;
        cachedL = Float.NaN;
        alphas();
    }

    /** The width of one ring of the inner band, in dp (1.7 by default; thinner for a small circle). */
    void setBand(float dp) {
        glow.setStrokeWidth(dp * density);
    }

    void setLift(boolean on) {
        withLift = on;
    }

    void setNight(float t) {
        if (t == night) return;
        night = t;
        // Neutral by night, as iOS's dark glass: only a faint warmth, so it sits with the Ember text.
        PorterDuffColorFilter warm = t > 0f
                ? new PorterDuffColorFilter(Look.mix(0xFFFFFFFF, 0xFFFFE9D2, t), PorterDuff.Mode.MULTIPLY) : null;
        for (Paint p : new Paint[]{glow, rim, light}) p.setColorFilter(warm);
        alphas();
    }

    // ---- liquid_glass_adaptive -------------------------------------------------------------------------------------

    /** What is behind (setBackdrop): how bright (0..1, from mid-grey up), how nearly black, and its colour to spill. */
    private float bright, dark;
    private int spill;
    private boolean adaptive;

    /**
     * liquid_glass_adaptive: the colour behind the glass (GlassBackdrop, under the wallpaper's dims). Over a bright
     * picture the clear body turns to a light smoke, the dark edge and the lift deepen, so the glass still separates;
     * over a near-black one the light is softer, as iOS's dark glass; and a faint wash of the picture's colour spills
     * onto the body. Called once per picture (eased by the caller), never per frame.
     */
    void setBackdrop(int colour) {
        float l = GlassBackdrop.luminance(colour);
        bright = smooth(0.35f, 0.75f, l);
        dark = 1f - smooth(0.04f, 0.22f, l);
        int r = (colour >> 16) & 255, g = (colour >> 8) & 255, b = colour & 255;
        int max = Math.max(1, Math.max(r, Math.max(g, b)));
        // The hue at full brightness, softened towards white: the spill is light, as on iOS, never a muddy tint.
        spill = Look.mix(0xFF000000 | (r * 255 / max) << 16 | (g * 255 / max) << 8 | (b * 255 / max), 0xFFFFFFFF, 0.35f);
        adaptive = true;
        cachedL = Float.NaN;
        alphas();
    }

    private static float smooth(float a, float b, float x) {
        float t = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
        return t * t * (3f - 2f * t);
    }

    /** Brighter edges while the surface is focused. */
    void setFocused(boolean f) {
        focused = f;
        alphas();
    }

    /** The edges' strength: the same light by day and night, dimmer by night (iOS's dark glass is quieter). */
    private float edge() {
        return (1f - 0.5f * night) * (focused ? 1.3f : 1f);
    }

    private void alphas() {
        float k = edge();
        body.setAlpha(Math.round(255 * (1f - bodyNightFade * night)));
        // A barely-there even hairline, so the sides are not lost; the light itself is the lit edge.
        rim.setAlpha(Math.min(255, Math.round(0x14 * k)));
        light.setAlpha(Math.min(255, Math.round(0xE6 * k * (1f - 0.25f * dark))));
        shade.setColor(Math.min(255, Math.round((0x22 + (0x47 - 0x22) * night) * (1f + 1.2f * bright))) << 24);
    }

    // ---- liquid_glass_refraction (Android 13+) ----------------------------------------------------------------------

    /** Home's picture as a shader in root coordinates, and the root; null while there is none (the gallery is up). */
    private static Shader sceneBack;
    private static View sceneRoot;
    private static int sceneTint;
    private static String agslSource;
    /** The view whose canvas this glass draws in: its place on screen maps the canvas onto the picture. */
    private View host;
    private Object runtime;   // a RuntimeShader, kept untyped so the class loads on Android 12 and older
    private final Paint refract = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final int[] hostXY = new int[2], rootXY = new int[2];

    /**
     * The picture every refracting glass reads (WallpaperPlayer.backdropShader), Home's root, and Night's tint over
     * the picture. Main thread; the callers redraw the glass afterwards. {@code back} null turns refraction off, and
     * the glass draws as before.
     */
    static void setScene(android.content.Context ctx, Shader back, View root, int tint) {
        if (agslSource == null && back != null) agslSource = Shaders.read(ctx.getAssets(), "liquid_glass.agsl");
        sceneBack = back;
        sceneRoot = root;
        sceneTint = tint;
    }

    /** The Now playing card's album art through the refracting body (in the host's canvas), and how much; null: none. */
    private Shader wash;
    private float washAmt;
    /** The focus glint's place along the diagonal (see liquid_glass.agsl); far outside -0.3..1.3 when there is none. */
    private float glint = -9f;
    private static Shader noWash;

    /** The album's blurred art for the refracting body; the caller maps it onto the glass's rect and redraws. */
    void setWash(Shader art, float amount) {
        wash = art;
        washAmt = art == null ? 0f : amount;
    }

    /**
     * Sweeps a band of light across the refracting glass once (focus gained), redrawing {@code v} each frame for
     * about 0.7 s; main thread. Without refraction nothing is drawn, and the animation only costs the redraws.
     */
    void sweep(View v) {
        if (glintAnim != null) glintAnim.cancel();
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(-0.3f, 1.3f);
        a.setDuration(720);
        a.setInterpolator(new android.view.animation.DecelerateInterpolator(1.2f));
        a.addUpdateListener(x -> {
            glint = (float) x.getAnimatedValue();
            v.invalidate();
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator x) {
                glint = -9f;
                v.invalidate();
            }
        });
        glintAnim = a;
        a.start();
    }

    private android.animation.ValueAnimator glintAnim;

    /** The picture's key light (GlassBackdrop): direction towards it, its colour, how strongly it leads. */
    private static float lightX, lightY = -1f, lightAmount;
    private static int lightColour = 0xFFFFFFFF;

    /**
     * Turns every refracting glass's light towards the picture's own (its direction, colour and strength); null
     * returns it to the default light from above. Main thread; the callers redraw the glass afterwards.
     */
    static void setLight(GlassBackdrop b) {
        lightX = b == null ? 0f : b.lightX;
        lightY = b == null ? -1f : b.lightY;
        lightAmount = b == null ? 0f : b.lightAmount;
        lightColour = b == null ? 0xFFFFFFFF : b.lightColour;
    }

    /** liquid_glass_refraction: this glass bends the picture behind it, drawn in {@code v}'s canvas. */
    void setHost(View v) {
        host = v;
    }

    /** True when the next draw refracts (Android 13+, a picture behind, a host on screen). */
    boolean refracting() {
        return Build.VERSION.SDK_INT >= 33 && sceneBack != null && host != null && agslSource != null;
    }

    /** Draws the glass in {@code rect} (its outer edge) with corner radius {@code radius}. */
    void draw(Canvas c, RectF rect, float radius) {
        if (rect.left != cachedL || rect.top != cachedT || rect.right != cachedR || rect.bottom != cachedB) shaders(rect);
        boolean bends = refracting() && Agsl.prepare(this, rect, radius);
        if (withLift) {
            float step = 1.2f * density;
            lift.setStrokeWidth(step + 0.5f);
            int base = Math.round(0x1E * (1f - 0.3f * night) * (1f + 0.8f * bright));
            for (int i = 0; i < 4; i++) {
                float o = step * (i + 0.5f);
                lift.setColor(Math.round(base * (1f - i / 4f)) << 24);
                c.drawRoundRect(rect.left - o, rect.top - o + density, rect.right + o, rect.bottom + o + density,
                        radius + o, radius + o, lift);
            }
        }
        if (bends) {
            // The picture bent through the glass, its body and light in one pass; then only the outer hairline.
            c.drawRoundRect(rect, radius, radius, refract);
            if (bodyNightFade == 0f) c.drawRoundRect(rect, radius, radius, body);   // a panel's tint over it
            float o = shade.getStrokeWidth() / 2f;
            r.set(rect.left - o, rect.top - o, rect.right + o, rect.bottom + o);
            c.drawRoundRect(r, radius + o, radius + o, shade);
            return;
        }
        c.drawRoundRect(rect, radius, radius, body);
        // The inner band: rings stepping inwards, each fainter, so the light falls off from the edge.
        float w = glow.getStrokeWidth();
        float k = edge() * (1f - 0.2f * dark);
        for (int i = 0; i < GLOW_RINGS; i++) {
            float in = w * (i + 0.5f) + density * 0.5f;
            if (in * 2 >= rect.height()) break;
            glow.setAlpha(Math.min(255, Math.round(0x38 * k * (1f - i / (float) GLOW_RINGS))));
            r.set(rect.left + in, rect.top + in, rect.right - in, rect.bottom - in);
            float rr = Math.max(0f, radius - in);
            c.drawRoundRect(r, rr, rr, glow);
        }
        float o = shade.getStrokeWidth() / 2f;
        r.set(rect.left - o, rect.top - o, rect.right + o, rect.bottom + o);
        c.drawRoundRect(r, radius + o, radius + o, shade);
        float h = rim.getStrokeWidth() / 2f;
        r.set(rect.left + h, rect.top + h, rect.right - h, rect.bottom - h);
        c.drawRoundRect(r, radius - h, radius - h, rim);
        c.drawRoundRect(r, radius - h, radius - h, light);
    }

    private void shaders(RectF rect) {
        cachedL = rect.left;
        cachedT = rect.top;
        cachedR = rect.right;
        cachedB = rect.bottom;
        float t = rect.top, b = rect.bottom;
        int top = bodyTop, bottom = bodyBottom;
        if (adaptive && bodyNightFade > 0f) {
            // The clear body: a white lift over dark pictures, a light smoke over bright ones, washed with their colour.
            float s = 0.28f * (1f - 0.6f * night);
            top = wash(Look.mix(bodyTop, 0x3A141416, bright), s);
            bottom = wash(Look.mix(bodyBottom, 0x30141416, bright), s);
        }
        body.setShader(new LinearGradient(0, t, 0, b, top, bottom, Shader.TileMode.CLAMP));
        // Light from above: it lands on the top edge, strongest towards the middle, escapes down the sides (nearly
        // nothing at the left and right ends) and comes back faintly along the bottom. The band and the edge share it.
        glow.setShader(lit(rect, 0xFF, 0x00, 0x8C, 0.55f));
        light.setShader(lit(rect, 0xFF, 0x00, 0x73, 0.5f));
    }

    /** {@code c}'s colour moved {@code k} towards the spill, keeping its alpha. */
    private int wash(int c, float k) {
        return (c & 0xFF000000) | (Look.mix(c | 0xFF000000, spill, k) & 0xFFFFFF);
    }

    /**
     * The light over {@code rect}: top {@code top} alpha falling to {@code side} by mid-height and rising to
     * {@code bottom} at the foot, times a horizontal fade that keeps the middle full and the ends at {@code ends}.
     */
    private static Shader lit(RectF rect, int top, int side, int bottom, float ends) {
        Shader v = new LinearGradient(0, rect.top, 0, rect.bottom,
                new int[]{top << 24 | 0xFFFFFF, side << 24 | 0xFFFFFF, side << 24 | 0xFFFFFF, bottom << 24 | 0xFFFFFF},
                new float[]{0f, 0.38f, 0.66f, 1f}, Shader.TileMode.CLAMP);
        int e = Math.round(255 * ends) << 24 | 0xFFFFFF;
        Shader h = new LinearGradient(rect.left, 0, rect.right, 0, new int[]{e, 0xFFFFFFFF, 0xFFFFFFFF, e},
                new float[]{0f, 0.3f, 0.7f, 1f}, Shader.TileMode.CLAMP);
        return new ComposeShader(v, h, PorterDuff.Mode.DST_IN);
    }

    /** The RuntimeShader calls, apart so the rest of the class never touches an Android 13 type. */
    @androidx.annotation.RequiresApi(33)
    private static final class Agsl {
        /** Sets the glass's shader for this rect; false when the AGSL does not compile (then it draws as before). */
        static boolean prepare(LiquidGlass g, RectF rect, float radius) {
            try {
                android.graphics.RuntimeShader s = (android.graphics.RuntimeShader) g.runtime;
                if (s == null) {
                    s = new android.graphics.RuntimeShader(agslSource);
                    g.runtime = s;
                    g.refract.setShader(s);
                }
                g.host.getLocationInWindow(g.hostXY);
                sceneRoot.getLocationInWindow(g.rootXY);
                s.setInputShader("back", sceneBack);
                s.setFloatUniform("rect", rect.left, rect.top, rect.width(), rect.height());
                s.setFloatUniform("offset", g.hostXY[0] - g.rootXY[0], g.hostXY[1] - g.rootXY[1]);
                s.setFloatUniform("radius", radius);
                s.setFloatUniform("density", g.density);
                s.setFloatUniform("night", g.night);
                s.setFloatUniform("focus", g.focused ? 1f : 0f);
                s.setFloatUniform("bright", g.bright);
                if (noWash == null) noWash = new LinearGradient(0, 0, 1, 0, 0, 0, Shader.TileMode.CLAMP);   // a plain colour (ColorShader is not public)
                s.setInputShader("wash", g.wash != null ? g.wash : noWash);
                s.setFloatUniform("washAmt", g.washAmt);
                s.setFloatUniform("glint", g.glint);
                s.setFloatUniform("lightDir", lightX, lightY);
                s.setFloatUniform("lightAmt", lightAmount);
                s.setColorUniform("lightCol", android.graphics.Color.pack(((lightColour >> 16) & 255) / 255f,
                        ((lightColour >> 8) & 255) / 255f, (lightColour & 255) / 255f, 1f));
                int t = sceneTint;
                s.setColorUniform("tint", android.graphics.Color.argb((t >>> 24) / 255f, ((t >> 16) & 255) / 255f,
                        ((t >> 8) & 255) / 255f, (t & 255) / 255f));
                return true;
            } catch (IllegalArgumentException e) {
                android.util.Log.w("Viewport.Glass", "liquid_glass.agsl", e);
                agslSource = null;   // never again this run: every glass falls back to the drawn one
                return false;
            }
        }
    }

    /** The same glass as a panel's background: no outer lift, the given corner radius. */
    static final class Background extends Drawable {
        final LiquidGlass glass;
        private final float radius;
        private final RectF rect = new RectF();

        Background(float density, float radius) {
            glass = new LiquidGlass(density);
            glass.setLift(false);
            this.radius = radius;
        }

        @Override
        public void draw(@NonNull Canvas c) {
            rect.set(getBounds());
            glass.draw(c, rect, radius);
        }

        @Override
        public void setAlpha(int alpha) {
            // the glass keeps its own alphas
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            // not tinted from outside
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
