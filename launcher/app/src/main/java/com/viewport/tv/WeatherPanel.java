package com.viewport.tv;

import static android.graphics.Paint.Align.*;
import static android.graphics.Shader.TileMode.CLAMP;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** A retained forecast overlay in TV design pixels, redrawn only for fresh data. */
final class WeatherPanel extends View {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final WeatherGlyphs icons = new WeatherGlyphs();
    private final Typeface thin, regular, medium;
    private final DateTimeFormatter hour, clock;
    private WeatherScene scene;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH);
    private static final int WHITE = 0xffffffff, SOFT = 0xd9ffffff;
    private boolean dark;
    private final boolean imperial;
    private Forecast f;

    /** The launcher clock preference also controls the two solar times. */
    WeatherPanel(Context context, String format, String units, Forecast forecast) {
        super(context);
        thin = UiFont.get(context, R.string.font_extralight);
        regular = UiFont.get(context, R.string.font_regular);
        medium = UiFont.get(context, R.string.font_medium);
        boolean use24 = ClockFormat.is24(context, format);
        clock = DateTimeFormatter.ofPattern(use24 ? "HH:mm" : "h:mm a", Locale.ENGLISH);
        hour = DateTimeFormatter.ofPattern(use24 ? "HH:mm" : "h a", Locale.ENGLISH);
        imperial = "F".equalsIgnoreCase(units);
        show(forecast);
    }

    private String deg(float t) {
        return Math.round(imperial ? t * 1.8f + 32 : t) + "°";
    }

    /** Update on the main thread after a successful provider read. */
    void show(Forecast forecast) {
        f = forecast;
        scene = f.scene;
        dark = scene.night;
        invalidate();
    }

    /** Runs only when the forecast changes; the sky animates on its own surface beneath this display list. */
    @Override
    protected void onDraw(Canvas c) {
        c.scale(getWidth() / 1920f, getHeight() / 1080f);
        hero(c);
        hourly(c);
        weekly(c);
        int footer = dark || scene == WeatherScene.STORM || scene == WeatherScene.RAIN ? SOFT : 0xff234b70;
        label(c, "Open-Meteo", 1820, 1036, 20, medium, RIGHT, footer);
    }

    /** Keep text on the same baselines across changes of units. */
    private void label(Canvas c, String s, float x, float y, float size, Typeface face, Paint.Align align, int color) {
        ink.setTypeface(face);
        ink.setTextAlign(align);
        ink.setTextSize(size);
        ink.setColor(color);
        c.drawText(s, x, y, ink);
    }

    /** Keep the light source in open sky to the right of the reading. */
    private void hero(Canvas c) {
        ink.setShadowLayer(14, 0, 3, 0x40062a50);
        label(c, f.dates[0].format(DATE), 110, 128, 37, regular, LEFT, WHITE);
        String reading = Integer.toString(Math.round(imperial ? f.temp * 1.8f + 32 : f.temp));
        float size = reading.length() > 2 ? 240 : 302;
        label(c, reading, 94, 399, size, thin, LEFT, WHITE);
        float edge = 94 + ink.measureText(reading);
        label(c, imperial ? "°F" : "°C", edge + 14, 399 - size * .52f, 83, regular, LEFT, WHITE);
        icons.draw(c, scene.code, !dark, 142, 479, 70);
        label(c, scene.title, 196, 498, 60, regular, LEFT, WHITE);
        label(
                c,
                "H " + deg(f.highs[0]) + "    L " + deg(f.lows[0]) + "     ·     Feels like " + deg(f.feels),
                112,
                567,
                35,
                regular,
                LEFT,
                WHITE);
        ink.clearShadowLayer();
    }

    /** Today's local solar events stay visible even when both fall outside the hourly window. */
    private void daylight(Canvas c) {
        LocalDateTime rise = f.sunrise, set = f.sunset;
        if (rise == null || set == null) return;
        long minutes = Duration.between(rise, set).toMinutes();
        if (minutes <= 0) return;
        fill.setColor(0x38ffffff);
        c.drawRect(139, 908, 1023, 909, fill);
        solarIcon(c, 167, 945, true);
        label(c, rise.format(clock), 204, 954, 29, regular, LEFT, WHITE);
        label(c, minutes / 60 + " h " + minutes % 60 + " m of daylight", 581, 954, 27, regular, CENTER, SOFT);
        label(c, set.format(clock), 1020, 954, 29, regular, RIGHT, WHITE);
        solarIcon(c, 1020 - ink.measureText(set.format(clock)) - 36, 945, false);
    }

    /** An arrow above a half-disc distinguishes the two events without extra labels. */
    private void solarIcon(Canvas c, float x, float y, boolean rise) {
        fill.setColor(rise ? 0xffffdf84 : 0xffffb080);
        c.drawArc(x - 14, y - 7, x + 14, y + 21, 180, 180, true, fill);
        fill.setStrokeWidth(2.8f);
        fill.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x - 21, y + 11, x + 21, y + 11, fill);
        float tip = y + (rise ? -23 : -10), base = y + (rise ? -16 : -17);
        c.drawLine(x, y - 10, x, y - 23, fill);
        c.drawLine(x - 7, base, x, tip, fill);
        c.drawLine(x + 7, base, x, tip, fill);
        fill.setStrokeCap(Paint.Cap.BUTT);
    }

    /** A shallow highlight follows the inside of the rim independently of the sky tint. */
    private void glass(Canvas c, float l, float t, float r, float b) {
        fill.setStyle(Paint.Style.FILL);
        fill.setAlpha(255);
        fill.setShader(
                new LinearGradient(l, t, l, b, dark ? 0x99364064 : 0x99326698, dark ? 0xbc141b38 : 0xb51b4d7a, CLAMP));
        c.drawRoundRect(l, t, r, b, 42, 42, fill);
        fill.setShader(new LinearGradient(l, t, l, t + 30, 0x24ffffff, 0x00ffffff, CLAMP));
        c.drawRoundRect(l + 1, t + 1, r - 1, b - 1, 41, 41, fill);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(1.7f);
        fill.setShader(new LinearGradient(
                l,
                t,
                l,
                b,
                new int[] {0x99ffffff, 0x32ffffff, 0x16ffffff, 0x40ffffff},
                new float[] {0, .12f, .85f, 1},
                CLAMP));
        c.drawRoundRect(l, t, r, b, 42, 42, fill);
        fill.setShader(null);
        fill.setStyle(Paint.Style.FILL);
    }

    /** The seven samples span twelve hours. A minimum vertical domain keeps small changes quiet. */
    private void hourly(Canvas c) {
        glass(c, 92, 627, 1070, 982);
        float lo = f.temp, hi = f.temp;
        for (int i = 1; i < 7; i++) {
            lo = Math.min(lo, f.hourly[i]);
            hi = Math.max(hi, f.hourly[i]);
        }
        Path path = new Path();
        float last = 0;
        float[] ys = new float[7];
        for (int i = 0; i < 7; i++) {
            float x = 176 + i * 135;
            float temp = f.hourly[i];
            float y = ys[i] = 803 - (temp - (lo + hi) * .5f) * 53 / Math.max(6, hi - lo);
            if (i == 0) path.moveTo(x, y);
            else path.cubicTo(x - 78, last, x - 57, y, x, y);
            last = y;
            String time = i == 0 ? "Now" : f.hours[i].format(hour);
            label(c, time, x, 683, 29, i == 0 ? medium : regular, CENTER, i == 0 ? WHITE : SOFT);
            icons.draw(c, f.hourlyCodes[i], f.daylight[i], x, 731, 49);
            label(c, deg(temp), x, 884, 38, regular, CENTER, WHITE);
        }
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(3);
        fill.setColor(dark ? 0xffadd5ff : 0xffffe092);
        c.drawPath(path, fill);
        fill.setStyle(Paint.Style.FILL);
        path.lineTo(986, 851);
        path.lineTo(176, 851);
        fill.setAlpha(255);
        fill.setShader(new LinearGradient(0, 770, 0, 851, dark ? 0x48add5ff : 0x48ffe092, 0x00ffffff, CLAMP));
        c.drawPath(path, fill);
        fill.setShader(null);
        fill.setColor(WHITE);
        for (int i = 0; i < 7; i++) c.drawCircle(176 + 135 * i, ys[i], i == 0 ? 8 : 5, fill);
        daylight(c);
    }

    /** One continuous colour scale makes identical temperatures line up across the week. */
    private void weekly(Canvas c) {
        glass(c, 1110, 92, 1828, 982);
        ink.setLetterSpacing(.09f);
        label(c, "7-DAY FORECAST", 1161, 161, 25, medium, LEFT, SOFT);
        ink.setLetterSpacing(0);
        float min = f.temp, max = f.temp;
        for (int i = 0; i < 7; i++) {
            min = Math.min(min, f.lows[i]);
            max = Math.max(max, f.highs[i]);
        }
        float left = 1478, right = 1688, scale = (right - left) / Math.max(1, max - min);
        Shader spectrum = new LinearGradient(
                left, 0, right, 0, new int[] {0xff73d8ff, 0xff6ce7d0, 0xfff5e679, 0xffffad57}, null, CLAMP);
        for (int i = 0; i < 7; i++) {
            float y = 247 + i * 104;
            fill.setColor(0x2affffff);
            c.drawRect(1160, y - 52, 1778, y - 51, fill);
            label(
                    c,
                    i == 0 ? "Today" : f.dates[i].format(DAY),
                    1160,
                    y + 11,
                    34,
                    i == 0 ? medium : regular,
                    LEFT,
                    WHITE);
            boolean rain = i > 0 && f.rain[i] >= 20;
            icons.draw(c, f.dailyCodes[i], true, 1331, y - (rain ? 12 : 0), 52);
            if (rain) label(c, f.rain[i] + "%", 1331, y + 35, 22, medium, CENTER, 0xffa5e6ff);
            label(c, deg(f.lows[i]), left - 24, y + 11, 33, regular, RIGHT, SOFT);
            label(c, deg(f.highs[i]), right + 24, y + 11, 33, medium, LEFT, WHITE);
            fill.setColor(0x32ffffff);
            c.drawRoundRect(left - 6, y - 6, right + 6, y + 6, 6, 6, fill);
            fill.setAlpha(255);
            fill.setShader(spectrum);
            c.drawRoundRect(
                    left + scale * (f.lows[i] - min) - 6,
                    y - 6,
                    left + scale * (f.highs[i] - min) + 6,
                    y + 6,
                    6,
                    6,
                    fill);
            fill.setShader(null);
            if (i == 0) {
                float x = left + scale * (f.temp - min);
                fill.setColor(0xff254465);
                c.drawCircle(x, y, 12, fill);
                fill.setColor(WHITE);
                c.drawCircle(x, y, 8, fill);
            }
        }
    }
}
