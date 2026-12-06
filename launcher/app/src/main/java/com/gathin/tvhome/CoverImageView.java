package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/**
 * gallery_fit "cover": the picture fills the view whatever its shape (no bands), cropped like CENTER_CROP but placed
 * {@code biasY} of the way down its spare height (0.45: a little above centre, so horizons and peaks keep their sky),
 * and able to {@link #setPan pan} through that spare room along the long axis for the Ken Burns drift. With bias 0.5
 * and no pan it is exactly CENTER_CROP. The picture always covers the view: a pan never shows an edge.
 */
final class CoverImageView extends ImageView {
    /** How far a full pan (+-1) moves from the bias, as a fraction of the spare room. */
    static final float PAN_RANGE = 0.3f;

    private final Matrix matrix = new Matrix();
    private float biasY = 0.5f, pan;

    CoverImageView(Context ctx) {
        super(ctx);
        setScaleType(ScaleType.MATRIX);
    }

    void setBias(float y) {
        biasY = y;
        update();
    }

    /** -1..1 along the picture's long spare axis (vertical for 4:3, horizontal for panoramas). */
    void setPan(float p) {
        pan = Math.max(-1f, Math.min(1f, p));
        update();
    }

    float pan() {
        return pan;
    }

    @Override
    protected boolean setFrame(int l, int t, int r, int b) {
        boolean changed = super.setFrame(l, t, r, b);
        update();
        return changed;
    }

    @Override
    public void setImageDrawable(Drawable d) {
        super.setImageDrawable(d);
        update();
    }

    private void update() {
        Drawable d = getDrawable();
        int vw = getWidth(), vh = getHeight();
        if (d == null || vw == 0 || vh == 0) return;
        int dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) {
            matrix.reset();
            setImageMatrix(matrix);
            return;
        }
        float s = Math.max(vw / (float) dw, vh / (float) dh);
        float slackX = dw * s - vw, slackY = dh * s - vh;
        boolean vertical = slackY >= slackX;
        float fx = clamp(0.5f + (vertical ? 0f : pan * PAN_RANGE));
        float fy = clamp(biasY + (vertical ? pan * PAN_RANGE : 0f));
        matrix.setScale(s, s);
        matrix.postTranslate(-slackX * fx, -slackY * fy);
        setImageMatrix(matrix);
    }

    private static float clamp(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
