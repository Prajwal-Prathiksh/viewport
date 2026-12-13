package com.viewport.tv;

import android.content.Context;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextClock;

/** clock_format: "12" or "24" makes the launcher's clocks use that format whatever the TV is set to; else the TV's. */
final class ClockFormat {
    private ClockFormat() {}

    /** Every TextClock under root: its 12- and 24-hour patterns become the chosen one's (the AM/PM clock follows). */
    static void apply(View root, String mode) {
        if (root instanceof TextClock) {
            TextClock c = (TextClock) root;
            // The clock's own patterns, kept the first time, so the Settings panel can switch back and forth.
            Object kept = c.getTag(R.id.clock_patterns);
            CharSequence[] own = kept instanceof CharSequence[]
                    ? (CharSequence[]) kept
                    : new CharSequence[] {c.getFormat12Hour(), c.getFormat24Hour()};
            if (!"12".equals(mode) && !"24".equals(mode)) {
                if (kept == null) return;
                c.setFormat12Hour(own[0]);
                c.setFormat24Hour(own[1]);
                return;
            }
            c.setTag(R.id.clock_patterns, own);
            CharSequence f = "12".equals(mode) ? own[0] : own[1];
            c.setFormat12Hour(f);
            c.setFormat24Hour(f);
        } else if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) apply(g.getChildAt(i), mode);
        }
    }

    static boolean is24(Context ctx, String mode) {
        return "24".equals(mode) || !"12".equals(mode) && DateFormat.is24HourFormat(ctx);
    }
}
