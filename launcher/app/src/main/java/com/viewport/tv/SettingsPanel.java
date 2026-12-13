package com.viewport.tv;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * launcher_settings_dock: the dock's settings panel, a glass list like Inputs. Appearance (Day, Night, Auto with its
 * next switch), the clock's 12 or 24 hours, °C or °F, and the city for sunrise and sunset: searched offline in
 * {@link Cities}, the preset, or a typed latitude and longitude. Every pick applies at once and is kept in
 * {@link HomePrefs}. A last row opens the TV's own Settings. Under the list, an inlay in the icon's artwork shows the name and installed version. Back from
 * the city page goes back to the list; Back from the list closes it.
 */
final class SettingsPanel {
    interface Host {
        /** The popup for {@code panel} (MainActivity.glassPopup). */
        PopupWindow popup(View panel, int width);
        /** Shows it rising from the dock button (MainActivity.riseFrom). */
        void show(PopupWindow popup, View panel, View anchor);
        /** Where the panel's bottom edge goes, in window coordinates: just above the dock (MainActivity.riseBottom). */
        int bottom(View anchor);

        void appearanceChanged();

        void clockChanged(String format);

        void unitsChanged(String units);

        void cityChanged();
        /** The panel closed (the host forgets its open popup). */
        void closed();
        /** The TV's own Settings, from the panel's last row; the panel has closed. */
        void systemSettings();
    }

    private static final int RESULTS = 6;
    private static volatile Cities cities;
    private static final ExecutorService loader = Executors.newSingleThreadExecutor();

    private final Context ctx;
    private final HomePrefs prefs;
    private final Look look;
    private final Host host;
    private final float density;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private PopupWindow popup;
    private Frame panel;
    private LinearLayout rows;
    private View anchor;
    private boolean cityPage;
    private final Look.Listener restyle = l -> style();

    SettingsPanel(Context ctx, HomePrefs prefs, Look look, Host host) {
        this.ctx = ctx;
        this.prefs = prefs;
        this.look = look;
        this.host = host;
        density = ctx.getResources().getDisplayMetrics().density;
    }

    /** The panel's outer view: Back on the city page returns to the list (before the popup's own Back closes it). */
    private final class Frame extends FrameLayout {
        Frame(Context c) {
            super(c);
        }

        @Override
        public boolean dispatchKeyEventPreIme(KeyEvent e) {
            if (cityPage && e.getKeyCode() == KeyEvent.KEYCODE_BACK && !(findFocus() instanceof EditText)) {
                if (e.getAction() == KeyEvent.ACTION_UP) showMain(R.id.ls_city_row);
                return true;
            }
            return super.dispatchKeyEventPreIme(e);
        }
    }

    void open(View from) {
        anchor = from;
        panel = new Frame(ctx);
        View inner = LayoutInflater.from(ctx).inflate(R.layout.popup_inputs, panel, false);
        panel.addView(inner);
        rows = inner.findViewById(R.id.rows);
        popup = host.popup(panel, dp(340));
        popup.setOnDismissListener(chain(popup));
        look.add(restyle);
        build();
        host.show(popup, panel, anchor);
        focusFirst(0);
    }

