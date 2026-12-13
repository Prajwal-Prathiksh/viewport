package com.viewport.tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.widget.Toast;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The apps in Home's dock, from the theme's {@code dock_apps}, with their names ({@code app_labels} over the app's
 * own) and day and night marks. A mark comes from {@code assets/logos/} (see launcher/art/LOGOS.md) or, failing
 * that, is the app's banner in a rounded frame. An entry whose app is missing is left out, unless a
 * {@code launch_actions} input stands in for it (the Blu-ray player on an HDMI port). Built on the main thread
 * in onCreate: a handful of package lookups and small PNGs.
 */
final class DockApps {
    /** Logo box, in design pixels. */
    static final int LOGO_W = 150, LOGO_H = 126;
    /** Dock slots the design has room for. */
    static final int MAX = 6;

    /** Bounds of a resting logo's ink, in design pixels: a wide wordmark and a square icon read the same size. */
    private static final float INK_MAX_W = 96, INK_MAX_H = 52, INK_AREA = 3000;

    /** One dock entry. {@code logos[0]} is the Day mark, {@code logos[1]} the Night one. */
    static final class App {
        final String pkg, label;
        final Bitmap[] logos;
        final ComponentName component;
        final boolean leanback;
        /** The night mark's visible ink as fractions of the bitmap: left, top, right, bottom. */
        final float[] ink;
        /** The ink's width at rest, in design pixels, after {@link #INK_MAX_W}, {@link #INK_MAX_H} and the area cap. */
        final float inkWidth;

        App(String pkg, String label, Bitmap[] logos, ComponentName component, boolean leanback) {
            this.pkg = pkg;
            this.label = label;
            this.logos = logos;
            this.component = component;
            this.leanback = leanback;
            ink = ink(logos[1]);
            float w = (ink[2] - ink[0]) * LOGO_W, h = (ink[3] - ink[1]) * LOGO_H;
            float k = Math.min(Math.min(INK_MAX_W / w, INK_MAX_H / h), (float) Math.sqrt(INK_AREA / (w * h)));
            inkWidth = w * k;
        }
    }

