package com.viewport.tv;

/**
 * The place marks Atlas's globe shader samples as its {@code marks} texture: an equirectangular map whose red channel
 * is a wide regional glow around each place and whose green channel is the pin's core. Drawn from places.json when
 * Atlas starts, so the private coordinates never exist as a second file. Pure Java so it can be unit tested.
 */
final class AtlasMarks {
    /** Glow and pin radii as fractions of the map's width: 3% and 0.32% of the way round the equator. */
    private static final float GLOW = 0.030f, PIN = 0.0032f;

    private AtlasMarks() {}

    /**
     * ARGB pixels for a {@code width × width/2} map with a mark at each place (degrees). Marks stretch with
     * latitude as the map does, so they stay round on the sphere, and wrap across the antimeridian.
     */
    static int[] draw(float[] latDeg, float[] lonDeg, int width) {
        int height = width / 2;
        byte[] glow = new byte[width * height], pin = new byte[width * height];
        for (int p = 0; p < latDeg.length; p++) {
            point(glow, width, height, latDeg[p], lonDeg[p], GLOW * width, 3);
            point(pin, width, height, latDeg[p], lonDeg[p], PIN * width, 1);
        }
        int[] argb = new int[width * height];
        for (int k = 0; k < argb.length; k++) {
            argb[k] = 0xff000000 | (glow[k] & 0xff) << 16 | (pin[k] & 0xff) << 8;
        }
        return argb;
    }

    /** Raises the channel to a {@code (1-d²)^falloff} disc of radius {@code r} pixels, keeping the brighter value. */
    private static void point(byte[] channel, int w, int h, float lat, float lon, float r, int falloff) {
        float x = (lon + 180) * w / 360, y = (90 - lat) * h / 180;
        float scale = Math.max(.1f, (float) Math.cos(Math.toRadians(lat)));
        for (int j = Math.max(0, (int) (y - r)); j < Math.min(h, (int) (y + r + 1)); j++) {
            for (int i = (int) (x - r / scale); i < (int) (x + r / scale + 1); i++) {
                float dx = (i - x) * scale, dy = j - y, d = (dx * dx + dy * dy) / (r * r);
                if (d >= 1) continue;
                int k = j * w + Math.floorMod(i, w);
                int v = Math.round(255 * (float) Math.pow(1 - d, falloff));
                if (v > (channel[k] & 0xff)) channel[k] = (byte) v;
            }
        }
    }
}
