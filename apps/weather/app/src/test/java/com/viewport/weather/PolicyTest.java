package com.viewport.weather;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PolicyTest {
    private static final long NOW = 1_800_000_000_000L, MIN = 60_000L;

    private static Reading at(double lat, double lon, long updatedAt) {
        return new Reading(10, 0, 12, 5, true, updatedAt, Policy.round(lat), Policy.round(lon));
    }

    @Test
    public void roundsToTwoDecimals() {
        assertEquals(51.48, Policy.round(51.477), 1e-9);
        assertEquals(-0.01, Policy.round(-0.005), 1e-9);
        assertEquals("51.48,-0.01", Policy.key(51.477, -0.005));
        assertEquals(Policy.key(51.4849, -0.0051), Policy.key(51.48, -0.01));
    }

    @Test
    public void queryCoordinatesWinThenLastThenDefault() {
        assertArrayEquals(new double[] {51.51, -0.13}, Policy.place("51.5072", "-0.1276", 1, 2), 1e-9);
        assertArrayEquals(new double[] {1, 2}, Policy.place(null, null, 1, 2), 1e-9);
        assertArrayEquals(new double[] {1, 2}, Policy.place("abc", "5", 1, 2), 1e-9);
        assertArrayEquals(new double[] {1, 2}, Policy.place("91", "5", 1, 2), 1e-9);
        assertArrayEquals(new double[] {51.48, -0.01}, Policy.place(null, null, Double.NaN, Double.NaN), 1e-9);
        assertArrayEquals(new double[] {51.48, -0.01}, Policy.place("NaN", "Infinity", Double.NaN, 0), 1e-9);
    }

    @Test
    public void anotherPlacesReadingIsNotShown() {
        Reading r = at(51.48, -0.01, NOW);
        assertSame(r, Policy.forPlace(r, 51.477, -0.005));
        assertNull(Policy.forPlace(r, 40.71, -74.01));
        assertNull(Policy.forPlace(null, 51.48, -0.01));
    }

    @Test
    public void fetchesWhenMissingOldOrMoved() {
        assertTrue(Policy.needsFetch(null, 51.48, -0.01, NOW, null, 0));
        assertFalse(Policy.needsFetch(at(51.48, -0.01, NOW - 29 * MIN), 51.48, -0.01, NOW, null, 0));
        assertTrue(Policy.needsFetch(at(51.48, -0.01, NOW - 30 * MIN), 51.48, -0.01, NOW, null, 0));
        assertTrue(Policy.needsFetch(at(51.48, -0.01, NOW - MIN), 40.71, -74.01, NOW, null, 0));
        assertTrue(
                "a reading from the future (clock change)",
                Policy.needsFetch(at(51.48, -0.01, NOW + 60 * MIN), 51.48, -0.01, NOW, null, 0));
    }

    @Test
    public void backsOffFiveMinutesAfterAFailureForThatPlace() {
        String home = Policy.key(51.48, -0.01);
        assertFalse(Policy.needsFetch(null, 51.48, -0.01, NOW, home, NOW - 4 * MIN));
        assertTrue(Policy.needsFetch(null, 51.48, -0.01, NOW, home, NOW - 5 * MIN));
        assertTrue("another place is not held back", Policy.needsFetch(null, 40.71, -74.01, NOW, home, NOW - MIN));
        assertTrue(
                "a failure in the future (clock change)", Policy.needsFetch(null, 51.48, -0.01, NOW, home, NOW + MIN));
    }
}
