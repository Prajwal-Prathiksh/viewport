package com.viewport.weather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONException;
import org.junit.Test;

public class OpenMeteoTest {
    private static final String REPLY = "{\"latitude\":51.48,\"longitude\":-0.01,\"timezone\":\"Europe/London\","
            + "\"current_units\":{\"temperature_2m\":\"°C\"},"
            + "\"current\":{\"time\":\"2026-12-06T14:00\",\"interval\":900,\"temperature_2m\":17.3,"
            + "\"weather_code\":2,\"is_day\":1},"
            + "\"daily\":{\"time\":[\"2026-12-06\"],\"temperature_2m_max\":[19.8],\"temperature_2m_min\":[8.1]}}";

    @Test
    public void parsesTheReply() throws JSONException {
        Reading r = OpenMeteo.parse(REPLY, 51.477, -0.005, 1234L);
        assertEquals(17.3f, r.tempC, 1e-4);
        assertEquals(2, r.code);
        assertEquals(19.8f, r.highC, 1e-4);
        assertEquals(8.1f, r.lowC, 1e-4);
        assertTrue(r.day);
        assertEquals(1234L, r.updatedAt);
        assertEquals(51.48, r.lat, 1e-9);
        assertEquals(-0.01, r.lon, 1e-9);
    }

    @Test
    public void nightAndMissingDailyValues() throws JSONException {
        Reading r = OpenMeteo.parse(
                "{\"current\":{\"temperature_2m\":-3,\"weather_code\":71,\"is_day\":0},"
                        + "\"daily\":{\"temperature_2m_max\":[null],\"temperature_2m_min\":[]}}",
                0,
                0,
                0);
        assertFalse(r.day);
        assertEquals(71, r.code);
        assertEquals(-3f, r.highC, 0);
        assertEquals(-3f, r.lowC, 0);
    }

    @Test(expected = JSONException.class)
    public void anErrorReplyThrows() throws JSONException {
        OpenMeteo.parse("{\"error\":true,\"reason\":\"Latitude must be in range\"}", 0, 0, 0);
    }

    @Test(expected = JSONException.class)
    public void garbageThrows() throws JSONException {
        OpenMeteo.parse("<html>", 0, 0, 0);
    }

    @Test
    public void theUrlSendsOnlyRoundedCoordinates() {
        String u = OpenMeteo.url(51.47749, -0.00551);
        assertTrue(u.startsWith("https://api.open-meteo.com/v1/forecast?latitude=51.48&longitude=-0.01&"));
        assertTrue(u.contains("current=temperature_2m,apparent_temperature,weather_code,is_day&"));
        assertTrue(u.contains("hourly=temperature_2m,weather_code,is_day&forecast_hours=25"));
        assertTrue(u.contains("daily=weather_code,temperature_2m_max,temperature_2m_min,"));
        assertTrue(u.contains("forecast_days=7"));
        assertTrue(u.contains("timezone=auto"));
        assertTrue(u.contains("temperature_unit=celsius"));
    }
}
