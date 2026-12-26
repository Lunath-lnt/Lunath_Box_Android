package com.lunath.mobile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lunath.mobile.core.PerfTierController;
import com.lunath.mobile.core.PerfTierController.Tier;

import org.junit.Test;

public class PerfTierControllerTest {

    @Test
    public void defaultIsAutoHighAndTierParametersAreMonotonic() {
        PerfTierController pc = new PerfTierController();
        assertEquals(Tier.HIGH, pc.getEffectiveTier());
        assertTrue(pc.isAutoMode());
        assertEquals(PerfTierController.MODE_AUTO, pc.getOverrideMode());
        // HIGH parameters must match approved 2A exact defaults (anim scale 1.0, max stagger 10, glass intensity 1.0)
        assertEquals(1.0f, Tier.HIGH.glassIntensity(), 0.0001f);
        assertEquals(1.0f, Tier.HIGH.animDurationScale(), 0.0001f);
        assertEquals(10, Tier.HIGH.maxStaggerCards());

        assertTrue(Tier.HIGH.glassIntensity() > Tier.BALANCED.glassIntensity());
        assertTrue(Tier.BALANCED.glassIntensity() > Tier.POWER_SAVE.glassIntensity());
        assertTrue(Tier.HIGH.animDurationScale() > Tier.BALANCED.animDurationScale());
        assertTrue(Tier.BALANCED.animDurationScale() > Tier.POWER_SAVE.animDurationScale());
        assertTrue(Tier.HIGH.maxStaggerCards() > Tier.BALANCED.maxStaggerCards());
        assertTrue(Tier.BALANCED.maxStaggerCards() > Tier.POWER_SAVE.maxStaggerCards());
    }

    @Test
    public void normalSmoothFramesNeverDowngradeEvenOverLongTime() {
        PerfTierController pc = new PerfTierController();
        long now = 10_000L;
        for (int i = 0; i < 120; i++) {
            assertEquals(Tier.HIGH, pc.onWindow(16.7, 0.0, now));
            now += 1000L;
        }
        assertEquals(Tier.HIGH, pc.getEffectiveTier());
    }

    @Test
    public void singleJankSpikeDoesNotImmediatelyDowngrade() {
        PerfTierController pc = new PerfTierController();
        assertEquals(Tier.HIGH, pc.onWindow(38.0, 0.45, 10_000L));
        assertEquals(Tier.HIGH, pc.getEffectiveTier());
        // One good window clears the consecutive streak
        assertEquals(Tier.HIGH, pc.onWindow(16.5, 0.01, 11_000L));
        // Another isolated bad window still not enough
        assertEquals(Tier.HIGH, pc.onWindow(38.0, 0.45, 12_000L));
        assertEquals(Tier.HIGH, pc.getEffectiveTier());
    }

    @Test
    public void sustainedJankDowngradesOneStepAndMinimumDwellBlocksBounce() {
        PerfTierController pc = new PerfTierController();
        long t0 = 10_000L;
        assertEquals(Tier.HIGH, pc.onWindow(35.0, 0.45, t0));
        // 2nd consecutive bad window triggers HIGH -> BALANCED
        assertEquals(Tier.BALANCED, pc.onWindow(35.0, 0.45, t0 + 1000L));

        // Minimum dwell (4000ms) after last change must block immediate drop to POWER_SAVE even on severe jank
        for (long dt = 1100L; dt < PerfTierController.MIN_DWELL_MS; dt += 300L) {
            assertEquals(Tier.BALANCED, pc.onWindow(55.0, 0.8, t0 + 1000L + dt));
        }

        // After dwell elapsed, need fresh consecutive windows again
        long after = t0 + 1000L + PerfTierController.MIN_DWELL_MS;
        assertEquals(Tier.BALANCED, pc.onWindow(55.0, 0.8, after));
        assertEquals(Tier.POWER_SAVE, pc.onWindow(55.0, 0.8, after + 1000L));

        // Floor tier stays POWER_SAVE
        assertEquals(Tier.POWER_SAVE, pc.onWindow(80.0, 0.95, after + 20_000L));
    }

