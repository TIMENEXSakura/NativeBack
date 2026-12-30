package dev.local.nativeback;

import org.junit.Test;
import java.util.Arrays;
import static dev.local.nativeback.GestureStyle.Option.*;
import static org.junit.Assert.*;

public final class GestureStyleTest {
    @Test public void invalidValuesFallBackIndividually() {
        int[] values = new int[GestureStyle.Option.values().length];
        Arrays.fill(values, Integer.MAX_VALUE);
        values[SIZE.ordinal()] = 112;
        GestureStyle s = new GestureStyle(values);
        values[SIZE.ordinal()] = 82;
        assertEquals(112, s.get(SIZE));
        for (GestureStyle.Option o : GestureStyle.Option.values()) {
            if (o != SIZE) assertEquals(o.initial, s.get(o));
            assertEquals(o.min, o.valid(o.min));
            assertEquals(o.max, o.valid(o.max));
            assertEquals(o.initial, o.valid(o.min - 1));
        }
        assertEquals(REACH.initial, new GestureStyle(new int[]{1}).get(REACH));
    }

    @Test public void dataRoundTripsIncludingZeroAndExtremes() {
        for(int i = 0; i <= 150; i++) {
            int[] values = new int[GestureStyle.Option.values().length];
            Arrays.fill(values, i);
            GestureStyle s = new GestureStyle(values);
            assertEquals(65536 + 256 * s.get(HORIZONTAL) + s.get(LIFT), s.axis(), 0);
            assertEquals(256 * s.get(FOLLOW) + s.get(CURVE), s.response(), 0);
            assertEquals(256 * s.get(DESKTOP_BLUR) + s.get(REACH), s.finish(), 0);
        }
    }

    @Test public void rgbAndTransparencyAreIndependentOfBlurAndSprings() {
        int[] values = new int[GestureStyle.Option.values().length];
        values[RED.ordinal()] = 7;
        values[GREEN.ordinal()] = 142;
        values[BLUE.ordinal()] = 255;
        values[FROST.ordinal()] = 40;
        values[FILL_FADE.ordinal()] = 100;
        values[ARROW_FADE.ordinal()] = 20;
        GestureStyle s = new GestureStyle(values);
        assertEquals(0xff078eff,s.rgb());
        assertEquals(40,s.blurDp());
        assertEquals(0,s.fillAlpha(1f));
        assertEquals(204,s.arrowAlpha(1.2f));
        assertEquals(102,s.arrowAlpha(.5f));
        assertEquals(0,s.arrowAlpha(Float.NaN));
        assertFalse(s.liquid());
        assertEquals(255,GestureStyle.DEFAULT.fillAlpha(1f));
    }

    @Test public void experimentalLensFollowsThemeAndPreservesUserRadius() {
        int[] raw = new int[GestureStyle.Option.values().length];
        raw[LIQUID.ordinal()] = 1;
        GestureStyle a = new GestureStyle(raw);
        assertTrue(a.liquid());
        assertEquals(16,a.blurDp());
        assertTrue(a.lightGlass(false));
        assertFalse(a.lightGlass(true));
        raw[INVERT.ordinal()] = 1;
        raw[FROST.ordinal()] = 21;
        GestureStyle b = new GestureStyle(raw);
        assertFalse(b.lightGlass(false));
        assertTrue(b.lightGlass(true));
        assertEquals(21,b.blurDp());
        raw[LIQUID.ordinal()] = 0;
        assertEquals(21,new GestureStyle(raw).blurDp());
    }

    @Test public void borderIsIndependentOfFillAndFollowsTheSpring() {
        int[] raw = new int[GestureStyle.Option.values().length];
        raw[RIM.ordinal()] = 78;
        assertEquals(0, new GestureStyle(raw).rimAlpha(1f));
        raw[FROST.ordinal()] = 16;
        GestureStyle soft = new GestureStyle(raw);
        assertEquals(199, soft.rimAlpha(1f));
        assertEquals(0, soft.rimAlpha(0f));
        assertEquals(99, soft.rimAlpha(.5f));
        raw[FILL_FADE.ordinal()] = 100;
        raw[LIQUID.ordinal()] = 1;
        assertEquals(199, new GestureStyle(raw).rimAlpha(1f));
        raw[RIM.ordinal()] = 0;
        assertEquals(0, new GestureStyle(raw).rimAlpha(1f));
    }

    @Test public void interpolationStaysContinuousAndMonotone() {
        assertEquals(0, GestureStyle.curve(Double.NaN, 75), 0);
        assertEquals(0, GestureStyle.curve(-.5, 30), 0);
        assertEquals(1, GestureStyle.curve(1.2, 140), 0);
        for(int strength = 0; strength <= 150; strength++) {
            double last = 0;
            for(int step = 1; step <= 1000; step++) {
                double x = step / 1000d, y = GestureStyle.curve(x, strength);
                assertTrue(y >= last && y <= 1 && y-last < .005);
                if(strength == 0) assertEquals(x, y, 0);
                last = y;
            }
            assertEquals(1, last, 0);
        }
        assertTrue(GestureStyle.curve(.70, 100) > .96);
    }
}
