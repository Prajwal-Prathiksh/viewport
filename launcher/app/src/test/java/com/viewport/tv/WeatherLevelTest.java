package com.viewport.tv;

import static org.junit.Assert.*;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

/** Forecast and visit policy tests use the helper's neutral fixture without a TV or provider. */
public class WeatherLevelTest {
    @Test
    public void dayAndNightFollowTheObservation() {
        int[] codes = {0, 1, 2, 3, 45, 48, 51, 57, 61, 67, 71, 77, 82, 85, 95, 99, 42};
        String[] names = {
            "CLEAR", "PARTLY", "PARTLY", "CLOUDY", "FOG", "FOG", "DRIZZLE", "DRIZZLE", "RAIN", "RAIN", "SNOW", "SNOW",
            "RAIN", "SNOW", "STORM", "STORM", "CLOUDY"
        };
        for (int i = 0; i < codes.length; i++) {
            assertEquals(names[i], WeatherScene.forCode(codes[i], true).name());
            assertEquals(
                    names[i] + "_NIGHT", WeatherScene.forCode(codes[i], false).name());
        }
    }

    @Test
    public void onlyCompletedChangesCountAndBrowsingResetsTheInterval() {
        WeatherCycle cycle = new WeatherCycle(3, 2, 30);
        assertFalse(cycle.changed());
        assertFalse(cycle.changed());
        cycle.reset();
        for (int i = 0; i < 2; i++) {
            assertFalse(cycle.changed());
            assertFalse(cycle.changed());
            assertTrue(cycle.changed());
        }
    }

    @Test
    public void manualVisitsHaveNoDeadline() {
        WeatherCycle cycle = new WeatherCycle(5, 2, 50);
        assertEquals(0, cycle.stayMillis(false));
        assertEquals(100_000L, cycle.stayMillis(true));
        assertEquals(6_000_000L, new WeatherCycle(50, 10, 600).stayMillis(true));
    }

    @Test
    public void themeLimitsIncludeBothEndpointsAndRejectInvalidValues() throws Exception {
        GalleryConfig cfg = GalleryConfig.parse(null, 50, false, "");
        JSONObject theme = new JSONObject().put("gallery_weather", false);
        int[][] cases = {{2, 1, 2, 1}, {50, 10, 50, 10}, {1, 0, 5, 2}, {51, 11, 5, 2}};
        for (int[] c : cases) {
            theme.put("gallery_weather_every", c[0]).put("gallery_weather_pictures", c[1]);
            cfg.weatherSettings(theme, true, 5, 2);
            assertFalse(cfg.weather);
            assertEquals(c[2], cfg.weatherEvery);
            assertEquals(c[3], cfg.weatherPictures);
        }
        cfg.weatherSettings(null, true, 5, 2);
        assertTrue(cfg.weather);
        assertEquals(5, cfg.weatherEvery);
        assertEquals(2, cfg.weatherPictures);
    }

    private String sample() throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/forecast.json")) {
            assertNotNull(stream);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    public void replyPreservesLocalTimesAndCelsiusAcrossMidnight() throws Exception {
        Forecast f = new Forecast(sample(), 1000);
        assertEquals(WeatherScene.CLOUDY_NIGHT, f.scene);
        assertEquals(7.8f, f.hourly[0], .001f);
        assertEquals(6.4f, f.feels, .001f);
        assertEquals(10.1f, f.highs[6], .001f);
        assertEquals(LocalDateTime.parse("2026-12-13T04:00"), f.hours[6]);
        assertEquals(LocalDateTime.parse("2026-12-12T07:56"), f.sunrise);
        assertEquals(LocalDateTime.parse("2026-12-12T15:51"), f.sunset);
        assertTrue(f.fresh(999 + Forecast.MAX_AGE));
        assertFalse(f.fresh(1000 + Forecast.MAX_AGE));
        assertFalse(f.fresh(999));
    }

    @Test
    public void incompleteForecastDoesNotReachThePanel() throws Exception {
        JSONObject body = new JSONObject(sample());
        body.getJSONObject("hourly").getJSONArray("temperature_2m").remove(12);
        assertThrows(JSONException.class, () -> new Forecast(body.toString(), 1000));
    }
}
