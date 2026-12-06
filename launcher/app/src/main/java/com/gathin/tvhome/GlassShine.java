package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Shader;
import android.view.View;

/**
 * liquid_glass_shine: a pool of light on the dock band's top edge, over the focused item: a bright stretch of the edge
 * line and a soft glow under it, both fading out at their ends. It is drawn once into its own GPU layer; following
 * focus only slides the layer (translationX), so nothing is redrawn while it moves.
 */
final class GlassShine extends View {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    GlassShine(Context ctx) {
        super(ctx);
        density = ctx.getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_HARDWARE, null);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setFocusable(false);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        int[] fade = {0x00FFFFFF, 0xFFFFFFFF, 0x00FFFFFF};
        line.setShader(new LinearGradient(0, 0, w, 0, new int[]{0x00FFFFFF, 0xD9FFFFFF, 0x00FFFFFF}, null,
                Shader.TileMode.CLAMP));
        glow.setShader(new ComposeShader(
                new LinearGradient(0, 0, 0, h, 0x38FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP),
                new LinearGradient(0, 0, w, 0, fade, null, Shader.TileMode.CLAMP), PorterDuff.Mode.DST_IN));
    }

    @Override
    protected void onDraw(Canvas c) {
        float lh = 1.25f * density;
        c.drawRect(0, lh, getWidth(), getHeight(), glow);
        c.drawRect(0, 0, getWidth(), lh, line);
    }
}