    /** Scans the alpha channel for the mark's bounding box; the asset logos carry wide transparent margins. */
    static float[] ink(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int l = w, t = h, r = -1, btm = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((px[y * w + x] >>> 24) < 24) continue;
                if (x < l) l = x;
                if (x > r) r = x;
                if (y < t) t = y;
                if (y > btm) btm = y;
            }
        }
        if (r < l || btm < t) return new float[] {0, 0, 1, 1};
        return new float[] {l / (float) w, t / (float) h, (r + 1) / (float) w, (btm + 1) / (float) h};
    }

    private DockApps() {}

    static List<App> load(Context ctx, Config cfg) {
        PackageManager pm = ctx.getPackageManager();
        List<App> out = new ArrayList<>();
        for (String pkg : cfg.dockApps) {
            if (out.size() == MAX) break;
            if (pkg == null || pkg.isEmpty() || pkg.equals(ctx.getPackageName())) continue;
            String action = cfg.launchActions.get(pkg);
            boolean input = LaunchActions.inputId(action) != null;
            ResolveInfo ri = resolve(pm, pkg);
            if (ri == null && !input) continue;
            String label = cfg.appLabels.get(pkg);
            if (label == null || label.isEmpty()) {
                label = ri == null ? pkg : AppLabels.clean(String.valueOf(ri.loadLabel(pm)), pkg);
            }
            String bannerName = cfg.appBanners.get(pkg);
            Bitmap[] logos = logos(ctx, bannerName != null ? bannerName : pkg);
            if (logos == null && bannerName != null) logos = logos(ctx, pkg);
            if (logos == null) logos = framed(ctx, banner(ctx, pm, ri, bannerName));
            ComponentName component =
                    ri == null ? null : new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
            boolean leanback = ri != null && pm.getLeanbackLaunchIntentForPackage(pkg) != null;
            for (Bitmap b : logos) b.prepareToDraw(); // the dock's first frame shouldn't upload them
            out.add(new App(pkg, label, logos, component, leanback));
        }
        return out;
    }

    /** The app's TV entry, else its phone entry, else null for a missing or disabled app. */
    private static ResolveInfo resolve(PackageManager pm, String pkg) {
        for (String category : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(pkg);
            List<ResolveInfo> list = pm.queryIntentActivities(i, 0);
            if (!list.isEmpty()) return list.get(0);
        }
        return null;
    }

    private static Bitmap[] logos(Context ctx, String key) {
        Bitmap day = asset(ctx, "logos/" + key + "-day.png");
        if (day == null) return null;
        Bitmap night = asset(ctx, "logos/" + key + "-night.png");
        return new Bitmap[] {day, night != null ? night : day};
    }

    private static Bitmap asset(Context ctx, String path) {
        try (InputStream in = ctx.getAssets().open(path)) {
            return BitmapFactory.decodeStream(in);
        } catch (IOException e) {
            return null;
        }
    }

    /** The app's banner (or a bundled {@code banner_*} named in app_banners), or its icon when it has none. */
    private static Drawable banner(Context ctx, PackageManager pm, ResolveInfo ri, String bundled) {
        if (bundled != null && bundled.startsWith("banner_")) {
            int id = ctx.getResources().getIdentifier(bundled, "drawable", ctx.getPackageName());
            if (id != 0) return ctx.getDrawable(id);
        }
        if (ri == null) return null;
        ActivityInfo ai = ri.activityInfo;
        int id = ai.banner != 0 ? ai.banner : ai.applicationInfo.banner;
        if (id != 0) {
            try {
                Resources res = pm.getResourcesForApplication(ai.applicationInfo);
                Drawable d = res.getDrawableForDensity(id, DisplayMetrics.DENSITY_XHIGH, null);
                if (d != null) return d;
            } catch (PackageManager.NameNotFoundException | Resources.NotFoundException ignored) {
            }
        }
        return ai.loadIcon(pm);
    }

    /** A banner in a 142×80 rounded frame centred in the logo box; the same picture by Day and Night. */
    private static Bitmap[] framed(Context ctx, Drawable d) {
        Bitmap b = Bitmap.createBitmap(LOGO_W, LOGO_H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Path clip = new Path();
        clip.addRoundRect(4, 23, 146, 103, 14, 14, Path.Direction.CW);
        c.clipPath(clip);
        if (d == null) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xff1b355c);
            c.drawRect(0, 0, LOGO_W, LOGO_H, p);
        } else {
            d.setBounds(4, 23, 146, 103);
            d.draw(c);
        }
        return new Bitmap[] {b, b};
    }

    /**
     * Opens the entry the way the stock launcher does, so a running app resumes instead of restarting: its TV
     * entry with the leanback category, or its {@code launch_actions} target. An {@code input:} action goes to
     * {@code openInput} (the Blu-ray entry switches straight to its HDMI port). The open is recorded for the
     * dock's "Last opened" line.
     */
    @SuppressWarnings("deprecation")
    static void launch(
            Activity activity,
            App app,
            Map<String, String> launchActions,
            java.util.function.Consumer<String> openInput) {
        String action = launchActions.get(app.pkg);
        String inputId = LaunchActions.inputId(action);
        LastOpened.record(activity, app.pkg);
        if (inputId != null) {
            openInput.accept(inputId);
            return;
        }
        Intent i = new Intent(Intent.ACTION_MAIN)
                .setComponent(app.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        if (app.leanback) i.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        if (action != null) {
            // NEW_TASK only: with RESET_TASK_IF_NEEDED Android just brings a running task to the front.
            Intent byAction = LaunchActions.intent(app.pkg, action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (activity.getPackageManager().resolveActivity(byAction, 0) != null) i = byAction;
        }
        try {
            activity.startActivity(i);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(activity, activity.getString(R.string.cant_open, app.label), Toast.LENGTH_SHORT)
                    .show();
        }
    }
}
