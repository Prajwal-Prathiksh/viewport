package com.viewport.tv;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The helper's cached forecast in Celsius and local wall time. Keep only the values the level draws,
 * so a malformed or incomplete row can be rejected before a view or GL context is created.
 */
final class Forecast {
    static final long MAX_AGE = TimeUnit.HOURS.toMillis(3);
    final long updatedAt;
    final WeatherScene scene;
    final float temp, feels;
    final LocalDateTime sunrise, sunset;
    final LocalDateTime[] hours = new LocalDateTime[7];
    final LocalDate[] dates = new LocalDate[7];
    final float[] hourly = new float[7], highs = new float[7], lows = new float[7];
    final int[] hourlyCodes = new int[7], dailyCodes = new int[7], rain = new int[7];
    final boolean[] daylight = new boolean[7];

    /** The strip starts with the current observation, followed by two-hour samples from the hourly arrays. */
    Forecast(String body, long updatedAt) throws JSONException {
        this.updatedAt = updatedAt;
        JSONObject reply = new JSONObject(body);
        JSONObject current = reply.getJSONObject("current");
        temp = temperature(current.getDouble("temperature_2m"));
        feels = temperature(current.optDouble("apparent_temperature", temp));
        scene = WeatherScene.forCode(current.getInt("weather_code"), current.getInt("is_day") == 1);
        JSONObject h = reply.getJSONObject("hourly");
        JSONObject d = reply.getJSONObject("daily");
        sunrise = solarTime(d.optJSONArray("sunrise"));
        sunset = solarTime(d.optJSONArray("sunset"));
        for (int i = 0; i < 7; i++) {
            int index = i * 2;
            hours[i] = LocalDateTime.parse(h.getJSONArray("time").getString(index));
            hourly[i] =
                    i == 0 ? temp : temperature(h.getJSONArray("temperature_2m").getDouble(index));
            hourlyCodes[i] =
                    i == 0 ? scene.code : h.getJSONArray("weather_code").getInt(index);
            daylight[i] = i == 0 ? !scene.night : h.getJSONArray("is_day").getInt(index) == 1;
            dates[i] = LocalDate.parse(d.getJSONArray("time").getString(i));
            dailyCodes[i] = d.getJSONArray("weather_code").getInt(i);
            highs[i] = temperature(d.getJSONArray("temperature_2m_max").getDouble(i));
            lows[i] = temperature(d.getJSONArray("temperature_2m_min").getDouble(i));
            if (highs[i] < lows[i]) throw new JSONException("Inverted temperature range");
            rain[i] = d.getJSONArray("precipitation_probability_max").optInt(i, 0);
        }
    }

    /** Polar day and night can leave an event absent without invalidating the forecast. */
    private static LocalDateTime solarTime(JSONArray times) throws JSONException {
        return times == null || times.isNull(0) ? null : LocalDateTime.parse(times.getString(0));
    }

    private static float temperature(double value) throws JSONException {
        if (!Float.isFinite((float) value)) throw new JSONException("Invalid temperature");
        return (float) value;
    }

    boolean fresh(long now) {
        return updatedAt > 0 && updatedAt <= now && now - updatedAt < MAX_AGE;
    }
}
