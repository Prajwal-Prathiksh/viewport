package com.viewport.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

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
    /** Overview cards, by scene: the last frame seen, else the bundled still. Main thread. */
    private static final Bitmap[] previews = new Bitmap[3];
    /** Overview cards are a quarter of the screen's area. */
    private static final int CARD_W = 960, CARD_H = 540;
    /**
     * Decodes a scene's textures while its window is still being created: three threads, as the A73's four cores
     * share the work with the UI and GL threads, and idle threads exit so the launcher keeps none between scenes.
     */
    private static final ThreadPoolExecutor DECODER =
            new ThreadPoolExecutor(3, 3, 5, TimeUnit.SECONDS, new LinkedBlockingQueue<>());

    static {
        DECODER.allowCoreThreadTimeOut(true);
    }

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

    /** The card shown for a scene in the overview: its last frame, or the bundled still before the first visit. */
    static Bitmap preview(Context ctx, int scene) {
        if (previews[scene] != null) return previews[scene];
        File seen = snapshotFile(ctx, scene);
        Bitmap b = seen.isFile() ? BitmapFactory.decodeFile(seen.getPath()) : null;
        if (b == null) {
            String name = scene == ATLAS ? "atlas/preview.jpg" : "drift/preview.jpg";
            try (InputStream in = ctx.getAssets().open(name)) {
                b = BitmapFactory.decodeStream(in);
            } catch (IOException e) {
                return null;
            }
        }
        return previews[scene] = b;
    }

    /** Where a scene's last frame is kept: internal storage, as it can show the owner's photos and album art. */
    private static File snapshotFile(Context ctx, int scene) {
        return new File(ctx.getFilesDir(), "scene-" + scene + ".jpg");
    }

    /**
     * Keeps the scene's current frame as its overview card: the GL surface through PixelCopy, which reads a
     * SurfaceView's buffer, with the activity's other views (the music and flight panels) drawn over it. Called from
     * onPause, before GLSurfaceView releases its surface; the copy finishes on the main thread after the scene is gone.
     */
    static void snapshot(Activity scene, int id, SurfaceView gl) {
        if (gl.getWidth() == 0 || !gl.getHolder().getSurface().isValid()) return;
        Bitmap card = Bitmap.createBitmap(CARD_W, CARD_H, Bitmap.Config.ARGB_8888);
        ViewGroup content = scene.findViewById(android.R.id.content);
        Context app = scene.getApplicationContext();
        float sx = CARD_W / (float) content.getWidth(), sy = CARD_H / (float) content.getHeight();
        PixelCopy.request(
                gl,
                card,
                result -> {
                    if (result != PixelCopy.SUCCESS) return;
                    Canvas c = new Canvas(card);
                    c.scale(sx, sy);
                    for (int i = 0; i < content.getChildCount(); i++) {
                        View v = content.getChildAt(i);
                        if (v == gl || v.getVisibility() != View.VISIBLE) continue;
                        c.save();
                        c.translate(v.getLeft(), v.getTop());
                        v.draw(c);
                        c.restore();
                    }
                    previews[id] = card;
                    DECODER.execute(() -> {
                        File f = snapshotFile(app, id), part = new File(f.getPath() + ".part");
                        try (FileOutputStream out = new FileOutputStream(part)) {
                            card.compress(Bitmap.CompressFormat.JPEG, 88, out);
                        } catch (IOException e) {
                            return;
                        }
                        if (!part.renameTo(f)) part.delete();
                    });
                },
                new Handler(Looper.getMainLooper()));
    }

    /** Starts decoding a texture from the launcher's assets; the GL thread waits on it in onSurfaceCreated. */
    static Future<Bitmap> decode(Context ctx, String asset) {
        android.content.res.AssetManager assets = ctx.getAssets();
        return DECODER.submit(() -> {
            try (InputStream in = assets.open(asset)) {
                return BitmapFactory.decodeStream(in);
            }
        });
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
