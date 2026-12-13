package com.viewport.tv;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.os.Environment;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The launcher's settings: the values in res/values/config.xml, with an optional overlay read from
 * {@code config.json} in the app's external files directory
 * ({@code /sdcard/Android/data/com.viewport.tv/files/}). Every key in the JSON is optional and an
 * unknown or badly typed key is ignored, so a theme can change the dock and the look without a rebuild:
 * {@code tools/theme.sh themes/<name>} pushes a theme folder there and restarts Home.
 *
 * Read once in {@link MainActivity#onCreate}; nothing here touches the network.
 */
final class Config {
    private static final String TAG = "Viewport.Config";
    static final String FILE_NAME = "config.json";
    static final String CLOCK_FORMAT_KEY = "clock_format";

    final List<String> dockApps;
    /** Packages the App library catalogue never offers, even with app_library on (config.xml, library_excluded_apps). */
    final List<String> libraryExcludedApps;

    final String liveTvPackage;
    final String liveTvAction;
    final String liveTvInputId;
    /** Package to the action its tile sends instead of opening the start screen (config.xml, launch_actions). */
    final Map<String, String> launchActions;
    /** Package to the name its tile shows instead of the app's label (config.xml, app_labels). */
    final Map<String, String> appLabels;
    /** Package to a bundled banner_* drawable its tile shows instead of the app's art (config.xml, app_banners). */
    final Map<String, String> appBanners;

    final String sourcePanelService;
    final String sourcePanelAction;
    /** One int extra for the source panel, "name=value" (config.xml source_panel_extra); empty for none. */
    final String sourcePanelExtra;
    /** List Coocaa OS sources from com.skyworth.tv in the Inputs menu (config.xml coocaa_sources). */
    final boolean coocaaSources;

    final String inputAction;
    /** Vendor source numbers for passthrough inputs (config.xml or theme input_sources). */
    final List<String> inputSources;
    /** Scheme an Inputs row's passthrough URI is sent with instead of content:// (config.xml or theme input_uri_scheme). */
    final String inputUriScheme;

    final boolean animations;
    /** Language tag the launcher shows itself in instead of the TV's, or "" for the TV's (config.xml, locale). */
    final String locale;
    /** Calmer motion for weak GPUs (config.xml, reduced_motion): stiff spring, short fades, no replay. */
    final boolean reducedMotion;
    /** Open the Live TV app on the first Home after the TV starts (config.xml, boot_to_live_tv). */
    final boolean bootToLiveTv;
    /** The remote's Settings button clears the TV Settings task before opening it (config.xml / theme settings_key_clear_task). */
    final boolean settingsKeyClearTask;
    /** Remote keycodes that open Settings through HomeKeyService (config.xml, settings_key_keycodes). */
    final int[] settingsKeycodes;
    /** Extra keycodes that open the input switcher in InputKeyService (config.xml input_key_keycodes). */
    final int[] inputKeycodes;
    /** Remote buttons that open an app, "keycode:package" or "KEYCODE_NAME:package" (config.xml app_keys). */
    final List<String> appKeys;
    /** Whether the key services request key filtering (config.xml or theme key_filter); false keeps key
     *  auto-repeat working on firmware whose AccessibilityInputFilter drops repeats (TCL Android 12). */
    final boolean keyFilter;
    /** With keyFilter on, the key services stop filtering while a game controller is connected (gamepad_passthrough). */
    final boolean gamepadPassthrough;
    /** With keyFilter on, the key services swallow Volume Up/Down and repeat a held one themselves (consume_volume_keys). */
    final boolean consumeVolumeKeys;
    /** With keyFilter on, a volume change stops the key services filtering for a few seconds (volume_pauses_filter). */
    final boolean volumePausesFilter;
    /** Channel Up/Down do nothing while Home is in front, instead of opening the TV's Live TV app. */
    final boolean homeIgnoreChannelKeys;
    /** Channel Up/Down skip to the next or previous track on Home while a media session is open (channel_keys_skip_tracks). */
    final boolean channelKeysSkipTracks;
    /** OK on Home's Now playing card opens the full-screen scene instead of playing or pausing (now_playing_scene). */
    final boolean nowPlayingScene;
    /** Stock launcher whose home screen is sent back here if the firmware revives it (config.xml stock_home_redirect). */
    final String stockHomeRedirect;
    /** A Live TV window the firmware opens by itself at power-on is sent back to Home (power_on_home). */
    final boolean powerOnHome;
    /** Every Home press opens this launcher, a held one too, instead of Android's long-press action (home_long_press_home). */
    final boolean homeLongPressHome;
    /** Home at every power-on, whatever the firmware put in front: an input, Live TV or an app (power_on_home_always). */
    final boolean powerOnHomeAlways;
    /** The Inputs menu lists only inputs reporting connected; the rest fold behind a More inputs row (config.xml / theme inputs_connected_only). */
    final boolean inputsConnectedOnly;
    /** Only CEC device rows in the Inputs menu show a connection state, never a bare HDMI port (config.xml / theme inputs_cec_state_only). */
    final boolean inputsCecStateOnly;
    /** "12", "24" or "system" (theme clock_format; the Settings panel's Clock row wins over it); see ClockFormat. */
    final String clockFormat;
    /** Home puts the remote's accessibility helpers back after a force stop (restore_key_services; ServiceRepair). */
    final boolean restoreKeyServices;

    /** Answer VIEW_INPUTS with the Inputs menu (handle_view_inputs); see InputsRequestActivity. */
    final boolean handleViewInputs;

    private Config(
            List<String> dockApps,
            List<String> libraryExcludedApps,
            String liveTvPackage,
            String liveTvAction,
            String liveTvInputId,
            Map<String, String> launchActions,
            Map<String, String> appLabels,
            Map<String, String> appBanners,
            String sourcePanelService,
            String sourcePanelAction,
            String sourcePanelExtra,
            boolean coocaaSources,
            String inputAction,
            List<String> inputSources,
            String inputUriScheme,
            boolean animations,
            boolean reducedMotion,
            boolean bootToLiveTv,
            int[] settingsKeycodes,
            boolean restoreKeyServices,
            int[] inputKeycodes,
            List<String> appKeys,
            String stockHomeRedirect,
            boolean keyFilter,
            boolean handleViewInputs,
            boolean gamepadPassthrough,
            boolean consumeVolumeKeys,
            boolean volumePausesFilter,
            boolean homeIgnoreChannelKeys,
            boolean channelKeysSkipTracks,
            boolean nowPlayingScene,
            boolean powerOnHome,
            boolean homeLongPressHome,
            String locale,
            boolean powerOnHomeAlways,
            boolean inputsConnectedOnly,
            boolean inputsCecStateOnly,
            String clockFormat,
            boolean settingsKeyClearTask) {
        this.handleViewInputs = handleViewInputs;
        this.inputKeycodes = inputKeycodes;
        this.appKeys = Collections.unmodifiableList(appKeys);
        this.keyFilter = keyFilter;
        this.stockHomeRedirect = stockHomeRedirect;
        this.dockApps = Collections.unmodifiableList(dockApps);
        this.libraryExcludedApps = Collections.unmodifiableList(libraryExcludedApps);
        this.liveTvPackage = liveTvPackage;
        this.liveTvAction = liveTvAction;
        this.liveTvInputId = liveTvInputId;
        this.launchActions = Collections.unmodifiableMap(launchActions);
        this.appLabels = Collections.unmodifiableMap(appLabels);
        this.appBanners = Collections.unmodifiableMap(appBanners);
        this.sourcePanelService = sourcePanelService;
        this.sourcePanelAction = sourcePanelAction;
        this.sourcePanelExtra = sourcePanelExtra;
        this.coocaaSources = coocaaSources;
        this.inputAction = inputAction;
        this.inputSources = Collections.unmodifiableList(inputSources);
        this.inputUriScheme = inputUriScheme;
        this.animations = animations;
        this.locale = locale;
        this.reducedMotion = reducedMotion;
        this.bootToLiveTv = bootToLiveTv;
        this.settingsKeyClearTask = settingsKeyClearTask;
        this.settingsKeycodes = settingsKeycodes;
        this.restoreKeyServices = restoreKeyServices;
        this.gamepadPassthrough = gamepadPassthrough;
        this.consumeVolumeKeys = consumeVolumeKeys;
        this.volumePausesFilter = volumePausesFilter;
        this.homeIgnoreChannelKeys = homeIgnoreChannelKeys;
        this.channelKeysSkipTracks = channelKeysSkipTracks;
        this.nowPlayingScene = nowPlayingScene;
        this.powerOnHome = powerOnHome;
        this.homeLongPressHome = homeLongPressHome;
        this.powerOnHomeAlways = powerOnHomeAlways;
        this.inputsConnectedOnly = inputsConnectedOnly;
        this.inputsCecStateOnly = inputsCecStateOnly;
        this.clockFormat = clockFormat;
    }

    /** The theme's config.json as read at Home's start, for keys parsed outside this class (GalleryConfig). */
    static JSONObject overlay(Context ctx) {
        File dir = dir(ctx);
        return readOverlay(
                ctx,
                dir != null ? new File(dir, FILE_NAME) : null,
                Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState()));
    }

    /** The folder the theme tools push into; null when external storage is unavailable. */
    static File dir(Context ctx) {
        return ctx.getExternalFilesDir(null);
    }

    static Config load(Context ctx) {
        Resources res = ctx.getResources();
        List<String> dock = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.dock_apps)));
        List<String> libraryExcludedApps =
                new ArrayList<>(Arrays.asList(res.getStringArray(R.array.library_excluded_apps)));
        String liveTv = res.getString(R.string.live_tv_package).trim();
        String liveTvAction = res.getString(R.string.live_tv_action).trim();
        String liveTvInputId = res.getString(R.string.live_tv_input_id).trim();
        List<String> launchActions = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.launch_actions)));
        List<String> appLabels = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.app_labels)));
        List<String> appBanners = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.app_banners)));
        String panelService = res.getString(R.string.source_panel_service).trim();
        String panelAction = res.getString(R.string.source_panel_action).trim();
        String panelExtra = res.getString(R.string.source_panel_extra).trim();
        boolean coocaaSources = res.getBoolean(R.bool.coocaa_sources);
        String inputAction = res.getString(R.string.input_action).trim();
        List<String> inputSources = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.input_sources)));
        String inputUriScheme = res.getString(R.string.input_uri_scheme).trim();
        boolean animations = res.getBoolean(R.bool.animations);
        boolean reducedMotion = res.getBoolean(R.bool.reduced_motion);
        boolean bootToLiveTv = res.getBoolean(R.bool.boot_to_live_tv);
        boolean settingsKeyClearTask = res.getBoolean(R.bool.settings_key_clear_task);
        int[] settingsKeycodes = res.getIntArray(R.array.settings_key_keycodes);
        boolean restoreKeyServices = res.getBoolean(R.bool.restore_key_services);
        int[] inputKeycodes = res.getIntArray(R.array.input_key_keycodes);
        boolean handleViewInputs = res.getBoolean(R.bool.handle_view_inputs);
        List<String> appKeys = new ArrayList<>(Arrays.asList(res.getStringArray(R.array.app_keys)));
        String stockHomeRedirect = res.getString(R.string.stock_home_redirect).trim();
        boolean keyFilter = res.getBoolean(R.bool.key_filter);
        boolean gamepadPassthrough = res.getBoolean(R.bool.gamepad_passthrough);
        boolean consumeVolumeKeys = res.getBoolean(R.bool.consume_volume_keys);
        boolean volumePausesFilter = res.getBoolean(R.bool.volume_pauses_filter);
        boolean homeIgnoreChannelKeys = res.getBoolean(R.bool.home_ignore_channel_keys);
        boolean channelKeysSkipTracks = res.getBoolean(R.bool.channel_keys_skip_tracks);
        boolean nowPlayingScene = res.getBoolean(R.bool.now_playing_scene);
        boolean powerOnHome = res.getBoolean(R.bool.power_on_home);
        boolean homeLongPressHome = res.getBoolean(R.bool.home_long_press_home);
        boolean powerOnHomeAlways = res.getBoolean(R.bool.power_on_home_always);
        boolean inputsConnectedOnly = res.getBoolean(R.bool.inputs_connected_only);
        boolean inputsCecStateOnly = res.getBoolean(R.bool.inputs_cec_state_only);
        String clockFormat = res.getString(R.string.clock_format);
        String locale = res.getString(R.string.locale).trim();

        File dir = dir(ctx);
        File file = dir != null ? new File(dir, FILE_NAME) : null;
        boolean mounted = Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState());
        JSONObject json = readOverlay(ctx, file, mounted);
        if (json != null) {
            dock = stringList(json, "dock_apps", dock);
            libraryExcludedApps = stringList(json, "library_excluded_apps", libraryExcludedApps);
            liveTv = string(json, "live_tv_package", liveTv);
            liveTvAction = string(json, "live_tv_action", liveTvAction);
            liveTvInputId = string(json, "live_tv_input_id", liveTvInputId);
            launchActions = stringList(json, "launch_actions", launchActions);
            appLabels = stringList(json, "app_labels", appLabels);
            appBanners = stringList(json, "app_banners", appBanners);
            panelService = string(json, "source_panel_service", panelService);
            panelAction = string(json, "source_panel_action", panelAction);
            panelExtra = string(json, "source_panel_extra", panelExtra).trim();
            coocaaSources = bool(json, "coocaa_sources", coocaaSources);
            inputAction = string(json, "input_action", inputAction);
            inputSources = stringList(json, "input_sources", inputSources);
            inputUriScheme = string(json, "input_uri_scheme", inputUriScheme).trim();
            animations = bool(json, "animations", animations);
            reducedMotion = bool(json, "reduced_motion", reducedMotion);
            bootToLiveTv = bool(json, "boot_to_live_tv", bootToLiveTv);
            settingsKeyClearTask = bool(json, "settings_key_clear_task", settingsKeyClearTask);
            settingsKeycodes = intArray(json, "settings_key_keycodes", settingsKeycodes);
            restoreKeyServices = bool(json, "restore_key_services", restoreKeyServices);
            inputKeycodes = intArray(json, "input_key_keycodes", inputKeycodes);
            handleViewInputs = bool(json, "handle_view_inputs", handleViewInputs);
            appKeys = stringList(json, "app_keys", appKeys);
            stockHomeRedirect = string(json, "stock_home_redirect", stockHomeRedirect);
            keyFilter = bool(json, "key_filter", keyFilter);
            gamepadPassthrough = bool(json, "gamepad_passthrough", gamepadPassthrough);
            consumeVolumeKeys = bool(json, "consume_volume_keys", consumeVolumeKeys);
            volumePausesFilter = bool(json, "volume_pauses_filter", volumePausesFilter);
            homeIgnoreChannelKeys = bool(json, "home_ignore_channel_keys", homeIgnoreChannelKeys);
            channelKeysSkipTracks = bool(json, "channel_keys_skip_tracks", channelKeysSkipTracks);
            nowPlayingScene = bool(json, "now_playing_scene", nowPlayingScene);
            powerOnHome = bool(json, "power_on_home", powerOnHome);
            homeLongPressHome = bool(json, "home_long_press_home", homeLongPressHome);
            powerOnHomeAlways = bool(json, "power_on_home_always", powerOnHomeAlways);
            inputsConnectedOnly = bool(json, "inputs_connected_only", inputsConnectedOnly);
            inputsCecStateOnly = bool(json, "inputs_cec_state_only", inputsCecStateOnly);
            clockFormat = string(json, CLOCK_FORMAT_KEY, clockFormat);
            locale = string(json, "locale", locale).trim();
        }

        return new Config(
                dock,
                libraryExcludedApps,
                liveTv,
                liveTvAction,
                liveTvInputId,
                packageMap(launchActions),
                packageMap(appLabels),
                packageMap(appBanners),
                panelService,
                panelAction,
                panelExtra,
                coocaaSources,
                inputAction,
                inputSources,
                inputUriScheme,
                animations,
                reducedMotion,
                bootToLiveTv,
                settingsKeycodes,
                restoreKeyServices,
                inputKeycodes,
                appKeys,
                stockHomeRedirect,
                keyFilter,
                handleViewInputs,
                gamepadPassthrough,
                consumeVolumeKeys,
                volumePausesFilter,
                homeIgnoreChannelKeys,
                channelKeysSkipTracks,
                nowPlayingScene,
                powerOnHome,
                homeLongPressHome,
                locale,
                powerOnHomeAlways,
                inputsConnectedOnly,
                inputsCecStateOnly,
                clockFormat,
                settingsKeyClearTask);
    }

    /** Reads and parses the overlay; any problem means "no overlay", never a crash on the home screen. */
    /**
     * The overlay, or before external storage is mounted, the copy kept from the last time it was read. Home can
     * start before the card is mounted (seen at every boot on a Xiaomi MiTV-MTEQ0), and without the copy it comes
     * up with the built-in dock order. A missing file on mounted storage still means no overlay.
     */
    private static JSONObject readOverlay(Context ctx, File file, boolean mounted) {
        File copy = new File(ctx.getFilesDir(), FILE_NAME);
        if (!mounted) return read(copy);
        JSONObject json = read(file);
        if (json == null) {
            copy.delete();
        } else {
            try (FileOutputStream out = new FileOutputStream(copy)) {
                out.write(json.toString().getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                Log.w(TAG, "could not keep a copy of " + file + ": " + e.getMessage());
            }
        }
        return json;
    }

    private static JSONObject read(File file) {
        if (file == null || !file.isFile()) return null;
        if (file.length() > 64 * 1024) {
            Log.w(TAG, "ignoring " + file + ": larger than 64 KB");
            return null;
        }
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[(int) file.length()];
            int n = 0, r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
            String text = new String(buf, 0, n, StandardCharsets.UTF_8);
            if (text.startsWith("\uFEFF")) text = text.substring(1); // Windows editors add a BOM
            return new JSONObject(text);
        } catch (Exception e) {
            Log.w(TAG, "ignoring " + file + ": " + e.getMessage());
            return null;
        }
    }

    private static String string(JSONObject o, String key, String fallback) {
        Object v = o.opt(key);
        return v instanceof String ? ((String) v).trim() : fallback;
    }

    private static boolean bool(JSONObject o, String key, boolean fallback) {
        Object v = o.opt(key);
        return v instanceof Boolean ? (Boolean) v : fallback;
    }

    private static int integer(JSONObject o, String key, int fallback, int min, int max) {
        Object v = o.opt(key);
        if (!(v instanceof Number)) return fallback;
        int i = ((Number) v).intValue();
        return i < min || i > max ? fallback : i;
    }

    private static int color(JSONObject o, String key, int fallback) {
        Object v = o.opt(key);
        if (!(v instanceof String)) return fallback;
        try {
            int c = Color.parseColor(((String) v).trim());
            return c | 0xFF000000; // always opaque: the window behind is black anyway
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    /** Positive keycodes only (vendor remotes use codes in the thousands); a list with anything else in it is ignored as a whole. */
    private static int[] intArray(JSONObject o, String key, int[] fallback) {
        Object v = o.opt(key);
        if (!(v instanceof JSONArray)) return fallback;
        JSONArray a = (JSONArray) v;
        int[] out = new int[a.length()];
        for (int i = 0; i < a.length(); i++) {
            Object item = a.opt(i);
            if (!(item instanceof Number)) return fallback;
            out[i] = ((Number) item).intValue();
            if (out[i] < 1) return fallback;
        }
        return out;
    }

    /** "package=value" entries; an entry without both halves is skipped, and a later entry for a package wins. */
    static Map<String, String> packageMap(List<String> entries) {
        Map<String, String> out = new HashMap<>();
        for (String entry : entries) {
            int eq = entry.indexOf('=');
            if (eq <= 0) continue;
            String pkg = entry.substring(0, eq).trim(),
                    value = entry.substring(eq + 1).trim();
            if (!pkg.isEmpty() && !value.isEmpty()) out.put(pkg, value);
        }
        return out;
    }

    private static List<String> stringList(JSONObject o, String key, List<String> fallback) {
        Object v = o.opt(key);
        if (!(v instanceof JSONArray)) return fallback;
        JSONArray a = (JSONArray) v;
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            Object item = a.opt(i);
            if (item instanceof String && !((String) item).trim().isEmpty()) out.add(((String) item).trim());
        }
        return out;
    }
}
