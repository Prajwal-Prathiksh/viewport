package com.viewport.tv;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * The Settings panel's city search: assets/cities.tsv.gz, GeoNames' cities of 15,000 people or more (the largest
 * 23,500; CC BY 4.0, built by tools/cities_asset.py). Searched in memory, never online. Lines are largest first:
 * name, US state, country, latitude, longitude.
 */
final class Cities {
    static final String ASSET = "cities.tsv.gz";
    static final String CREDIT = "City data: GeoNames (geonames.org), CC BY 4.0";

    static final class City {
        final String name, region, country;
        final double lat, lon;

        City(String name, String region, String country, double lat, double lon) {
            this.name = name;
            this.region = region;
            this.country = country;
            this.lat = lat;
            this.lon = lon;
        }

        /** "Portland, OR, US" or "Paris, FR". */
        String label() {
            return region.isEmpty() ? name + ", " + country : name + ", " + region + ", " + country;
        }
    }

    private final List<City> all = new ArrayList<>();
    private final List<String> folded = new ArrayList<>();

    Cities(InputStream gz) throws IOException {
        this(gz, true);
    }

    /**
     * The asset as the APK holds it. The build stores a .gz asset already unpacked under its name without ".gz"
     * (cities.tsv), so that name is read as plain text; the gzipped name is kept for a build that leaves it alone.
     */
    static Cities open(android.content.res.AssetManager assets) throws IOException {
        try {
            return new Cities(assets.open(ASSET), true);
        } catch (java.io.FileNotFoundException e) {
            return new Cities(assets.open(ASSET.substring(0, ASSET.length() - 3)), false);
        }
    }

    private Cities(InputStream in, boolean gzipped) throws IOException {
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(gzipped ? new GZIPInputStream(in) : in, StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                String[] p = line.split("\t", -1);
                if (p.length < 5) continue;
                try {
                    all.add(new City(p[0], p[1], p[2], Double.parseDouble(p[3]), Double.parseDouble(p[4])));
                    folded.add(fold(p[0]));
                } catch (NumberFormatException ignored) {
                    // a broken line
                }
            }
        }
    }

    int size() {
        return all.size();
    }

    static String fold(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).trim();
    }

    /**
     * Up to {@code max} cities for what was typed, largest first: names that start with it, then names with a word
     * that does. "portland, or" or "paris fr" narrows by the state or country after a comma.
     */
    List<City> search(String typed, int max) {
        List<City> out = new ArrayList<>();
        String q = fold(typed == null ? "" : typed);
        String where = "";
        int comma = q.indexOf(',');
        if (comma >= 0) {
            where = q.substring(comma + 1).trim();
            q = q.substring(0, comma).trim();
        }
        if (q.isEmpty()) return out;
        String word = " " + q;
        for (int pass = 0; pass < 2 && out.size() < max; pass++) {
            for (int i = 0; i < all.size() && out.size() < max; i++) {
                String n = folded.get(i);
                boolean hit = pass == 0 ? n.startsWith(q) : !n.startsWith(q) && n.contains(word);
                if (!hit) continue;
                City c = all.get(i);
                if (!where.isEmpty()
                        && !c.region.toLowerCase(Locale.ROOT).startsWith(where)
                        && !c.country.toLowerCase(Locale.ROOT).startsWith(where)) continue;
                out.add(c);
            }
        }
        return out;
    }

    static boolean validLatLon(double lat, double lon) {
        return !Double.isNaN(lat) && !Double.isNaN(lon) && lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180;
    }

    /** "51.48, -0.01" for a place without a name. */
    static String coords(double lat, double lon) {
        return String.format(Locale.ROOT, "%.2f, %.2f", lat, lon);
    }

    /** "51.477, -0.005" or "51.477 -0.005" to {lat, lon}, or null. */
    static double[] parseLatLon(String s) {
        if (s == null) return null;
        String[] p = s.trim().split("[,;\\s]+");
        if (p.length != 2) return null;
        try {
            double lat = Double.parseDouble(p[0]), lon = Double.parseDouble(p[1]);
            return validLatLon(lat, lon) ? new double[] {lat, lon} : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
