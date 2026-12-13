package com.viewport.weather;

/** One reading, in Celsius, for the rounded coordinates it was fetched at. */
final class Reading {
    final float tempC, highC, lowC;
    /** WMO weather code. */
    final int code;

    final boolean day;
    /** When it was fetched, epoch ms. */
    final long updatedAt;

    final double lat, lon;

    Reading(float tempC, int code, float highC, float lowC, boolean day, long updatedAt, double lat, double lon) {
        this.tempC = tempC;
        this.code = code;
        this.highC = highC;
        this.lowC = lowC;
        this.day = day;
        this.updatedAt = updatedAt;
        this.lat = lat;
        this.lon = lon;
    }
}
