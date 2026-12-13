package com.viewport.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/**
 * The screensavers the remote's 123 key chooses between: the gallery on Home, the Atlas globe tour and the Drift
 * flight. Atlas and Drift are full-screen activities in Home's task, so the Home button clears them and Back returns
 * to the picture. Atlas needs the theme's {@code places.json} (pushed with the private theme, since it holds the
 * owner's places); without it the overview leaves Atlas out.
 */
final class Scenes {
    static final int GALLERY = 0, ATLAS = 1, DRIFT = 2;
    /** TCL's keycode for the RC923A's 123 button (HID usage 0x0c0052), which otherwise opens TCL's number pad. */
    static final int KEY_123 = 4056;
    /** Extra on Home's intent: open the overview, sent by a scene when 123 is pressed inside it. */
    static final String EXTRA_OVERVIEW = "com.viewport.tv.SCENES";

    private static final String PREFS = "scenes", PREF_LAST = "last";
    /** How many of Home, Atlas and Drift are resumed; main thread, like HomeKeyService's key callbacks. */
    private static int resumed;

    private Scenes() {}

    /** The scenes that can open on this TV, in overview order. */
    static int[] available(Context ctx) {
        File places = new File(ctx.getExternalFilesDir(null), "places.json");
        return places.isFile() ? new int[] {GALLERY, ATLAS, DRIFT} : new int[] {GALLERY, DRIFT};
    }

    /** The scene chosen last, where the overview opens. */
    static int last(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(PREF_LAST, GALLERY);
    }

    static void remember(Context ctx, int scene) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt(PREF_LAST, scene)
                .apply();
    }

    /** Starts Atlas or Drift over Home with a cross-fade; the gallery is Home itself. */
    static void open(Activity from, int scene) {
        remember(from, scene);
        if (scene == GALLERY) return;
        from.startActivity(new Intent(from, scene == ATLAS ? AtlasActivity.class : DriftActivity.class));
        from.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    /** Called from onResume (true) and onPause (false) of Home and the scenes. */
    static void resumed(boolean resumed) {
        Scenes.resumed += resumed ? 1 : -1;
    }

    /**
     * The 123 key as HomeKeyService sees it, before any app. TCL's keyhelp service shows its "does not support
     * virtual remote" toast for every 123 press the input filter lets through, even one the app consumes, so the
     * helper keeps the key while Home or a scene is in front and asks Home to toggle the overview. True when the
     * key was taken. Home is singleTask, so the intent also clears a scene above it.
     */
    static boolean helperKey(Context ctx, KeyEvent e) {
        if (e.getKeyCode() != KEY_123 || resumed <= 0) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            ctx.startActivity(new Intent(ctx, MainActivity.class)
                    .putExtra(EXTRA_OVERVIEW, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        return true;
    }

    /**
     * The 123 key inside a scene when HomeKeyService is off (or the key is injected, which skips the input filter):
     * back to Home with the overview open. True when the key was 123.
     */
    static boolean overviewKey(Activity scene, KeyEvent e) {
        if (e.getKeyCode() != KEY_123) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            scene.startActivity(new Intent(scene, MainActivity.class)
                    .putExtra(EXTRA_OVERVIEW, true)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            scene.finish();
            scene.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        }
        return true;
    }

    /** The card shown for a scene in the overview, a still from the scene at a quarter of the screen's area. */
    static Bitmap preview(Context ctx, int scene) {
        String name = scene == ATLAS ? "atlas/preview.jpg" : "drift/preview.jpg";
        try (InputStream in = ctx.getAssets().open(name)) {
            return BitmapFactory.decodeStream(in);
        } catch (IOException e) {
            return null;
        }
    }

    static int title(int scene) {
        return scene == ATLAS ? R.string.scene_atlas : scene == DRIFT ? R.string.scene_drift : R.string.scene_gallery;
    }

    static int line(int scene) {
        return scene == ATLAS
                ? R.string.scene_atlas_line
                : scene == DRIFT ? R.string.scene_drift_line : R.string.scene_gallery_line;
    }
}
