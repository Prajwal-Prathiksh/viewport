package com.viewport.tv;

import android.graphics.Bitmap;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;

/**
 * Blur and dim for the wallpaper and the gallery. Android 12+ uses a RenderEffect on the view: HWUI keeps the
 * filtered result while the view's content does not change, so a still, blurred wallpaper costs one bitmap draw
 * per frame. Older versions get {@link #softBlur} once per picture and a colour filter for the dim.
 */
final class Fx {
    private Fx() {}

    /** The motion spec's curves: a soft deceleration for things arriving, a gentle acceleration for things leaving. */
    static final Interpolator ARRIVE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    static final Interpolator LEAVE = new PathInterpolator(0.4f, 0f, 1f, 1f);
    static final Interpolator EASE = new PathInterpolator(0.4f, 0f, 0.2f, 1f);

    static boolean live() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
    }

    /**
     * Blur radius {@code blur} px and darkening {@code dim} (0..1) on {@code view}. Without RenderEffect only the
     * dim is applied (to an ImageView), the blur having been baked in by {@link #softBlur}.
     */
    static void set(View view, float blur, float dim) {
        if (live()) {
            setLive(view, blur, dim);
        } else if (view instanceof ImageView) {
            int g = Math.round(255 * (1f - Math.max(0f, Math.min(1f, dim))));
            ((ImageView) view)
                    .setColorFilter(
                            dim <= 0.004f
                                    ? null
                                    : new PorterDuffColorFilter(
                                            0xFF000000 | g << 16 | g << 8 | g, PorterDuff.Mode.MULTIPLY));
        }
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.S)
    private static void setLive(View view, float blur, float dim) {
        RenderEffect effect = null;
        if (blur >= 0.5f) effect = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP);
        if (dim > 0.004f) {
            float k = 1f - Math.min(1f, dim);
            ColorMatrix m = new ColorMatrix();
            m.setScale(k, k, k, 1f);
            RenderEffect darken = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(m));
            effect = effect == null ? darken : RenderEffect.createChainEffect(darken, effect);
        }
        view.setRenderEffect(effect);
    }

    /**
     * A blurred copy for Android 11 and older: an eighth of the size, box-blurred three times (close to a Gaussian),
     * shown scaled up by the ImageView, which smooths it further. {@code src} must be a software bitmap.
     */
    static Bitmap softBlur(Bitmap src, float radius) {
        int w = Math.max(8, src.getWidth() / 8), h = Math.max(8, src.getHeight() / 8);
        Bitmap small = Bitmap.createScaledBitmap(src, w, h, true);
        if (!small.isMutable() || small == src) small = small.copy(Bitmap.Config.ARGB_8888, true);
        int r = Math.max(1, Math.round(radius / 8f / 1.7f));
        int[] px = new int[w * h], tmp = new int[w * h];
        small.getPixels(px, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < 3; pass++) {
            box(px, tmp, w, h, r, true);
            box(tmp, px, w, h, r, false);
        }
        small.setPixels(px, 0, w, 0, 0, w, h);
        return small;
    }

    /** One box blur pass of radius r, along rows (horizontal) or columns, edges clamped. */
    static void box(int[] in, int[] out, int w, int h, int r, boolean horizontal) {
        int lines = horizontal ? h : w, len = horizontal ? w : h;
        int div = 2 * r + 1;
        for (int line = 0; line < lines; line++) {
            int sa = 0, sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int p = in[index(line, clamp(i, len), w, horizontal)];
                sa += p >>> 24;
                sr += p >> 16 & 255;
                sg += p >> 8 & 255;
                sb += p & 255;
            }
            for (int i = 0; i < len; i++) {
                out[index(line, i, w, horizontal)] = (sa / div) << 24 | (sr / div) << 16 | (sg / div) << 8 | sb / div;
                int add = in[index(line, clamp(i + r + 1, len), w, horizontal)];
                int sub = in[index(line, clamp(i - r, len), w, horizontal)];
                sa += (add >>> 24) - (sub >>> 24);
                sr += (add >> 16 & 255) - (sub >> 16 & 255);
                sg += (add >> 8 & 255) - (sub >> 8 & 255);
                sb += (add & 255) - (sub & 255);
            }
        }
    }

    private static int clamp(int i, int len) {
        return i < 0 ? 0 : i >= len ? len - 1 : i;
    }

    private static int index(int line, int i, int w, boolean horizontal) {
        return horizontal ? line * w + i : i * w + line;
    }
}
