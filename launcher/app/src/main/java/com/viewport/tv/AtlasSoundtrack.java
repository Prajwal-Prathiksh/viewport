package com.viewport.tv;

import android.content.Context;
import android.graphics.*;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/** Main-thread media overlay. No render loop or audio capture is needed for track changes. */
final class AtlasSoundtrack {
    final NowPlaying sessions;
    final TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    final Typeface serif = Typeface.create("serif", Typeface.NORMAL);
    final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    final int ice = 0xffaffff3, white = 0xfff9fbff;
    final View hud;
    NowPlaying.Track current;
    long since;

    AtlasSoundtrack(Context context, View view) {
        hud = view;
        sessions = new NowPlaying(context, 0);
        sessions.addListener(hud::postInvalidateOnAnimation);
    }

    void start() {
        sessions.start();
    }

    void stop() {
        sessions.stop();
    }

    void close() {
        sessions.close();
    }

    /** Fit long track credits under the globe, including scripts with wide glyphs. */
    void line(
            Canvas c,
            String value,
            float x,
            float y,
            float size,
            int width,
            int color,
            Typeface font,
            Paint.Align align) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setTextAlign(align);
        p.setTextSize(size);
        p.setTypeface(font);
        p.setLetterSpacing(font == serif ? -.02f : .025f);
        p.setShadowLayer(8, 0, 2, 0xff030619);
        c.drawText(
                TextUtils.ellipsize(value, p, width, TextUtils.TruncateAt.END).toString(), x, y, p);
        p.clearShadowLayer();
    }

    void ring(Canvas c, float x, float y, float r, int color, float width) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(color);
        c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.FILL);
    }
    /** Clip only the image, leaving the border outside the cover. */
    void cover(Canvas c, float x, float y, float size, float radius) {
        RectF box = new RectF(x, y, x + size, y + size);
        Path path = new Path();
        path.addRoundRect(box, radius, radius, Path.Direction.CW);
        c.save();
        c.clipPath(path);
        p.setColor(white);
        if (current.art != null) c.drawBitmap(current.art, null, box, p);
        else {
            p.setShader(new LinearGradient(x, y, x + size, y + size, 0xff217e96, 0xff582994, Shader.TileMode.CLAMP));
            c.drawRect(box, p);
            line(c, "♫", x + size / 2, y + size * .69f, (int) (size * .56), 130, white, medium, Paint.Align.CENTER);
        }
        c.restore();
    }
    /** Fade in a new track without touching the tour clock. */
    void draw(Canvas c) {
        NowPlaying.Track song = sessions.track();
        if (song == null || !sessions.playing()) {
            current = null;
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (song != current) {
            since = now;
            current = song;
        }
        float a = Math.min(1, (now - since) / 420f);
        int save = c.save();
        if (a < 1) {
            c.saveLayerAlpha(0, 0, 680, 180, (int) (a * 255));
            c.translate(0, 14 * (1 - a) * (1 - a));
            hud.postInvalidateOnAnimation();
        }
        c.translate(52, 34);
        c.save();
        c.scale(.63f, .63f);
        // Soft highlights on pressed vinyl, with a small crop of the sleeve as the label.
        p.setShader(new SweepGradient(
                143,
                70,
                new int[] {0xff090b16, 0xff313b50, 0xff10131f, 0xff050612, 0xff414056, 0xff090b16},
                new float[] {0, .14f, .24f, .56f, .67f, 1}));
        p.setColor(white);
        c.drawCircle(143, 70, 69, p);
        p.setShader(null);
        for (int r = 29; r < 68; r += 3) ring(c, 143, 70, r, 0x66000009, 1);
        ring(c, 143, 70, 69, 0x7cabc8db, 1.4f);
        cover(c, 119, 46, 48, 24);
        p.setColor(0xff070915);
        c.drawCircle(143, 70, 4, p);
        c.save();
        c.rotate(-5, 70, 70);
        cover(c, 0, 0, 140, 2);
        c.restore();
        c.restore();
        // Centre the two baselines using the outer font metrics, including descenders.
        boolean solo = song.artist.isEmpty();
        p.setTypeface(serif);
        p.setTextSize(27);
        float top = p.ascent();
        if (!solo) {
            p.setTypeface(Typeface.DEFAULT);
            p.setTextSize(17.2f);
        }
        float gap = solo ? 0 : 26;
        float y = 70 * .63f - (top + gap + p.descent()) / 2;
        line(c, song.title, 153, y, 27, 406, white, serif, Paint.Align.LEFT);
        if (!solo) line(c, song.artist, 154, y + gap, 17.2f, 406, 0xffced5e9, Typeface.DEFAULT, Paint.Align.LEFT);
        c.restoreToCount(save);
    }
}