    @Test
    public void recoveryUpgradeNeedsStricterThresholdsAndFourConsecutiveWindows() {
        PerfTierController pc = new PerfTierController(Tier.POWER_SAVE);
        // Moderate metrics (jank 0.16, avg 21.5) are below POWER_SAVE's downgrade criteria
        // but NOT good enough to cross the stricter SAVE->BALANCED recovery threshold (jank < 0.12, avg < 24).
        long now = 10_000L;
        for (int i = 0; i < 8; i++) {
            assertEquals(Tier.POWER_SAVE, pc.onWindow(21.5, 0.16, now));
            now += 5000L;
        }

        // Clean recovery frames: requires 4 consecutive windows
        for (int i = 1; i <= 3; i++) {
            assertEquals(Tier.POWER_SAVE, pc.onWindow(16.2, 0.02, now));
            now += 5000L;
        }
        assertEquals(Tier.BALANCED, pc.onWindow(16.2, 0.02, now));
        now += 5000L;

        // Intermediate metrics (jank 0.08, avg 20.0) pass SAVE->BALANCED but fail BALANCED->HIGH (<0.06 && <18.5)
        for (int i = 0; i < 6; i++) {
            assertEquals(Tier.BALANCED, pc.onWindow(20.0, 0.08, now));
            now += 5000L;
        }
        // Clean 3 windows still not enough in BALANCED -> HIGH
        for (int i = 0; i < 3; i++) {
            assertEquals(Tier.BALANCED, pc.onWindow(16.0, 0.01, now));
            now += 5000L;
        }
        assertEquals(Tier.HIGH, pc.onWindow(16.0, 0.01, now));
    }

    @Test
    public void deadbandOscillationNeverFlapsTierAcrossManyWindows() {
        PerfTierController pc = new PerfTierController(Tier.BALANCED);
        long now = 10_000L;
        for (int i = 0; i < 60; i++) {
            // Alternates across both sides of the hysteresis midpoint while staying inside deadband
            double jank = (i % 2 == 0) ? 0.07 : 0.20;
            double avg = (i % 2 == 0) ? 19.0 : 21.6;
            assertEquals(Tier.BALANCED, pc.onWindow(avg, jank, now));
            now += 5000L;
        }
        assertEquals(Tier.BALANCED, pc.getEffectiveTier());

        // Intermittent good spikes never accumulate to a non-consecutive upgrade
        PerfTierController pc2 = new PerfTierController(Tier.BALANCED);
        now = 100_000L;
        for (int i = 0; i < 30; i++) {
            assertEquals(Tier.BALANCED, pc2.onWindow(16.0, 0.01, now));   // good
            assertEquals(Tier.BALANCED, pc2.onWindow(16.0, 0.01, now + 1000L)); // good (2)
            assertEquals(Tier.BALANCED, pc2.onWindow(21.0, 0.15, now + 5000L)); // neutral resets streak
            assertEquals(Tier.BALANCED, pc2.onWindow(21.0, 0.15, now + 6000L));
            now += 10_000L;
        }
    }

    @Test
    public void interruptedBadStreaksNeverDowngrade() {
        PerfTierController fresh = new PerfTierController();
        long now = 10_000L;
        for (int i = 0; i < 20; i++) {
            fresh.onWindow(40.0, 0.5, now);
            Tier t = fresh.onWindow(16.5, 0.01, now + 1000L);
            assertEquals(Tier.HIGH, t);
            now += 6000L;
        }
    }

