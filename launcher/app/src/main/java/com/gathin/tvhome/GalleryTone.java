package com.gathin.tvhome;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * gallery_tone: which pictures the gallery shows by their brightness. gallery.json gives each picture "lum" (mean
 * luminance, 0 to 100) and "hi" (its bright highlights, 0 to 100). Dark pictures have lum and hi at or under the dark
 * limits; light ones have lum at or over the light limit. Auto is Dark between local sunset and sunrise (NOAA's
 * equations in {@link Sun}, for the city in launcher settings) and All by day. Pure Java, so it runs in JVM tests.
 */
final class GalleryTone {
    static final String AUTO = "auto", DARK = "dark", ALL = "all", LIGHT = "light";
    /** Fewer matching pictures than this: the darkest (or lightest) this many instead. */
    static final int MIN_PICTURES = 12;

    final String mode;
    final int darkMaxLum, darkMaxHi, lightMinLum;
    final double lat, lon;

    GalleryTone(String mode, int darkMaxLum, int darkMaxHi, int lightMinLum, double lat, double lon) {
        this.mode = parse(mode);
        this.darkMaxLum = darkMaxLum;
        this.darkMaxHi = darkMaxHi;
        this.lightMinLum = lightMinLum;
        this.lat = lat;
        this.lon = lon;
    }

    static String parse(String mode) {
        String m = mode == null ? "" : mode.trim().toLowerCase(Locale.ROOT);
        return AUTO.equals(m) || DARK.equals(m) || LIGHT.equals(m) ? m : ALL;
    }

    /** The tone in force at {@code at}: DARK, LIGHT or ALL. */
    String now(long at, ZoneId zone) {
        if (!AUTO.equals(mode)) return mode;
        return night(ZonedDateTime.ofInstant(Instant.ofEpochMilli(at), zone)) ? DARK : ALL;
    }

    /** Between sunset and sunrise at the city; a day without either (polar) counts as day. */
    boolean night(ZonedDateTime t) {
        int[] rs = Sun.riseAndSet(t.toLocalDate(), lat, lon, t.getZone());
        if (rs == null) return false;
        int m = t.getHour() * 60 + t.getMinute();
        return m < rs[0] || m >= rs[1];
    }

    /** Auto's next switch (sunrise or sunset) after {@code t}, or null when there is none in the coming days. */
    ZonedDateTime nextSwitch(ZonedDateTime t) {
        for (int d = 0; d < 3; d++) {
            LocalDate date = t.toLocalDate().plusDays(d);
            int[] rs = Sun.riseAndSet(date, lat, lon, t.getZone());
            if (rs == null) continue;
            for (int m : rs) {
                ZonedDateTime at = date.atStartOfDay(t.getZone()).plusMinutes(m);
                if (at.isAfter(t)) return at;
            }
        }
        return null;
    }

    boolean dark(int[] lumHi) {
        return lumHi != null && lumHi[0] <= darkMaxLum && lumHi[1] <= darkMaxHi;
    }

    boolean light(int[] lumHi) {
        return lumHi != null && lumHi[0] >= lightMinLum;
    }

    /**
     * The pictures for {@code tone}. Pictures without a lum belong to All only. When fewer than MIN_PICTURES match, the
     * darkest (for Dark) or lightest (for Light) MIN_PICTURES of those with a lum; none with a lum leaves them all.
     */
    <T> List<T> pick(List<T> all, Function<T, String> name, Map<String, int[]> lumHi, String tone) {
        if (ALL.equals(tone) || all.isEmpty()) return all;
        boolean wantDark = DARK.equals(tone);
        List<T> match = new ArrayList<>(), measured = new ArrayList<>();
        for (T t : all) {
            int[] v = lumHi.get(name.apply(t));
            if (v == null) continue;
            measured.add(t);
            if (wantDark ? dark(v) : light(v)) match.add(t);
        }
        if (match.size() >= MIN_PICTURES || match.size() == measured.size()) return measured.isEmpty() ? all : match;
        Comparator<T> byLum = Comparator.comparingInt(t -> lumHi.get(name.apply(t))[0]);
        Collections.sort(measured, wantDark ? byLum : byLum.reversed());
        return new ArrayList<>(measured.subList(0, Math.min(MIN_PICTURES, measured.size())));
    }
}
