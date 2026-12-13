package com.viewport.tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.PopupWindow;
import android.widget.Toast;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The launcher's Home activity. It hosts {@link AmbientHome} and wires it to the rest of the TV: the dock's apps
 * and inputs, the settings panel and the app library as popups over it, the weather level above it, the Now
 * playing scene below it, and the remote's vendor buttons. Single task; Home pressed while it is in front comes
 * back through {@link #onNewIntent}. Main thread only, apart from the weather reads on {@link #worker}.
 */
public class MainActivity extends Activity {
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));
    }

    /** Sent by the "library" action word of app_keys: open the app library over Home. */
    static final String ACTION_APP_LIBRARY = "com.viewport.tv.action.APP_LIBRARY";
    /** The system input switcher, forwarded here by InputsRequestActivity while handle_view_inputs is on. */
    static final String ACTION_VIEW_INPUTS = "com.android.tv.action.VIEW_INPUTS";

    private static final long MINUTE_MS = 60_000L;
    /** The weather pill's reading is asked for again after this long while Home is in front. */
    private static final long WEATHER_MS = 10 * MINUTE_MS;

    /** Some Home between onResume and onPause, for HomeKeyService's second look after a stock_home_redirect. */
    static volatile boolean inFront;
    /** The resumed Home, or null; main thread. HomeKeyService runs in this process and asks it about the gallery. */
    private static MainActivity front;

    /** True while Home is resumed with the gallery up; main thread. */
    static boolean galleryInFront() {
        return front != null && front.home.state() == AmbientHome.GALLERY;
    }

    /**
     * The remote's Home key over the gallery, caught by HomeKeyService: the gallery's own closing motion. Left to
     * Android, the Home intent would pause Home first and cut it.
     */
    static void exitGalleryFromHomeKey() {
        if (galleryInFront()) front.home.closeGallery();
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Config cfg;
    private GalleryConfig galleryCfg;
    private HomePrefs prefs;
    private Look look;
    private FrameLayout root;
    private AmbientHome home;
    private PictureRoll roll;
    /** The tone Home's pictures were filtered by (GalleryTone DARK, LIGHT or ALL). */
    private String rollTone;

    private List<DockApps.App> apps;
    private InputsMenu inputs;
    private WeatherLevel level;
    private NowPlaying nowPlaying;
    private Weather.Cfg weatherCfg;
    private Weather.ProviderSource weatherSource;
    private PopupWindow openPopup;
    private AppLibraryDialog library;
    private Map<Integer, String> appKeys, holdAppKeys;
    private String clockFormat;
    private boolean resumed, started, appsStale;
    /** Where a popup opened from the dock rises to: its right edge and bottom edge, in window pixels. */
    private int popupRight, popupBottom;

    private final Runnable minuteTick = new Runnable() {
        @Override
        public void run() {
            checkAppearance();
            handler.postDelayed(this, MINUTE_MS - System.currentTimeMillis() % MINUTE_MS + 50);
        }
    };
    private final Runnable weatherTick = new Runnable() {
        @Override
        public void run() {
            readWeather();
            handler.postDelayed(this, WEATHER_MS);
        }
    };
    /** Apps installed, updated or removed: the dock is rebuilt now, or on the next return when Home is away. */
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())
                    && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            if (resumed) reloadApps();
            else appsStale = true;
            if (library != null) library.refresh();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        cfg = Config.load(this);
        galleryCfg = GalleryConfig.load(this);
        prefs = HomePrefs.load(this, cfg.clockFormat);
        clockFormat = prefs.dockButton ? prefs.clockFormat() : cfg.clockFormat;
        appKeys = RemoteKeys.parseAppKeys(cfg.appKeys);
        holdAppKeys = RemoteKeys.parseHoldAppKeys(cfg.appKeys);
        // restore_key_services: after a force stop, put back the remote's accessibility helpers that Android took
        // off the list (needs WRITE_SECURE_SETTINGS, granted by build-and-install with RESTORE_KEY_SERVICES=1).
        if (cfg.restoreKeyServices) ServiceRepair.restore(this);
        applyViewInputsHandler(cfg.handleViewInputs);

        root = new FrameLayout(this);
        root.setClipChildren(false);
        setContentView(root);
        // Home paints every pixel itself, so the window's own background would be a second full-screen fill.
        getWindow().setBackgroundDrawable(null);

        boolean night = prefs.nightAt(System.currentTimeMillis());
        look = new Look(night, prefs.nightPalette);
        if (galleryCfg.liquidGlass) look.setLiquid(true);

        home = new AmbientHome(this, new HomeHost());
        root.addView(
                home,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        home.setNight(night);
        home.setClock24(ClockFormat.is24(this, clockFormat));
        home.setGallerySeconds(galleryCfg.gallerySeconds);
        apps = DockApps.load(this, cfg);
        home.setApps(apps);
        String last = getSharedPreferences("wallpaper_rotation", MODE_PRIVATE).getString("image", null);
        rollTone = prefs.galleryTone().now(System.currentTimeMillis(), java.time.ZoneId.systemDefault());
        roll = new PictureRoll(this, pictures(rollTone), last, () -> home.pictureReady());
        home.setRoll(roll);
        home.requestFocus();

        inputs = new InputsMenu(this, root, cfg, galleryCfg, look, new InputsMenu.Host() {
            @Override
            public PopupWindow popup(View panel, int width) {
                return glassPopup(panel, width);
            }

            @Override
            public void rise(PopupWindow popup, View panel, int right, int bottom) {
                MainActivity.this.rise(popup, panel, right, bottom);
            }
        });
        level = new WeatherLevel(
                root,
                home,
                prefs,
                look,
                galleryCfg,
                worker,
                () -> home.setRunning(false),
                () -> home.setRunning(resumed));

        weatherCfg = Weather.Cfg.load(this);
        if (weatherCfg.on) {
            weatherSource = new Weather.ProviderSource(this);
            weatherSource.lat = prefs.lat();
            weatherSource.lon = prefs.lon();
        }
        MediaConfig mc = MediaConfig.load(this);
        if (mc.nowPlaying) {
            nowPlaying = new NowPlaying(this, mc.recentMinutes * MINUTE_MS);
            nowPlaying.addListener(this::trackChanged);
        }

        IntentFilter packages = new IntentFilter();
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(packageReceiver, packages, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(packageReceiver, packages);
        }
        // Not after recreate(): the launch intent survives it and would open the menu again.
        if (savedInstanceState == null) handleRequest(getIntent());
    }

    /** What the ambient view asks for. */
    private final class HomeHost implements AmbientHome.Host {
        @Override
        public void open(int index) {
            if (index < apps.size())
                DockApps.launch(MainActivity.this, apps.get(index), cfg.launchActions, inputs::openInput);
        }

        @Override
        public void inputs(int right, int bottom) {
            if (openPopup == null) showInputs(right, bottom);
        }

        @Override
        public void settings(int right, int bottom) {
            showSettingsPanel(right, bottom);
        }

        @Override
        public void library() {
            showLibrary();
        }

        @Override
        public void weather() {
            level.open(false, clockFormat);
        }

        @Override
        public boolean music() {
            return openNowPlaying();
        }

        @Override
        public void scene(int scene) {
            Scenes.open(MainActivity.this, scene);
        }

        @Override
        public void shown(String name, boolean automatic) {
            // Remembered so a restarted Home opens on the same picture (read in onCreate).
            getSharedPreferences("wallpaper_rotation", MODE_PRIVATE)
                    .edit()
                    .putString("image", name)
                    .putLong("changed", System.currentTimeMillis())
                    .apply();
            // The weather level counts automatic pictures for its own visits, once the crossfade has settled.
            if (automatic)
                handler.postDelayed(
                        () -> {
                            if (resumed && home.state() == AmbientHome.HOME) level.changed(clockFormat);
                        },
                        1000);
        }
    }

    // ---- lifecycle -------------------------------------------------------------------------------

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (handleRequest(intent)) return;
        if (intent != null && intent.getBooleanExtra(Scenes.EXTRA_OVERVIEW, false)) {
            home.sceneKey(); // 123 through HomeKeyService, or from inside Atlas or Drift
            return;
        }
        if (intent == null || !intent.hasCategory(Intent.CATEGORY_HOME)) return;
        // Home pressed while Home is in front: back to the ambient picture.
        if (openPopup != null) openPopup.dismiss();
        if (library != null) library.close();
        level.close();
        home.reset(true);
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        if (nowPlaying != null) {
            nowPlaying.start();
            trackChanged();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        Scenes.resumed(true);
        front = this;
        inFront = true;
        home.setArtCovered(false); // the scene gone without landing its cover (the Home button, a crash)
        if (appsStale) reloadApps();
        checkAppearance();
        home.setRunning(!level.active());
        handler.post(minuteTick);
        if (weatherSource != null) handler.post(weatherTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        Scenes.resumed(false);
        if (front == this) front = null;
        inFront = false;
        // No UP reaches a paused Home, so a vendor-key hold it saw go down would still open its app later.
        RemoteKeys.release(this);
        handler.removeCallbacks(minuteTick);
        handler.removeCallbacks(weatherTick);
        home.setRunning(false);
        level.close();
        if (library != null) library.close();
        if (openPopup != null) openPopup.dismiss();
    }

    @Override
    protected void onStop() {
        super.onStop();
        started = false;
        if (nowPlaying != null) nowPlaying.stop();
        // Back from an app, Home starts from the plain picture, not the dock or the gallery left behind.
        if (!NowPlayingActivity.inFront()) home.reset(false);
        android.app.ActivityManager.RunningAppProcessInfo state =
                new android.app.ActivityManager.RunningAppProcessInfo();
        android.app.ActivityManager.getMyMemoryState(state);
        if (MemoryTrimPolicy.shouldRelease(state.lastTrimLevel, started)) onTrimMemory(state.lastTrimLevel);
    }

    /** Another app needs the memory while Home is away: keep only the picture on screen. */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (MemoryTrimPolicy.shouldRelease(level, started)) roll.trim();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterReceiver(packageReceiver);
        RemoteKeys.release(this);
        handler.removeCallbacksAndMessages(null);
        level.close();
        roll.close();
        worker.shutdownNow();
        if (nowPlaying != null) nowPlaying.close();
        if (NowPlayingActivity.host != null) NowPlayingActivity.host = null;
    }

    /** Home is the root of its task: Back never closes it. */
    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {}

    // ---- keys ------------------------------------------------------------------------------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (down) HomeKeyService.keyOnHome();
        if (cfg.channelKeysSkipTracks && skipTrackKey(event)) return true;
        if (cfg.homeIgnoreChannelKeys && RemoteKeys.isChannelKey(code)) return true;
        // Vendor keys (TCL's Netflix button, 4062) reach only the focused window, not the key services, so their
        // "hold:" entries run here too. Only while resumed: onPause releases Home's holds.
        if (resumed && code >= 1000 && RemoteKeys.handle(this, event, appKeys.get(code), holdAppKeys.get(code)))
            return true;
        if (handleSettingsKey(event)) return true;
        if (level.active()) {
            // Over the weather, the D-pad, OK and Back all come back down; volume and the rest pass through.
            if (isNavigation(code)) {
                if (down && event.getRepeatCount() == 0 && code != KeyEvent.KEYCODE_DPAD_UP) level.down();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }
        if (down ? home.key(event) : home.keyUp(event) || isNavigation(code)) return true;
        return super.dispatchKeyEvent(event);
    }

    private static boolean isNavigation(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_INFO:
            case KeyEvent.KEYCODE_MENU:
                return true;
            default:
                return false;
        }
    }

    /**
     * Channel Up/Down as next and previous track while a media session is open. One skip per press: each skip
     * restarts Spotify's buffering, and a held key's burst would land on a random track.
     */
    private boolean skipTrackKey(KeyEvent event) {
        if (!RemoteKeys.isChannelKey(event.getKeyCode()) || nowPlaying == null || !nowPlaying.hasSession())
            return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_CHANNEL_UP) nowPlaying.next();
            else nowPlaying.previous();
            home.trackChanged();
        }
        return true;
    }

    /**
     * A Settings button sent as a keycode (settings_key_keycodes, e.g. 83 on TCL Google TV remotes) opens what
     * HomeKeyService would. While that service runs it takes the key first; this covers the times it is off.
     */
    private boolean handleSettingsKey(KeyEvent event) {
        for (int code : cfg.settingsKeycodes) {
            if (event.getKeyCode() != code) continue;
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                Intent settings = SystemSettings.intent(this, Settings.ACTION_SETTINGS);
                if (cfg.settingsKeyClearTask) settings.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
                open(settings);
            }
            return true;
        }
        return false;
    }

    // ---- requests from other parts of the launcher -----------------------------------------------

    /**
     * ACTION_APP_LIBRARY and ACTION_VIEW_INPUTS. The intent is replaced so a later
     * recreate() does not act on it again; the popups open once Home is laid out.
     */
    private boolean handleRequest(Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_APP_LIBRARY.equals(action)) {
            setIntent(new Intent(Intent.ACTION_MAIN));
            home.post(this::showLibrary);
            return true;
        }
        if (ACTION_VIEW_INPUTS.equals(action)) {
            setIntent(new Intent(Intent.ACTION_MAIN));
            // Android 9 delivers a new intent to a paused activity with a brief resume and pause around it, and
            // onPause closes popups, so the menu opens once that has run.
            home.post(() -> {
                if (isFinishing() || openPopup != null) return;
                int right = Math.round(1567 * home.getWidth() / 1920f);
                int bottom = Math.round(630 * home.getHeight() / 1080f);
                showInputs(right, bottom);
            });
            return true;
        }
        return false;
    }

    /**
     * handle_view_inputs: switch InputsRequestActivity, the VIEW_INPUTS handler, on or off. It is disabled in the
     * manifest, so a TV with its own input picker never sees it. Written only when the state differs.
     */
    private void applyViewInputsHandler(boolean on) {
        ComponentName handlerComponent = new ComponentName(this, InputsRequestActivity.class);
        PackageManager pm = getPackageManager();
        int want = on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
        if (pm.getComponentEnabledSetting(handlerComponent) != want) {
            pm.setComponentEnabledSetting(handlerComponent, want, PackageManager.DONT_KILL_APP);
        }
    }

    private void open(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    private void reloadApps() {
        appsStale = false;
        apps = DockApps.load(this, cfg);
        home.setApps(apps);
    }

    // ---- day and night, weather, music -----------------------------------------------------------

    /** Appearance Auto turns at the city's sunset and sunrise; checked each minute while Home is in front. */
    private void checkAppearance() {
        long now = System.currentTimeMillis();
        boolean night = prefs.nightAt(now);
        if (night != (look.night >= .5f)) look.set(night, resumed);
        home.setNight(night);
        String tone = prefs.galleryTone().now(now, java.time.ZoneId.systemDefault());
        if (roll != null && !tone.equals(rollTone)) {
            // Night keeps only the dark pictures, from the moment it starts; the picture on screen crossfades
            // to the first one of the new set.
            rollTone = tone;
            roll.close();
            roll = new PictureRoll(this, pictures(tone), null, () -> home.pictureReady());
            home.setRoll(roll);
        }
    }

    /** The gallery's pictures for {@code tone}: Night's dark ones, or all of them by day (gallery_tone). */
    private List<java.io.File> pictures(String tone) {
        return prefs.galleryTone()
                .pick(GalleryImages.list(this), java.io.File::getName, GalleryImages.tones(this), tone);
    }

    /** Reads the weather helper's cached reading off the main thread; a stale or missing one hides the pill. */
    private void readWeather() {
        if (weatherSource == null) return;
        Weather.ProviderSource source = weatherSource;
        worker.execute(() -> {
            Weather.Reading r = source.read();
            boolean fresh = r != null && System.currentTimeMillis() - r.updatedAt < 3 * 60 * MINUTE_MS;
            handler.post(() -> home.setWeather(fresh ? r : null, "F".equals(units())));
        });
    }

    private String units() {
        return prefs.dockButton ? prefs.units() : weatherCfg.units;
    }

    private void trackChanged() {
        NowPlaying.Track t = nowPlaying == null ? null : nowPlaying.track();
        if (t == null || t.title == null || t.title.isEmpty()) home.setTrack(null, null, null, false);
        else home.setTrack(t.title, t.artist, t.art, nowPlaying.playing());
    }

    /**
     * Down from Home: the full-screen Now playing scene, its cover flying out of the music pill's art. The pill's
     * art hides while the scene's cover is over it, so only one cover shows. False when nothing is playing.
     */
    @SuppressWarnings("deprecation")
    private boolean openNowPlaying() {
        NowPlaying.Track t = nowPlaying == null ? null : nowPlaying.track();
        if (!cfg.nowPlayingScene || t == null) return false;
        float[] from = home.artBounds();
        int[] at = new int[2];
        home.getLocationOnScreen(at);
        from[0] += at[0];
        from[1] += at[1];
        NowPlayingActivity.host = covered -> home.setArtCovered(covered);
        try {
            startActivity(NowPlayingActivity.intent(this, t.pkg, from));
            overridePendingTransition(0, 0);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---- popups ----------------------------------------------------------------------------------

    /** The Inputs menu over the dock. With nothing to list it toasts or opens the TV's own panel and shows no popup. */
    private void showInputs(int right, int bottom) {
        home.hold(true);
        inputs.show(right, bottom);
        if (openPopup != null && !openPopup.isShowing()) openPopup = null;
        if (openPopup == null) home.hold(false);
    }

    /** The dock's Settings slot: the launcher's settings panel rises from it, with the TV's Settings as its last row. */
    private void showSettingsPanel(int right, int bottom) {
        if (openPopup != null) return;
        popupRight = right;
        popupBottom = bottom;
        home.hold(true);
        new SettingsPanel(this, prefs, look, new SettingsPanel.Host() {
                    @Override
                    public PopupWindow popup(View panel, int width) {
                        return glassPopup(panel, width);
                    }

                    @Override
                    public void show(PopupWindow popup, View panel, View anchor) {
                        rise(popup, panel, popupRight, popupBottom);
                    }

                    @Override
                    public int bottom(View anchor) {
                        return popupBottom;
                    }

                    @Override
                    public void appearanceChanged() {
                        checkAppearance();
                    }

                    @Override
                    public void clockChanged(String format) {
                        clockFormat = format;
                        home.setClock24(ClockFormat.is24(MainActivity.this, format));
                    }

                    @Override
                    public void unitsChanged(String units) {
                        readWeather();
                    }

                    @Override
                    public void cityChanged() {
                        if (weatherSource != null) {
                            weatherSource.lat = prefs.lat();
                            weatherSource.lon = prefs.lon();
                            readWeather();
                        }
                        checkAppearance();
                    }

                    @Override
                    public void closed() {
                        openPopup = null;
                        home.hold(false);
                    }

                    @Override
                    public void systemSettings() {
                        open(SystemSettings.intent(MainActivity.this, Settings.ACTION_SETTINGS));
                    }
                })
                .open(home);
    }

    /** The dock's More apps slot: every app on the TV, opened with OK. */
    private void showLibrary() {
        if (library != null) library.close();
        if (openPopup != null) openPopup.dismiss();
        HashSet<String> docked = new HashSet<>();
        for (DockApps.App a : apps) docked.add(a.pkg);
        home.hold(true);
        library = new AppLibraryDialog(
                this,
                cfg.animations,
                cfg.reducedMotion,
                false,
                true,
                docked::contains,
                () -> {},
                () -> {
                    library = null;
                    openPopup = null;
                    home.hold(false);
                },
                new HashSet<>(cfg.libraryExcludedApps));
        openPopup = library.popup;
        library.show();
    }

    /** A focusable glass popup; Back dismisses it and Home forgets it. One at a time. */
    private PopupWindow glassPopup(View panel, int width) {
        final PopupWindow popup = new PopupWindow(panel, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT)); // needed for Back to dismiss
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setElevation(0f);
        popup.setOnDismissListener(() -> {
            if (openPopup == popup) openPopup = null;
            home.hold(false);
        });
        openPopup = popup;
        return popup;
    }

    /** Shows a popup rising to ({@code right}, {@code bottom}) in window pixels: just above the dock slot it came from. */
    private void rise(PopupWindow popup, View panel, int right, int bottom) {
        panel.measure(
                View.MeasureSpec.makeMeasureSpec(popup.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.UNSPECIFIED);
        int x = Math.max(0, right - popup.getWidth());
        int y = Math.max(0, bottom - panel.getMeasuredHeight());
        float density = getResources().getDisplayMetrics().density;
        panel.setAlpha(0f);
        panel.setPivotY(panel.getMeasuredHeight());
        panel.setScaleY(0.94f);
        panel.setTranslationY(8 * density);
        popup.showAtLocation(root, Gravity.TOP | Gravity.START, x, y);
        panel.animate()
                .alpha(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(cfg.reducedMotion ? Motion.REDUCED_MS : 240)
                .setInterpolator(Fx.ARRIVE)
                .start();
    }
}