    /** Keeps the host's own dismiss listener (glassPopup clears openPopup) and adds ours. */
    private PopupWindow.OnDismissListener chain(PopupWindow p) {
        return () -> {
            look.remove(restyle);
            host.closed();
            if (anchor != null) anchor.requestFocus();
        };
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    private void style() {
        View inner = panel.getChildAt(0);
        look.glassPanel(inner, density);
        for (int i = 0; i < rows.getChildCount(); i++) {
            View r = rows.getChildAt(i);
            if ("about".equals(r.getTag(R.id.look_glass))) continue; // the footer keeps the artwork's own colours
            if (r.getTag(R.id.look_glass) instanceof String) { // a plain line of text
                ((TextView) r).setTextColor(look.text(0x73FFFFFF));
            } else if (r instanceof EditText) {
                EditText e = (EditText) r;
                e.setTextColor(look.text(0xF2FFFFFF));
                e.setHintTextColor(look.text(0x73FFFFFF));
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                bg.setCornerRadius(13 * density);
                bg.setColor(look.text(0x14FFFFFF));
                bg.setStroke(Math.max(1, dp(1)), e.hasFocus() ? look.focusRim : look.glassRim);
                e.setBackground(bg);
            } else if (r.findViewById(R.id.title) != null) {
                look.glassRow(r, density);
            } else {
                r.setBackgroundColor(look.text(0x1FFFFFFF)); // a separator
            }
        }
    }

    // ---- the list -------------------------------------------------------------------------------

    private void build() {
        cityPage = false;
        rows.removeAllViews();
        row(R.id.ls_appearance_row, R.drawable.ic_contrast, R.string.ls_appearance, appearanceStatus(), v -> {
            String a = prefs.appearance();
            prefs.setAppearance(Look.DAY.equals(a) ? Look.NIGHT : Look.NIGHT.equals(a) ? Look.AUTO : Look.DAY);
            host.appearanceChanged();
            status(v, appearanceStatus());
        });
        row(R.id.ls_clock_row, R.drawable.ic_schedule, R.string.ls_clock, clockStatus(), v -> {
            String f = ClockFormat.is24(ctx, prefs.clockFormat()) ? "12" : "24";
            prefs.setClockFormat(f);
            host.clockChanged(f);
            status(v, clockStatus());
            refreshStatus(R.id.ls_appearance_row, appearanceStatus()); // its time follows the clock
        });
        row(R.id.ls_units_row, R.drawable.ic_thermostat, R.string.ls_temperature, unitsStatus(), v -> {
            String u = "F".equals(prefs.units()) ? "C" : "F";
            prefs.setUnits(u);
            host.unitsChanged(u);
            status(v, unitsStatus());
        });
        row(R.id.ls_city_row, R.drawable.ic_place, R.string.ls_city, prefs.cityName(), v -> showCity());
        row(R.id.ls_tv_settings_row, R.drawable.ic_settings, R.string.home_tv_settings, "", v -> {
            popup.dismiss();
            host.systemSettings();
        });
        about();
        style();
    }

    /**
     * The list's footer: an inlay in the icon's navy (res/drawable-nodpi/about_inlay.jpg, the Cupola window glowing
     * at its left, cut from launcher/art/viewport-icon.png) under {@link StarfieldView}'s twinkling Leo, the
     * name in thin type, and the version as a sunrise: a horizon hairline running into a small gold sun, then v and
     * the installed versionName. Its colours are the artwork's, so they stay the same by Day and Night. Not
     * focusable, so the remote never stops on it.
     */
    private void about() {
        FrameLayout inlay = new FrameLayout(ctx);
        inlay.setFocusable(false);
        inlay.setTag(R.id.look_glass, "about");
        float radius = 14 * density;
        inlay.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        inlay.setClipToOutline(true);
        android.graphics.drawable.GradientDrawable rim = new android.graphics.drawable.GradientDrawable();
        rim.setCornerRadius(radius);
        rim.setStroke(Math.max(1, dp(0.75f)), 0x40B4AAFF); // a faint violet glass edge, the frame's colour
        inlay.setForeground(rim);

        ImageView art = new ImageView(ctx);
        art.setImageResource(R.drawable.about_inlay);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        inlay.addView(
                art,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Leo sits at the right end; no star lands on the text block (84..210dp across, 10..56dp down).
        inlay.addView(
                new StarfieldView(ctx, 84, 210, 10, 56),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout text = new LinearLayout(ctx);
        text.setOrientation(LinearLayout.VERTICAL);
        // The block takes all the width right of the window: wrapped to its content, the thin face measured short
        // and the name lost its last letters.
        FrameLayout.LayoutParams textLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
        textLp.setMarginStart(dp(84)); // clear of the window, which fills the inlay's left 72dp
        textLp.setMarginEnd(dp(12));
        TextView name = new TextView(ctx);
        name.setText(R.string.app_name);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        name.setTypeface(UiFont.get(ctx, R.string.font_extralight));
        name.setLetterSpacing(0.03f);
        name.setTextColor(0xFFF2F0FF);
        name.setIncludeFontPadding(false);
        name.setSingleLine(true);
        text.addView(name);

        LinearLayout sunrise = new LinearLayout(ctx);
        sunrise.setOrientation(LinearLayout.HORIZONTAL);
        sunrise.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams sunriseLp =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sunriseLp.topMargin = dp(7);
        View horizon = new View(ctx);
        horizon.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, new int[] {0x0098C8FF, 0xB398C8FF}));
        sunrise.addView(horizon, new LinearLayout.LayoutParams(dp(30), Math.max(1, dp(0.75f))));
        View sun = new View(ctx);
        android.graphics.drawable.GradientDrawable sunDot = new android.graphics.drawable.GradientDrawable();
        sunDot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        sunDot.setColor(0xFFFFD9A8);
        sun.setBackground(sunDot);
        LinearLayout.LayoutParams sunLp = new LinearLayout.LayoutParams(dp(5), dp(5));
        sunLp.setMarginStart(dp(4));
        sunrise.addView(sun, sunLp);
        TextView version = new TextView(ctx);
        version.setText(ctx.getString(R.string.ls_version, versionName()));
        version.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        version.setTypeface(UiFont.get(ctx, R.string.font_regular));
        version.setLetterSpacing(0.18f);
        version.setTextColor(0xFFFFD9A8);
        version.setIncludeFontPadding(false);
        LinearLayout.LayoutParams versionLp =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        versionLp.setMarginStart(dp(8));
        sunrise.addView(version, versionLp);
        text.addView(sunrise, sunriseLp);
        inlay.addView(text, textLp);

        // 66dp keeps the whole panel between the dock and the Now playing card on a 1080p screen, with the same gap
        // to each.
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(66));
        lp.setMargins(dp(2), dp(6), dp(2), dp(2));
        rows.addView(inlay, lp);
    }

