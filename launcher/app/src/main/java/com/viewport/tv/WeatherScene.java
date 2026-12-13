package com.viewport.tv;

/** Optical parameters and labels selected from the same WMO groups as Home. */
enum WeatherScene {
    CLEAR("Clear", 0, false, 0, 0, 0, 1, 0, 0),
    PARTLY("Partly cloudy", 2, false, 0, 0, 0, 1.35f, 0, 0),
    CLOUDY("Cloudy", 3, false, 0x66788d, 0xcad5df, .26f, 1.15f, 0, 0),
    FOG("Fog", 45, false, 0x8795a5, 0xc9d5db, .09f, .38f, 0, 0),
    DRIZZLE("Drizzle", 53, false, 0x53657a, 0xa1b6c6, .21f, 1.4f, 1, 950),
    RAIN("Rain", 63, false, 0x26364e, 0x859bac, .29f, 2.6f, 2, 1950),
    STORM("Thunderstorm", 95, false, 0x10162c, 0x506180, .31f, 3.6f, 2, 2350),
    SNOW("Snow", 73, false, 0x8a9caf, 0xe2ebf3, .13f, .82f, 3, 1150),
    CLEAR_NIGHT("Clear", 0, true, 0, 0, 0, 1, 0, 0),
    PARTLY_NIGHT("Partly cloudy", 2, true, 0, 0, 0, 1.3f, 0, 0),
    CLOUDY_NIGHT("Cloudy", 3, true, 0, 0, 0, 1, 0, 0),
    FOG_NIGHT("Fog", 45, true, 0x222941, 0x556581, .09f, .38f, 0, 0),
    DRIZZLE_NIGHT("Drizzle", 53, true, 0x121d32, 0x405572, .15f, 1.4f, 1, 950),
    RAIN_NIGHT("Rain", 63, true, 0x060e23, 0x354762, .19f, 2.6f, 2, 1950),
    STORM_NIGHT("Thunderstorm", 95, true, 0x03051a, 0x262944, .18f, 3.6f, 2, 2350),
    SNOW_NIGHT("Snow", 73, true, 0x0b1632, 0x485e81, .17f, .82f, 3, 1150);

    final String title;
    /** code: the group's representative WMO code; top, bottom: the overcast deck's gradient, unused by the baked skies. */
    final int code, top, bottom;
    /** particles: 0 none, 1 drizzle, 2 rain, 3 snow; count: the instances drawn per frame. */
    final int particles, count;

    final boolean night;
    /** contrast: how strongly the tint shapes the cloud relief; speed: the cloud drift, relative to a clear sky. */
    final float contrast, speed;

    WeatherScene(
            String title,
            int code,
            boolean night,
            int top,
            int bottom,
            float contrast,
            float speed,
            int particles,
            int count) {
        this.title = title;
        this.code = code;
        this.night = night;
        this.top = top;
        this.bottom = bottom;
        this.contrast = contrast;
        this.speed = speed;
        this.particles = particles;
        this.count = count;
    }

    /** The helper supplies daylight independently of the launcher's appearance. */
    static WeatherScene forCode(int code, boolean day) {
        switch (GlassWeatherIcon.group(code)) {
            case GlassWeatherIcon.CLEAR:
                return day ? CLEAR : CLEAR_NIGHT;
            case GlassWeatherIcon.PARTLY:
                return day ? PARTLY : PARTLY_NIGHT;
            case GlassWeatherIcon.FOG:
                return day ? FOG : FOG_NIGHT;
            case GlassWeatherIcon.DRIZZLE:
                return day ? DRIZZLE : DRIZZLE_NIGHT;
            case GlassWeatherIcon.RAIN:
                return day ? RAIN : RAIN_NIGHT;
            case GlassWeatherIcon.THUNDER:
                return day ? STORM : STORM_NIGHT;
            case GlassWeatherIcon.SNOW:
                return day ? SNOW : SNOW_NIGHT;
            default:
                return day ? CLOUDY : CLOUDY_NIGHT;
        }
    }
}
