package com.lunath.mobile;

import com.lunath.mobile.ui.SpringInterpolator;
import org.junit.Test;
import static org.junit.Assert.*;

public class SpringInterpolatorTest {
    @Test
    public void springStartsAtZeroEndsAtOneAndHasNoNaN() {
        SpringInterpolator s = new SpringInterpolator(0.78, 11.0);
        assertEquals(0f, s.getInterpolation(0f), 1e-6f);
        assertEquals(1f, s.getInterpolation(1f), 1e-6f);
        assertEquals(1f, s.getInterpolation(1.5f), 1e-6f);
        for (int i = 0; i <= 1000; i++) {
            float t = i / 1000f;
            float v = s.getInterpolation(t);
            assertFalse(Float.isNaN(v));
            assertTrue(Float.isFinite(v));
            assertTrue(v < 1.25f);
        }
        assertEquals(1.0f, s.getInterpolation(0.999f), 0.01f);
    }
}