    /** The installed versionName (app/build.gradle), or empty if the package manager can't say. */
    private String versionName() {
        try {
            String v = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
            return v == null ? "" : v;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    private String appearanceStatus() {
        String a = prefs.appearance();
        if (Look.DAY.equals(a)) return ctx.getString(R.string.ls_day);
        if (Look.NIGHT.equals(a)) return ctx.getString(R.string.ls_night);
        GalleryTone sun = new GalleryTone(GalleryTone.AUTO, 0, 0, 0, prefs.lat(), prefs.lon());
        ZonedDateTime now = ZonedDateTime.now();
        ZonedDateTime next = sun.nextSwitch(now);
        if (next == null) return ctx.getString(R.string.ls_auto);
        boolean night = sun.night(now);
        String time = next.format(DateTimeFormatter.ofPattern(
                ClockFormat.is24(ctx, prefs.clockFormat()) ? "HH:mm" : "h:mm a", Locale.getDefault()));
        return ctx.getString(R.string.ls_auto) + " · "
                + ctx.getString(night ? R.string.ls_day_from : R.string.ls_night_from, time);
    }

    private String clockStatus() {
        return ctx.getString(ClockFormat.is24(ctx, prefs.clockFormat()) ? R.string.ls_clock_24 : R.string.ls_clock_12);
    }

    private String unitsStatus() {
        return ctx.getString("F".equals(prefs.units()) ? R.string.ls_fahrenheit : R.string.ls_celsius);
    }

    private void showMain(int focusId) {
        build();
        relayout();
        View f = rows.findViewById(focusId);
        if (f != null) f.requestFocus();
        else focusFirst(0);
    }

    // ---- the city page --------------------------------------------------------------------------

    private EditText search;
    private boolean coordsMode;
    private final LinearLayout.LayoutParams fieldLp =
            new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);

    private void showCity() {
        cityPage = true;
        coordsMode = false;
        rows.removeAllViews();
        search = new EditText(ctx);
        search.setSingleLine(true);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        search.setHint(R.string.ls_search_hint);
        search.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setPadding(dp(14), dp(10), dp(14), dp(10));
        search.setOnFocusChangeListener((v, has) -> style());
        fieldLp.setMargins(dp(4), dp(4), dp(4), dp(6));
        rows.addView(search, fieldLp);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void afterTextChanged(Editable s) {
                results(s.toString());
            }
        });
        search.setOnEditorActionListener((v, id, e) -> {
            // Done closes the keyboard and leaves the remote in the panel, on the first match.
            hideKeyboard(v);
            if (coordsMode) takeCoords(v.getText().toString());
            else focusFirst(1);
            return true;
        });
        results("");
        if (cities == null) {
            loader.execute(() -> {
                try {
                    cities = Cities.open(ctx.getAssets());
                } catch (Exception e) {
                    android.util.Log.w("Viewport", "cities: " + e);
                }
                handler.post(() -> {
                    if (cityPage && search != null) results(search.getText().toString());
                });
            });
        }
        focusFirst(1);
    }

    /**
     * Under the field: the matches (or the current city, the preset and the typed-coordinates row), then the credit.
     * Typing coordinates shows only the credit: the field's hint is the example.
     */
    private void results(String typed) {
        while (rows.getChildCount() > 1) rows.removeViewAt(1);
        if (coordsMode) {
            // The field's own hint already shows the example: nothing under it but the credit.
        } else if (typed.trim().isEmpty()) {
            row(
                    View.NO_ID,
                    R.drawable.ic_place,
                    prefs.cityName(),
                    ctx.getString(R.string.ls_current),
                    v -> showMain(R.id.ls_city_row));
            if (!HomePrefs.PRESET_NAME.equals(prefs.cityName())) {
                row(
                        View.NO_ID,
                        R.drawable.ic_place,
                        HomePrefs.PRESET_NAME,
                        ctx.getString(R.string.ls_preset),
                        v -> pick(HomePrefs.PRESET_NAME, HomePrefs.PRESET_LAT, HomePrefs.PRESET_LON));
            }
        } else {
            Cities c = cities;
            List<Cities.City> found = c == null ? java.util.Collections.emptyList() : c.search(typed, RESULTS);
            for (Cities.City city : found) {
                row(
                        View.NO_ID,
                        R.drawable.ic_place,
                        city.label(),
                        Cities.coords(city.lat, city.lon),
                        v -> pick(city.label(), city.lat, city.lon));
            }
            if (found.isEmpty() && c != null) line(ctx.getString(R.string.ls_no_match));
        }
        if (!coordsMode) {
            row(View.NO_ID, R.drawable.ic_edit, ctx.getString(R.string.ls_manual), "", v -> {
                coordsMode = true;
                search.setText("");
                search.setHint(R.string.ls_coords_hint);
                search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                search.requestFocus();
                results("");
            });
        }
        line(Cities.CREDIT);
        style();
        relayout();
    }

    private void takeCoords(String typed) {
        double[] ll = Cities.parseLatLon(typed);
        if (ll == null) {
            search.setError(ctx.getString(R.string.ls_bad_coords));
            return;
        }
        pick(Cities.coords(ll[0], ll[1]), ll[0], ll[1]);
    }

    private void pick(String name, double lat, double lon) {
        prefs.setCity(name, lat, lon);
        host.cityChanged();
        showMain(R.id.ls_city_row);
    }

    // ---- rows -----------------------------------------------------------------------------------

    private void row(int id, int icon, int title, String status, View.OnClickListener click) {
        row(id, icon, ctx.getString(title), status, click);
    }

    private void row(int id, int icon, String title, String status, View.OnClickListener click) {
        View r = LayoutInflater.from(ctx).inflate(R.layout.item_input, rows, false);
        if (id != View.NO_ID) r.setId(id);
        ((ImageView) r.findViewById(R.id.icon)).setImageResource(icon);
        TextView t = r.findViewById(R.id.title);
        t.setText(title);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.findViewById(R.id.dot).setVisibility(View.GONE);
        status(r, status);
        r.setOnClickListener(click);
        rows.addView(r);
    }

    private static void status(View row, String s) {
        TextView st = row.findViewById(R.id.status);
        st.setText(s);
        st.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void refreshStatus(int id, String s) {
        View r = rows.findViewById(id);
        if (r != null) status(r, s);
    }

    private void line(String s) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        t.setPadding(dp(12), dp(8), dp(12), dp(6));
        t.setTag(R.id.look_glass, "line");
        rows.addView(t);
    }

    private void hideKeyboard(View v) {
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    private void focusFirst(int from) {
        for (int i = from; i < rows.getChildCount(); i++) {
            View c = rows.getChildAt(i);
            if (c.isFocusable() && c.getVisibility() == View.VISIBLE) {
                c.requestFocus();
                return;
            }
        }
    }

    /** The panel grows upward from the button: keep its bottom where it was as rows come and go. */
    private void relayout() {
        if (popup == null || !popup.isShowing()) return;
        panel.measure(
                View.MeasureSpec.makeMeasureSpec(popup.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.UNSPECIFIED);
        int[] xy = new int[2];
        anchor.getLocationInWindow(xy);
        int y = Math.max(0, host.bottom(anchor) - panel.getMeasuredHeight());
        int x = Math.max(0, xy[0] + anchor.getWidth() - popup.getWidth());
        popup.update(x, y, popup.getWidth(), panel.getMeasuredHeight());
    }
}
