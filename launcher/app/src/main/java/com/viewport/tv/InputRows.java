package com.viewport.tv;

import android.content.Context;
import android.media.tv.TvInputInfo;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;

/** Inputs list extras for the fork: input_labels' tag and device line, and the AirPlay receiver's row. */
final class InputRows {
    private InputRows() {}

    /** "HDMI 4" + tag "eARC" -> "HDMI 4 · eARC". */
    static String withTag(String title, String[] label) {
        return label == null || label[0].isEmpty() ? title : title + " · " + label[0];
    }

    static boolean isAirPlay(TvInputInfo info) {
        String id = info.getId() == null ? "" : info.getId().toLowerCase(Locale.ROOT);
        return id.contains("airplay");
    }

    /** The first AirPlay input the TV lists that is not hidden, or null. */
    static TvInputInfo airPlay(Context ctx, List<TvInputInfo> inputs) {
        for (TvInputInfo info : inputs) {
            if (isAirPlay(info) && !info.isHidden(ctx)) return info;
        }
        return null;
    }

    /**
     * A quieter second line under an item_input row's title (the device on the port, or a hint). The row grows to fit
     * and keeps the title's focus colours: the line uses pill_text_mid and follows the row's state.
     */
    static void addSubtitle(View row, String text) {
        if (text == null || text.isEmpty()) return;
        TextView title = row.findViewById(R.id.title);
        ViewGroup parent = (ViewGroup) title.getParent();
        int index = parent.indexOfChild(title);
        LinearLayout.LayoutParams titleLp = (LinearLayout.LayoutParams) title.getLayoutParams();
        parent.removeView(title);
        Context ctx = row.getContext();
        float density = ctx.getResources().getDisplayMetrics().density;
        LinearLayout column = new LinearLayout(ctx);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_VERTICAL);
        column.setDuplicateParentStateEnabled(true);
        column.addView(
                title,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView sub = new TextView(ctx);
        sub.setText(text);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        // A colour selector kept in drawable/ (the layouts use it as @drawable/ too); getColorStateList reads it fine.
        //noinspection ResourceType
        sub.setTextColor(ctx.getColorStateList(R.drawable.pill_text_mid));
        sub.setDuplicateParentStateEnabled(true);
        sub.setLetterSpacing(0.02f);
        try {
            sub.setTypeface(UiFont.get(ctx, R.string.font_regular));
        } catch (Exception ignored) {
            // system font
        }
        LinearLayout.LayoutParams subLp =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Math.round(2 * density);
        column.addView(sub, subLp);
        parent.addView(column, index, titleLp);
        ViewGroup.LayoutParams rowLp = row.getLayoutParams();
        rowLp.height = Math.round(56 * density);
        row.setLayoutParams(rowLp);
    }
}
