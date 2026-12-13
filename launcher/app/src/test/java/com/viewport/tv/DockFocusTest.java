package com.viewport.tv;

import static org.junit.Assert.*;

import org.junit.Test;

/** Remote input and display frames arrive independently, including when an arrow is held across the row. */
public class DockFocusTest {
    @Test
    public void heldArrowsSkipIntermediateNamesAndStopDrawing() {
        DockFocus focus = new DockFocus(9, 0);
        for (int i = 0; i < 8; i++) {
            focus.move(1, 110L * i);
            assertEquals(i + 1, focus.selected());
            assertTrue(focus.advance(110L * i + 105));
            assertEquals(0f, focus.opacity(), 0f);
        }
        assertTrue(focus.advance(970));
        assertEquals(8, focus.label());
        assertTrue(focus.opacity() > 0 && focus.opacity() < 1);
        assertFalse(focus.advance(1300));
        assertEquals(8f, focus.position(), 0f);
        assertFalse(focus.advance(1500));
    }

    @Test
    public void reversalCarriesVelocityThroughTheKeyEvent() {
        DockFocus focus = new DockFocus(9, 2);
        focus.move(1, 0);
        focus.advance(65);
        float before = focus.position();
        focus.move(-1, 65);
        assertEquals(before, focus.position(), .00001f);
        focus.advance(66);
        assertTrue(focus.position() > before);
        assertFalse(focus.advance(600));
        assertEquals(2, focus.selected());
    }

    @Test
    public void wrapTakesOneStepEvenWithOnlyUtilities() {
        DockFocus focus = new DockFocus(3, 0);
        focus.move(-1, 0);
        assertEquals(2, focus.selected());
        focus.advance(70);
        assertTrue(focus.position() < 0 && focus.position() > -1);
        focus.move(1, 110);
        assertFalse(focus.advance(800));
        assertEquals(0, focus.label());
    }
}
