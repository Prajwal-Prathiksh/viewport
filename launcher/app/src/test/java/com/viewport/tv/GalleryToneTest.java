package com.viewport.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.FileInputStream;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class GalleryToneTest {
    private static final ZoneId LONDON = ZoneId.of("Europe/London");

    private static GalleryTone tone(String mode) {
        return new GalleryTone(mode, 36, 80, 45, 51.477, -0.005);
    }

    @Test
    public void autoIsDarkAtNightAndAllByDay() {
        GalleryTone t = tone("auto");
        assertTrue(t.night(ZonedDateTime.of(2026, 12, 6, 23, 0, 0, 0, LONDON)));
        assertFalse(t.night(ZonedDateTime.of(2026, 12, 6, 12, 0, 0, 0, LONDON)));
        long noon =
                ZonedDateTime.of(2026, 12, 6, 12, 0, 0, 0, LONDON).toInstant().toEpochMilli();
        assertEquals(GalleryTone.ALL, t.now(noon, LONDON));
        assertEquals(GalleryTone.DARK, tone("dark").now(noon, LONDON));
    }

    @Test
    public void nextSwitchIsTodaysSunsetAtNoon() {
        ZonedDateTime next = tone("auto").nextSwitch(ZonedDateTime.of(2026, 12, 6, 12, 0, 0, 0, LONDON));
        assertNotNull(next);
        assertEquals(6, next.getDayOfMonth());
        assertEquals(15, next.getHour()); // London's December sunset is around 15:50
    }

    @Test
    public void pickKeepsMatchesAndFallsBackToTheDarkest() {
        List<String> all = new ArrayList<>();
        Map<String, int[]> lh = new HashMap<>();
        for (int i = 0; i < 30; i++) {
            String n = "p" + i;
            all.add(n);
            lh.put(n, new int[] {20 + i * 2, 60 + i}); // lum 20..78
        }
        all.add("unmeasured");
        GalleryTone t = tone("dark");
        List<String> dark = t.pick(all, s -> s, lh, GalleryTone.DARK);
        assertEquals(Arrays.asList("p0", "p1", "p2", "p3", "p4", "p5", "p6", "p7", "p8"), dark.subList(0, 9));
        assertEquals(12, dark.size()); // only 9 match (lum <= 36): the 12 darkest instead
        assertFalse(dark.contains("unmeasured"));
        assertEquals(all, t.pick(all, s -> s, lh, GalleryTone.ALL));
        assertTrue(t.pick(all, s -> s, lh, GalleryTone.LIGHT).size() >= 12);
    }

    @Test
    public void citySearchFindsPortlandOregonFirst() throws Exception {
        Cities c = new Cities(new FileInputStream("src/main/assets/" + Cities.ASSET));
        assertTrue(c.size() > 20000);
        List<Cities.City> r = c.search("portland, or", 5);
        assertEquals("Portland, OR, US", r.get(0).label());
        assertEquals("Sao Paulo", c.search("são pau", 1).get(0).name);
        assertEquals(2, Cities.parseLatLon("51.477, -0.005").length);
        assertEquals(null, Cities.parseLatLon("91, 0"));
    }
}