    @Test
    public void manualOverrideAppliesImmediatelyAndDisablesAutoAdjustment() {
        PerfTierController pc = new PerfTierController();
        pc.setOverride("power_save");
        assertFalse(pc.isAutoMode());
        assertEquals(Tier.POWER_SAVE, pc.getEffectiveTier());

        // Perfect smooth frames under manual power_save must NOT auto-upgrade
        long now = 10_000L;
        for (int i = 0; i < 60; i++) {
            assertEquals(Tier.POWER_SAVE, pc.onWindow(15.0, 0.0, now));
            now += 5000L;
        }

        // Manual high must NOT auto-downgrade even under catastrophic frames
        pc.setOverride("high");
        assertEquals(Tier.HIGH, pc.getEffectiveTier());
        for (int i = 0; i < 20; i++) {
            assertEquals(Tier.HIGH, pc.onWindow(90.0, 0.95, now));
            now += 2000L;
        }

        // Switch back to auto: auto logic resumes from current tier
        pc.setOverride("auto");
        assertTrue(pc.isAutoMode());
        assertEquals(Tier.HIGH, pc.getEffectiveTier());
        pc.onWindow(45.0, 0.5, now);
        assertEquals(Tier.BALANCED, pc.onWindow(45.0, 0.5, now + 1000L));

        // Invalid manual override rejected cleanly
        String[] bad = {"turbo", "", null};
        for (String b : bad) {
            try {
                pc.setOverride(b);
                fail("Expected IllegalArgumentException for override: " + b);
            } catch (IllegalArgumentException expected) {
                // expected
            }
        }
    }

    @Test
    public void resolveInitialTierCombinesOverrideAndPersistedAutoTier() {
        assertEquals(Tier.POWER_SAVE, PerfTierController.resolveInitialTier("power_save", "HIGH"));
        assertEquals(Tier.HIGH, PerfTierController.resolveInitialTier("high", "POWER_SAVE"));
        assertEquals(Tier.BALANCED, PerfTierController.resolveInitialTier("auto", "BALANCED"));
        assertEquals(Tier.HIGH, PerfTierController.resolveInitialTier("auto", "invalid"));
        assertEquals(Tier.HIGH, PerfTierController.resolveInitialTier(null, null));
    }

    @Test
    public void onFrameComputesRealAverageIntervalAndJankRatioDeterministically() {
        PerfTierController pc = new PerfTierController();
        long now = 10_000L;
        // Feed 200 frames of 16.7ms (smooth 60Hz)
        for (int i = 0; i < 200; i++) {
            pc.onFrame(16.7, now);
            now += 17L;
        }
        assertTrue(pc.getCompletedWindows() >= 2);
        assertTrue("Expected ~16.7ms avg, got " + pc.getLastAvgFrameMs(), Math.abs(pc.getLastAvgFrameMs() - 16.7) < 1.5);
        assertEquals(0.0, pc.getLastJankRatio(), 0.0001);
        assertEquals(Tier.HIGH, pc.getEffectiveTier());

        // Two identical controllers fed identical jank stream must produce identical metrics
        PerfTierController a = new PerfTierController();
        PerfTierController b = new PerfTierController();
        long ta = 10_000L, tb = 10_000L;
        for (int i = 0; i < 120; i++) {
            double d = (i % 5 == 0) ? 55.0 : 16.7; // 20% jank rate
            a.onFrame(d, ta);
            b.onFrame(d, tb);
            ta += 17L;
            tb += 17L;
        }
        assertEquals(a.getLastAvgFrameMs(), b.getLastAvgFrameMs(), 0.0001);
        assertEquals(a.getLastJankRatio(), b.getLastJankRatio(), 0.0001);
        assertTrue(a.getLastJankRatio() > 0.05);
    }

    @Test
    public void onFrameEndToEndDegradesTierUnderSustainedSlowFramesAndRespects120Hz() {
        PerfTierController pc = new PerfTierController();
        long now = 10_000L;
        // Simulate sustained heavy 40ms+ frames over ~40 seconds of virtual Choreographer time
        for (int i = 0; i < 1400; i++) {
            pc.onFrame(45.0, now);
            now += 45L;
        }
        assertTrue("Expected auto downgrade from sustained slow frames, got " + pc.getEffectiveTier(),
                pc.getEffectiveTier() != Tier.HIGH);

        // 120Hz native cadence: 8.33ms intervals must NOT be treated as jank
        PerfTierController hz120 = new PerfTierController();
        long t = 10_000L;
        for (int i = 0; i < 500; i++) {
            hz120.onFrame(8.33, t);
            t += 8L;
        }
        assertEquals(Tier.HIGH, hz120.getEffectiveTier());
        assertEquals(0.0, hz120.getLastJankRatio(), 0.0001);
        assertTrue(Math.abs(hz120.getLastAvgFrameMs() - 8.33) < 0.5);
    }
}
